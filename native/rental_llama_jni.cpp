#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstring>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "RentalLlama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::atomic<bool> g_cancel{false};
static std::atomic<bool> g_backend_ready{false};

static std::string jstring_to_string(JNIEnv *env, jstring value) {
    if (!value) return "";
    const char *chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(value, chars);
    return out;
}

static void call_token_callback(JNIEnv *env, jobject callback, const std::string &piece) {
    if (!callback || piece.empty()) return;
    jclass cls = env->GetObjectClass(callback);
    if (!cls) return;
    jmethodID method = env->GetMethodID(cls, "onToken", "([B)V");
    if (!method) {
        env->ExceptionClear();
        env->DeleteLocalRef(cls);
        return;
    }
    jbyteArray bytes = env->NewByteArray((jsize) piece.size());
    if (bytes) {
        env->SetByteArrayRegion(bytes, 0, (jsize) piece.size(),
                                reinterpret_cast<const jbyte *>(piece.data()));
        env->CallVoidMethod(callback, method, bytes);
        env->DeleteLocalRef(bytes);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(cls);
}

static bool abort_callback(void *) {
    return g_cancel.load();
}

extern "C" JNIEXPORT void JNICALL
Java_com_kevin_rentalnotes_LocalAiEngine_nativeCancel(JNIEnv *, jclass) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_kevin_rentalnotes_LocalAiEngine_nativeGenerate(
        JNIEnv *env, jclass,
        jstring model_path_j,
        jstring system_prompt_j,
        jstring user_prompt_j,
        jint max_tokens,
        jint threads,
        jobject callback) {
    g_cancel.store(false);
    const std::string model_path = jstring_to_string(env, model_path_j);
    const std::string system_prompt = jstring_to_string(env, system_prompt_j);
    const std::string user_prompt = jstring_to_string(env, user_prompt_j);
    if (model_path.empty() || user_prompt.empty()) {
        return env->NewStringUTF("错误：模型路径或提示词为空。");
    }

    llama_log_set([](enum ggml_log_level level, const char *text, void *) {
        if (level >= GGML_LOG_LEVEL_ERROR) LOGE("%s", text);
    }, nullptr);

    bool expected = false;
    if (g_backend_ready.compare_exchange_strong(expected, true)) {
        llama_backend_init();
    }

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(model_path.c_str(), model_params);
    if (!model) {
        return env->NewStringUTF("错误：模型加载失败。文件可能损坏、内存不足，或当前 llama.cpp 不支持该模型架构。");
    }

    const llama_vocab *vocab = llama_model_get_vocab(model);
    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx = 4096;
    ctx_params.n_batch = 512;
    ctx_params.n_ubatch = 256;
    ctx_params.n_threads = threads > 0 ? threads : 4;
    ctx_params.n_threads_batch = threads > 0 ? threads : 4;
    ctx_params.abort_callback = abort_callback;
    llama_context *ctx = llama_init_from_model(model, ctx_params);
    if (!ctx) {
        llama_model_free(model);
        return env->NewStringUTF("错误：推理上下文创建失败，可能是内存不足。建议换更小的模型。");
    }

    std::string prompt;
    const char *tmpl = llama_model_chat_template(model, nullptr);
    std::vector<llama_chat_message> messages;
    if (!system_prompt.empty()) messages.push_back({"system", system_prompt.c_str()});
    messages.push_back({"user", user_prompt.c_str()});
    std::vector<char> formatted(8192);
    int32_t formatted_len = llama_chat_apply_template(
            tmpl, messages.data(), messages.size(), true, formatted.data(), (int32_t) formatted.size());
    if (formatted_len > (int32_t) formatted.size()) {
        formatted.resize(formatted_len + 1);
        formatted_len = llama_chat_apply_template(
                tmpl, messages.data(), messages.size(), true, formatted.data(), (int32_t) formatted.size());
    }
    if (formatted_len > 0) {
        prompt.assign(formatted.data(), formatted_len);
    } else {
        // Conservative ChatML fallback for Qwen-like models.
        prompt = "<|im_start|>system\n" + system_prompt + "<|im_end|>\n"
                 "<|im_start|>user\n" + user_prompt + "<|im_end|>\n"
                 "<|im_start|>assistant\n";
    }

    int32_t n_prompt = -llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                                       nullptr, 0, true, true);
    if (n_prompt <= 0 || n_prompt > 3200) {
        llama_free(ctx);
        llama_model_free(model);
        return env->NewStringUTF("错误：房源信息太长或分词失败。请减少备注后重试。");
    }
    std::vector<llama_token> prompt_tokens(n_prompt);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                       prompt_tokens.data(), (int32_t) prompt_tokens.size(), true, true) < 0) {
        llama_free(ctx);
        llama_model_free(model);
        return env->NewStringUTF("错误：提示词分词失败。");
    }

    llama_sampler *sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.45f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(42));

    llama_batch_ext *batch = llama_batch_ext_init(ctx);
    std::string response;
    const llama_token *tokens = prompt_tokens.data();
    int32_t n_tokens = (int32_t) prompt_tokens.size();
    llama_token next_token = 0;
    int generated = 0;
    const int limit = max_tokens > 0 ? max_tokens : 512;
    std::string error;

    while (generated < limit && !g_cancel.load()) {
        int32_t used = llama_memory_seq_pos_max(llama_get_memory(ctx), 0) + 1;
        if (used + n_tokens > (int32_t) llama_n_ctx(ctx)) {
            error = "上下文已满，回答提前结束。";
            break;
        }
        llama_batch_ext_clear(batch);
        for (int32_t i = 0; i < n_tokens; ++i) {
            int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
            llama_pos pos = used + i;
            llama_batch_ext_set_pos(batch, idx, &pos);
        }
        llama_batch_ext_set_output_logits(batch, n_tokens - 1, true);
        int ret = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (ret != 0) {
            if (!g_cancel.load()) error = "推理失败，可能是内存不足。建议换更小的模型或关闭其它应用。";
            break;
        }
        next_token = llama_sampler_sample(sampler, ctx, -1);
        if (llama_vocab_is_eog(vocab, next_token)) break;
        char buf[256];
        int32_t n = llama_token_to_piece(vocab, next_token, buf, sizeof(buf), 0, true);
        if (n < 0) {
            error = "生成文本解码失败。";
            break;
        }
        std::string piece(buf, n);
        response += piece;
        call_token_callback(env, callback, piece);
        tokens = &next_token;
        n_tokens = 1;
        generated++;
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(sampler);
    llama_free(ctx);
    llama_model_free(model);

    if (g_cancel.load()) {
        if (response.empty()) response = "已停止生成。";
        else response += "\n\n（已停止生成）";
    } else if (!error.empty()) {
        if (!response.empty()) response += "\n\n";
        response += error;
    }
    if (response.empty()) response = "模型没有生成内容，请重试或换一个模型。";
    return env->NewStringUTF(response.c_str());
}
