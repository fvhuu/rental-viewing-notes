package com.kevin.rentalnotes;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On-device LLM catalog, downloader and llama.cpp JNI bridge.
 * Models are downloaded only when the user taps download; inference is local.
 */
public final class LocalAiEngine {
    public interface TokenCallback {
        void onToken(byte[] utf8);
    }

    public interface DownloadCallback {
        void onProgress(long downloaded, long total);
        void onDone(File file);
        void onError(String message);
    }

    public static final class ModelInfo {
        public final String id;
        public final String name;
        public final String description;
        public final String fileName;
        public final String url;
        public final long sizeBytes;
        public final String sha256;
        public final String ramAdvice;
        public final String license;

        ModelInfo(String id, String name, String description, String fileName, String url,
                  long sizeBytes, String sha256, String ramAdvice, String license) {
            this.id = id; this.name = name; this.description = description;
            this.fileName = fileName; this.url = url; this.sizeBytes = sizeBytes;
            this.sha256 = sha256; this.ramAdvice = ramAdvice; this.license = license;
        }

        public String sizeText() {
            return String.format(Locale.CHINA, "%.2f GB", sizeBytes / 1000000000.0);
        }
    }

    public static final List<ModelInfo> MODELS = new ArrayList<>();
    static {
        MODELS.add(new ModelInfo(
                "qwen25-05b", "Qwen2.5-0.5B Instruct",
                "最快、最小，适合先体验；复杂推理较弱。",
                "qwen2.5-0.5b-instruct-q4_k_m.gguf",
                "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                491400032L,
                "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
                "建议 4GB+ 内存", "Apache-2.0"));
        MODELS.add(new ModelInfo(
                "gemma3-1b", "Gemma 3-1B IT",
                "轻量均衡，中文可用；适合中低端手机。",
                "gemma-3-1b-it-Q4_K_M.gguf",
                "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
                806058240L,
                "8ccc5cd1f1b3602548715ae25a66ed73fd5dc68a210412eea643eb20eb75a135",
                "建议 6GB+ 内存", "Gemma Terms of Use"));
        MODELS.add(new ModelInfo(
                "qwen25-15b", "Qwen2.5-1.5B Instruct",
                "推荐默认：中文理解和速度比较均衡。",
                "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                1117320736L,
                "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
                "建议 6GB+ 内存", "Apache-2.0"));
        MODELS.add(new ModelInfo(
                "gemma3-4b", "Gemma 3-4B IT",
                "质量更好，但下载和内存占用明显更高。",
                "gemma-3-4b-it-Q4_K_M.gguf",
                "https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
                2489757856L,
                "882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863",
                "建议 8GB+ 内存", "Gemma Terms of Use"));
        MODELS.add(new ModelInfo(
                "qwen3-4b", "Qwen3-4B",
                "中文与推理质量优先；生成较慢，适合旗舰机。",
                "Qwen3-4B-Q4_K_M.gguf",
                "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
                2497280256L,
                "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
                "建议 8GB+ 内存", "Apache-2.0"));
    }

    private static boolean libraryLoaded;
    private static String libraryError;

    private LocalAiEngine() { }

    public static ModelInfo byId(String id) {
        for (ModelInfo model : MODELS) if (model.id.equals(id)) return model;
        return MODELS.get(2);
    }

    public static File modelDir(Context context) {
        File base = context.getExternalFilesDir(null);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, "models");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File modelFile(Context context, ModelInfo model) {
        return new File(modelDir(context), model.fileName);
    }

    public static boolean isDownloaded(Context context, ModelInfo model) {
        File file = modelFile(context, model);
        return file.exists() && file.length() == model.sizeBytes;
    }

    public static long partialBytes(Context context, ModelInfo model) {
        File part = new File(modelDir(context), model.fileName + ".part");
        return part.exists() ? part.length() : 0;
    }

    public static boolean isArm64() {
        for (String abi : Build.SUPPORTED_ABIS) if ("arm64-v8a".equals(abi)) return true;
        return false;
    }

    public static synchronized String ensureLibrary() {
        if (libraryLoaded) return null;
        if (libraryError != null) return libraryError;
        if (!isArm64()) {
            libraryError = "本地 AI 目前只支持 64 位 ARM 手机（arm64-v8a）。";
            return libraryError;
        }
        try {
            System.loadLibrary("rental_llama");
            libraryLoaded = true;
            return null;
        } catch (Throwable e) {
            libraryError = "本地 AI 引擎加载失败：" + e.getMessage();
            return libraryError;
        }
    }

    public static String generate(File modelFile, String systemPrompt, String userPrompt,
                                  int maxTokens, TokenCallback callback) {
        String error = ensureLibrary();
        if (error != null) return "错误：" + error;
        int threads = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 1));
        return nativeGenerate(modelFile.getAbsolutePath(), systemPrompt, userPrompt,
                maxTokens, threads, callback);
    }

    public static void cancelGenerate() {
        if (libraryLoaded) {
            try { nativeCancel(); } catch (Throwable ignored) { }
        }
    }

    private static native String nativeGenerate(String modelPath, String systemPrompt,
                                                String userPrompt, int maxTokens,
                                                int threads, TokenCallback callback);
    private static native void nativeCancel();

    public static void download(Context context, ModelInfo model, AtomicBoolean cancelled,
                                DownloadCallback callback) {
        File dir = modelDir(context);
        File target = new File(dir, model.fileName);
        File part = new File(dir, model.fileName + ".part");
        try {
            if (isDownloaded(context, model)) {
                callback.onDone(target);
                return;
            }
            long existing = part.exists() ? part.length() : 0;
            if (existing > model.sizeBytes) {
                part.delete();
                existing = 0;
            }
            HttpURLConnection connection = openFollowingRedirects(model.url, existing);
            int code = connection.getResponseCode();
            boolean append = existing > 0 && code == HttpURLConnection.HTTP_PARTIAL;
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw new Exception("服务器返回 HTTP " + code);
            }
            if (!append) existing = 0;
            long downloaded = existing;
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(part, append)) {
                byte[] buffer = new byte[128 * 1024];
                int n;
                long lastReport = 0;
                while ((n = in.read(buffer)) != -1) {
                    if (cancelled.get()) {
                        out.flush();
                        callback.onError("下载已暂停，可继续下载。已下载 "
                                + formatBytes(downloaded) + " / " + model.sizeText());
                        return;
                    }
                    out.write(buffer, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastReport > 500 || downloaded == model.sizeBytes) {
                        lastReport = now;
                        callback.onProgress(downloaded, model.sizeBytes);
                    }
                }
                out.flush();
                out.getFD().sync();
            } finally {
                connection.disconnect();
            }
            if (part.length() != model.sizeBytes) {
                throw new Exception("下载不完整：" + formatBytes(part.length())
                        + " / " + model.sizeText() + "，可继续下载。");
            }
            callback.onProgress(model.sizeBytes, model.sizeBytes);
            String actualSha = sha256(part);
            if (!model.sha256.equalsIgnoreCase(actualSha)) {
                part.delete();
                throw new Exception("模型校验失败，已删除损坏文件，请重新下载。");
            }
            if (target.exists()) target.delete();
            if (!part.renameTo(target)) throw new Exception("模型文件保存失败。");
            callback.onDone(target);
        } catch (Exception e) {
            callback.onError(e.getMessage() == null ? "下载失败" : e.getMessage());
        }
    }

    private static HttpURLConnection openFollowingRedirects(String url, long rangeStart) throws Exception {
        String current = url;
        for (int i = 0; i < 8; i++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "RentalViewingNotes/0.2.0 Android");
            if (rangeStart > 0) connection.setRequestProperty("Range", "bytes=" + rangeStart + "-");
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) throw new Exception("下载重定向失败。");
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return connection;
        }
        throw new Exception("下载重定向次数过多。");
    }

    public static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[128 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L * 1024) return String.format(Locale.CHINA, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.CHINA, "%.0f MB", bytes / 1048576.0);
        return String.format(Locale.CHINA, "%.2f GB", bytes / 1073741824.0);
    }
}
