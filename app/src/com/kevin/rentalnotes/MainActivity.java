package com.kevin.rentalnotes;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 看房小本：离线记录看过的房源，算真实月成本，按清单排查问题，最后横向对比。
 * 不申请任何权限；拍照走系统相机，导入走系统文件选择器，数据只存在本机。
 */
public class MainActivity extends Activity {
    private static final int REQ_CAMERA = 20;
    private static final int REQ_GALLERY = 21;
    private static final int REQ_SAVE_REPORT = 22;
    private static final int REQ_EXPORT_BACKUP = 23;
    private static final int REQ_IMPORT_BACKUP = 24;
    private static final int MAX_PHOTOS = 12;

    private static final int C_BG = Color.parseColor("#F6F3EC");
    private static final int C_CARD = Color.WHITE;
    private static final int C_ORANGE = Color.parseColor("#C2410C");
    private static final int C_BROWN = Color.parseColor("#3F2A1D");
    private static final int C_TEXT = Color.parseColor("#33261D");
    private static final int C_MUTED = Color.parseColor("#7A6A5E");
    private static final int C_LINE = Color.parseColor("#E4D8C8");
    private static final int C_GREEN = Color.parseColor("#15803D");
    private static final int C_RED = Color.parseColor("#B91C1C");
    private static final int C_AMBER = Color.parseColor("#B45309");

    private static final String[] STATUSES = {"待看", "已看", "候选", "淘汰", "已签"};
    private static final String[][] RATINGS = {
            {"light", "采光通风"}, {"quiet", "安静程度"}, {"space", "户型空间"},
            {"facility", "装修设施"}, {"commute", "通勤便利"}, {"neighborhood", "周边配套"},
            {"value", "性价比"}
    };
    private static final String[][] CHECKLIST = {
            {"orientation", "朝向与遮挡确认"}, {"ventilation", "通风与异味"},
            {"noise", "临街/邻居噪音"}, {"mold_leak", "霉斑、渗水、返潮"},
            {"doors_windows", "门窗密封与五金"}, {"water", "水压与热水"},
            {"drain", "下水与地漏反味"}, {"electric", "插座、电路、跳闸"},
            {"appliances", "空调与家电可用"}, {"kitchen_gas", "厨房与燃气安全"},
            {"bathroom", "卫生间防水与排风"}, {"network", "手机信号与宽带"},
            {"elevator", "电梯与楼道"}, {"community", "小区环境与门禁"},
            {"parking_delivery", "停车/快递/外卖"}, {"ownership", "房产证与房东身份"},
            {"sublease", "二房东书面授权"}, {"deposit_terms", "押金退还条件与时限"},
            {"utility_price", "水电燃气计价方式"}, {"rent_loan", "无租金贷/金融分期"},
            {"furniture_list", "家具家电清单拍照"}, {"meter_readings", "水电燃气表底读数"},
            {"early_exit", "提前退租与违约责任"}, {"promises", "口头承诺写入合同"}
    };

    private final List<RentalHome> homes = new ArrayList<>();
    private final Map<String, EditText> inputs = new HashMap<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private LinearLayout container;
    private RentalHome editing;
    private String filterStatus = "全部";
    private String searchText = "";
    private File pendingPhoto;
    private Bitmap lastReportBitmap;
    private boolean compareMode;
    private boolean aiMode;
    private RentalHome aiTarget;
    private String selectedModelId = "qwen25-15b";
    private final AtomicBoolean downloadCancelled = new AtomicBoolean(false);
    private volatile boolean aiGenerating;
    private volatile boolean aiDownloading;
    private TextView aiStatusView;
    private TextView aiOutputView;
    private EditText aiQuestionInput;
    private String aiLastAnswer = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = getSharedPreferences("ai", MODE_PRIVATE);
        selectedModelId = prefs.getString("selectedModelId", "qwen25-15b");
        loadHomes();
        if (homes.isEmpty()) seedSample();
        showList();
    }

    @Override
    protected void onPause() {
        if (editing != null) {
            collectInputs(editing);
            saveHomes();
        }
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (aiMode) {
            aiMode = false;
            if (aiTarget != null) showEditor(aiTarget);
            else showList();
        } else if (editing != null || compareMode) {
            if (editing != null) {
                collectInputs(editing);
                editing.updatedAt = System.currentTimeMillis();
                saveHomes();
            }
            editing = null;
            compareMode = false;
            showList();
        } else {
            super.onBackPressed();
        }
    }

    private void seedSample() {
        RentalHome h = new RentalHome();
        h.title = "示例：地铁口一居室";
        h.area = "朝阳区";
        h.address = "看房后把小区和楼栋写在这里";
        h.source = "示例数据，可删除";
        h.layout = "1室1厅1卫";
        h.floor = "12/18层";
        h.orientation = "南";
        h.status = "候选";
        h.rent = 4200; h.depositMonths = 1; h.paymentMonths = 3;
        h.agencyFee = 2100; h.propertyFeeMonthly = 180; h.utilitiesMonthly = 260;
        h.commuteCostMonthly = 220; h.areaSqm = 48; h.commuteMinutes = 38;
        h.ratings.put("light", 5); h.ratings.put("quiet", 4); h.ratings.put("space", 4);
        h.ratings.put("facility", 4); h.ratings.put("commute", 5);
        h.ratings.put("neighborhood", 4); h.ratings.put("value", 3);
        h.checklist.put("orientation", 1); h.checklist.put("noise", 1);
        h.checklist.put("water", 1); h.checklist.put("ownership", 0);
        h.pros = "南向、离地铁近、家电齐全";
        h.cons = "租金偏高，押金退还条款还没确认";
        h.questions = "能否押一付一？空调最近是否清洗？";
        homes.add(h);
        saveHomes();
    }

    // ---------- persistence ----------
    private File dataFile() { return new File(getFilesDir(), "homes.json"); }

    private void loadHomes() {
        homes.clear();
        File file = dataFile();
        if (!file.exists()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            String text = readAll(in);
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) homes.add(RentalHome.fromJson(array.getJSONObject(i)));
        } catch (Exception e) {
            Toast.makeText(this, "读取本地记录失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void saveHomes() {
        try {
            JSONArray array = new JSONArray();
            for (RentalHome h : homes) array.put(h.toJson());
            File tmp = new File(getFilesDir(), "homes.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(array.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
                out.getFD().sync();
            }
            if (!tmp.renameTo(dataFile())) {
                try (FileOutputStream out = new FileOutputStream(dataFile())) {
                    out.write(array.toString().getBytes(StandardCharsets.UTF_8));
                }
                tmp.delete();
            }
        } catch (Exception e) {
            Toast.makeText(this, "保存失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) != -1) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private RentalScore score(RentalHome h) {
        return RentalScore.evaluate(h, RATINGS.length, CHECKLIST.length);
    }

    private String money(double v) {
        if (Math.abs(v - Math.round(v)) < 0.01) return String.format(Locale.CHINA, "%.0f", v);
        return String.format(Locale.CHINA, "%.0f", v);
    }

    // ---------- UI helpers ----------
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable bg(int color, int radius, boolean stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke) d.setStroke(dp(1), C_LINE);
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.25f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(11));
        if (primary) { d.setColor(C_ORANGE); b.setTextColor(Color.WHITE); }
        else { d.setColor(Color.WHITE); d.setStroke(dp(1), C_ORANGE); b.setTextColor(C_ORANGE); }
        b.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private Button weighted(Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, dp(8), dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(bg(C_CARD, 14, true));
        card.setPadding(dp(14), dp(12), dp(14), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    private void startPage(String title, String subtitle) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(C_BG);
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(20), dp(16), dp(30));
        scroll.addView(container);
        container.addView(text(title, 28, C_BROWN, true));
        if (subtitle != null) {
            TextView sub = text(subtitle, 15, C_MUTED, false);
            sub.setPadding(0, dp(6), 0, dp(12));
            container.addView(sub);
        }
        setContentView(scroll);
    }

    private void sectionTitle(String title, String subtitle) {
        TextView h = text(title, 20, C_BROWN, true);
        h.setPadding(0, dp(18), 0, dp(2));
        container.addView(h);
        if (subtitle != null) {
            TextView s = text(subtitle, 14, C_MUTED, false);
            s.setPadding(0, 0, 0, dp(8));
            container.addView(s);
        }
    }

    private void toast(String s) {
        mainHandler.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show());
    }

    // ---------- list ----------
    private void showList() {
        editing = null;
        compareMode = false;
        aiMode = false;
        aiTarget = null;
        inputs.clear();
        startPage("看房小本", "把看过的房都记下来，算真实月成本，再横向对比。\n不联网 · 无账号 · 无广告，照片和记录只存在本机。");

        LinearLayout actions = row();
        Button add = btn("＋ 新增房源", true);
        add.setOnClickListener(v -> {
            RentalHome h = new RentalHome();
            h.title = "新房源";
            homes.add(0, h);
            saveHomes();
            showEditor(h);
        });
        Button compare = btn("横向对比", false);
        compare.setOnClickListener(v -> showCompare());
        actions.addView(weighted(add));
        actions.addView(weighted(compare));
        container.addView(actions);

        LinearLayout backupRow = row();
        Button export = btn("导出备份", false);
        export.setOnClickListener(v -> startExportBackup());
        Button importBtn = btn("导入备份", false);
        importBtn.setOnClickListener(v -> startImportBackup());
        backupRow.addView(weighted(export));
        backupRow.addView(weighted(importBtn));
        container.addView(backupRow);

        Button ai = btn("本地 AI 建议（应用内下载模型）", true);
        ai.setOnClickListener(v -> showAiPage(null));
        container.addView(weighted(ai));

        EditText search = new EditText(this);
        search.setHint("搜索小区、区域、备注");
        search.setText(searchText);
        search.setTextSize(16);
        search.setTextColor(C_TEXT);
        search.setHintTextColor(C_MUTED);
        search.setBackground(bg(Color.WHITE, 11, true));
        search.setPadding(dp(12), dp(9), dp(12), dp(9));
        container.addView(search);
        Button searchBtn = btn("搜索", false);
        searchBtn.setOnClickListener(v -> {
            searchText = search.getText().toString().trim();
            showList();
        });
        container.addView(weighted(searchBtn));

        HorizontalScrollView chipsScroll = new HorizontalScrollView(this);
        LinearLayout chips = row();
        String[] filters = {"全部", "待看", "已看", "候选", "淘汰", "已签"};
        for (String f : filters) {
            Button chip = btn(f, f.equals(filterStatus));
            chip.setOnClickListener(v -> { filterStatus = f; showList(); });
            chips.addView(chip);
        }
        chipsScroll.addView(chips);
        container.addView(chipsScroll);

        List<RentalHome> visible = new ArrayList<>();
        for (RentalHome h : homes) {
            if (!"全部".equals(filterStatus) && !filterStatus.equals(h.status)) continue;
            if (!searchText.isEmpty()) {
                String hay = (h.title + h.area + h.address + h.notes + h.pros + h.cons).toLowerCase(Locale.CHINA);
                if (!hay.contains(searchText.toLowerCase(Locale.CHINA))) continue;
            }
            visible.add(h);
        }
        Collections.sort(visible, Comparator.comparingInt((RentalHome h) -> score(h).score).reversed());

        sectionTitle("房源（" + visible.size() + "）", "按综合分排序。分数来自你的评分和清单完成情况，不是平台推荐。");
        if (visible.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("还没有符合条件的房源。点“新增房源”，看房时逐项填。", 16, C_MUTED, false));
            container.addView(empty);
        }
        for (RentalHome h : visible) container.addView(homeCard(h, true));
    }

    private View homeCard(RentalHome h, boolean clickable) {
        RentalScore s = score(h);
        LinearLayout card = card();
        LinearLayout titleRow = row();
        TextView title = text(h.title == null || h.title.isEmpty() ? "未命名房源" : h.title, 18, C_TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView scoreView = text(s.score + "分", 18, s.score >= 70 ? C_GREEN : s.score >= 55 ? C_AMBER : C_RED, true);
        titleRow.addView(title);
        titleRow.addView(scoreView);
        card.addView(titleRow);
        String meta = joinNonEmpty(" · ", h.status, h.area, h.layout, h.floor, h.orientation);
        if (!meta.isEmpty()) card.addView(text(meta, 14, C_MUTED, false));
        card.addView(text("租金 " + money(h.rent) + " 元/月 · 真实月成本约 " + money(s.monthlyEquivalent)
                + " 元 · 首笔约 " + money(s.firstOutlay) + " 元", 15, C_TEXT, false));
        card.addView(text("通勤 " + (h.commuteMinutes > 0 ? h.commuteMinutes + " 分钟" : "未填")
                + " · 清单问题 " + s.issueCount + " 项 · 照片 " + h.photos.size() + " 张 · " + s.grade,
                14, C_MUTED, false));
        if (h.pros != null && !h.pros.trim().isEmpty()) card.addView(text("优点：" + h.pros.trim(), 14, C_GREEN, false));
        if (h.cons != null && !h.cons.trim().isEmpty()) card.addView(text("缺点：" + h.cons.trim(), 14, C_RED, false));
        if (clickable) {
            LinearLayout actions = row();
            Button edit = btn("打开记录", true);
            edit.setOnClickListener(v -> showEditor(h));
            Button candidate = btn("候选", false);
            candidate.setOnClickListener(v -> { h.status = "候选"; h.updatedAt = System.currentTimeMillis(); saveHomes(); showList(); });
            Button eliminate = btn("淘汰", false);
            eliminate.setOnClickListener(v -> { h.status = "淘汰"; h.updatedAt = System.currentTimeMillis(); saveHomes(); showList(); });
            actions.addView(weighted(edit));
            actions.addView(weighted(candidate));
            actions.addView(weighted(eliminate));
            card.addView(actions);
        }
        return card;
    }

    private String joinNonEmpty(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null || p.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(p.trim());
        }
        return sb.toString();
    }

    // ---------- compare ----------
    private List<RentalHome> compareHomes() {
        List<RentalHome> list = new ArrayList<>();
        for (RentalHome h : homes) if (!"淘汰".equals(h.status)) list.add(h);
        if (list.isEmpty()) list.addAll(homes);
        Collections.sort(list, Comparator.comparingInt((RentalHome h) -> score(h).score).reversed());
        return list;
    }

    private void showCompare() {
        editing = null;
        compareMode = true;
        aiMode = false;
        inputs.clear();
        startPage("横向对比", "真实月成本 = 租金 + 服务费 + 物业 + 水电估算 + 通勤 + 其它月费 + 中介费/12。\n首笔支出含预付租金、押金和中介费。");
        LinearLayout actions = row();
        Button back = btn("返回列表", false);
        back.setOnClickListener(v -> showList());
        Button make = btn("生成对比图", true);
        make.setOnClickListener(v -> generateReport());
        actions.addView(weighted(back));
        actions.addView(weighted(make));
        container.addView(actions);
        LinearLayout actions2 = row();
        Button shareImg = btn("分享对比图", false);
        shareImg.setOnClickListener(v -> shareReportImage());
        Button save = btn("保存 PNG", false);
        save.setOnClickListener(v -> startSaveReport());
        Button copy = btn("复制文字", false);
        copy.setOnClickListener(v -> copyReportText());
        actions2.addView(weighted(shareImg));
        actions2.addView(weighted(save));
        actions2.addView(weighted(copy));
        container.addView(actions2);
        Button aiCompare = btn("让本地 AI 分析对比", true);
        aiCompare.setOnClickListener(v -> showAiPage(null));
        container.addView(weighted(aiCompare));

        List<RentalHome> list = compareHomes();
        if (list.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text("还没有房源可对比。", 16, C_MUTED, false));
            container.addView(empty);
            return;
        }
        RentalHome bestScore = list.get(0);
        RentalHome cheapest = list.get(0);
        RentalHome shortest = null;
        for (RentalHome h : list) {
            if (score(h).monthlyEquivalent < score(cheapest).monthlyEquivalent) cheapest = h;
            if (h.commuteMinutes > 0 && (shortest == null || h.commuteMinutes < shortest.commuteMinutes)) shortest = h;
        }
        LinearLayout summary = card();
        summary.addView(text("综合分最高：" + displayTitle(bestScore) + "（" + score(bestScore).score + "分）", 16, C_TEXT, true));
        summary.addView(text("真实月成本最低：" + displayTitle(cheapest) + "（约 " + money(score(cheapest).monthlyEquivalent) + " 元/月）", 16, C_TEXT, false));
        if (shortest != null) summary.addView(text("通勤最短：" + displayTitle(shortest) + "（" + shortest.commuteMinutes + " 分钟）", 16, C_TEXT, false));
        container.addView(summary);

        int rank = 1;
        for (RentalHome h : list) {
            RentalScore s = score(h);
            LinearLayout card = card();
            card.addView(text(rank++ + ". " + displayTitle(h) + " · " + s.score + "分 · " + s.grade, 18, C_TEXT, true));
            card.addView(text(joinNonEmpty(" · ", h.status, h.area, h.layout, h.floor, h.orientation), 14, C_MUTED, false));
            card.addView(text("租金 " + money(h.rent) + " · 真实月成本 " + money(s.monthlyEquivalent)
                    + " · 首笔 " + money(s.firstOutlay) + " · 年支出(不含押金) " + money(s.annualCashExcludingDeposit), 15, C_TEXT, false));
            if (s.rentPerSqm > 0) card.addView(text("租金单价约 " + money(s.rentPerSqm) + " 元/㎡/月 · 面积 " + money(h.areaSqm) + "㎡", 14, C_MUTED, false));
            card.addView(text("通勤 " + (h.commuteMinutes > 0 ? h.commuteMinutes + " 分钟" : "未填")
                    + " · 已查清单 " + s.checkedCount + "/" + CHECKLIST.length
                    + " · 问题 " + s.issueCount + " 项", 14, C_MUTED, false));
            String issues = issueLabels(h);
            if (!issues.isEmpty()) card.addView(text("待确认/有问题：" + issues, 14, C_RED, false));
            if (h.pros != null && !h.pros.trim().isEmpty()) card.addView(text("优点：" + h.pros.trim(), 14, C_GREEN, false));
            if (h.cons != null && !h.cons.trim().isEmpty()) card.addView(text("缺点：" + h.cons.trim(), 14, C_RED, false));
            Button edit = btn("打开记录", false);
            edit.setOnClickListener(v -> showEditor(h));
            card.addView(weighted(edit));
            container.addView(card);
        }
    }

    private String displayTitle(RentalHome h) {
        return h.title == null || h.title.trim().isEmpty() ? "未命名房源" : h.title.trim();
    }

    private String issueLabels(RentalHome h) {
        StringBuilder sb = new StringBuilder();
        for (String[] item : CHECKLIST) {
            Integer v = h.checklist.get(item[0]);
            if (v != null && v == RentalScore.CHECK_ISSUE) {
                if (sb.length() > 0) sb.append("、");
                sb.append(item[1]);
            }
        }
        return sb.toString();
    }

    // ---------- editor ----------
    private EditText addInput(LinearLayout parent, String key, String label, String value,
                              String hint, boolean number, boolean multiline) {
        parent.addView(text(label, 15, C_TEXT, true));
        EditText input = new EditText(this);
        input.setText(value == null ? "" : value);
        input.setHint(hint);
        input.setTextSize(16);
        input.setTextColor(C_TEXT);
        input.setHintTextColor(C_MUTED);
        input.setHighlightColor(Color.parseColor("#FED7AA"));
        input.setBackground(bg(Color.WHITE, 11, true));
        input.setPadding(dp(12), dp(9), dp(12), dp(9));
        if (number) input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        else if (multiline) {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMinLines(2);
            input.setGravity(Gravity.TOP);
        } else input.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(4), 0, dp(10));
        input.setLayoutParams(lp);
        parent.addView(input);
        inputs.put(key, input);
        return input;
    }

    private String numText(double v) {
        if (v == 0) return "";
        if (Math.abs(v - Math.round(v)) < 0.001) return String.valueOf(Math.round(v));
        return String.format(Locale.CHINA, "%.2f", v);
    }

    private void showEditor(RentalHome home) {
        editing = home;
        compareMode = false;
        aiMode = false;
        inputs.clear();
        RentalScore s = score(home);
        startPage(displayTitle(home), "综合分 " + s.score + " · " + s.grade
                + " · 真实月成本约 " + money(s.monthlyEquivalent) + " 元 · 首笔约 " + money(s.firstOutlay) + " 元");

        LinearLayout top = row();
        Button back = btn("保存并返回", true);
        back.setOnClickListener(v -> {
            collectInputs(home);
            home.updatedAt = System.currentTimeMillis();
            saveHomes();
            showList();
        });
        Button duplicate = btn("复制一份", false);
        duplicate.setOnClickListener(v -> duplicateHome(home));
        Button delete = btn("删除", false);
        delete.setOnClickListener(v -> confirmDelete(home));
        top.addView(weighted(back));
        top.addView(weighted(duplicate));
        top.addView(weighted(delete));
        container.addView(top);
        Button aiHome = btn("让本地 AI 分析这套房", true);
        aiHome.setOnClickListener(v -> {
            collectInputs(home);
            home.updatedAt = System.currentTimeMillis();
            saveHomes();
            showAiPage(home);
        });
        container.addView(weighted(aiHome));

        sectionTitle("状态", "看完及时改状态，对比页会自动排除已淘汰房源。");
        HorizontalScrollView statusScroll = new HorizontalScrollView(this);
        LinearLayout statusRow = row();
        for (String status : STATUSES) {
            Button chip = btn(status, status.equals(home.status));
            chip.setOnClickListener(v -> {
                collectInputs(home);
                home.status = status;
                home.updatedAt = System.currentTimeMillis();
                saveHomes();
                showEditor(home);
            });
            statusRow.addView(chip);
        }
        statusScroll.addView(statusRow);
        container.addView(statusScroll);

        sectionTitle("基本信息", null);
        LinearLayout basic = card();
        addInput(basic, "title", "房源名称", home.title, "例如：望京南湖一居室", false, false);
        addInput(basic, "area", "区域", home.area, "例如：朝阳区望京", false, false);
        addInput(basic, "address", "小区/地址", home.address, "小区、楼栋、单元", false, false);
        addInput(basic, "source", "来源", home.source, "平台/中介/房东直租", false, false);
        addInput(basic, "contact", "联系人", home.contact, "姓名和电话", false, false);
        addInput(basic, "layout", "户型", home.layout, "例如：1室1厅1卫、主卧独卫", false, false);
        addInput(basic, "floor", "楼层", home.floor, "例如：12/18层", false, false);
        addInput(basic, "orientation", "朝向", home.orientation, "例如：南、东南、北", false, false);
        addInput(basic, "availableDate", "可入住日期", home.availableDate, "例如：2027-01-15", false, false);
        container.addView(basic);

        sectionTitle("费用与通勤", "把隐性费用填全，真实月成本才有意义。中介费会按 12 个月摊入月成本。");
        LinearLayout cost = card();
        addInput(cost, "rent", "月租金（元）", numText(home.rent), "例如：4200", true, false);
        addInput(cost, "depositMonths", "押金（几个月租金）", numText(home.depositMonths), "押一填 1", true, false);
        addInput(cost, "paymentMonths", "预付（几个月租金）", numText(home.paymentMonths), "付三填 3，月付填 1", true, false);
        addInput(cost, "agencyFee", "中介费（元，一次性）", numText(home.agencyFee), "没有填 0", true, false);
        addInput(cost, "serviceFeeMonthly", "服务费（元/月）", numText(home.serviceFeeMonthly), "平台月付服务费", true, false);
        addInput(cost, "propertyFeeMonthly", "物业费（元/月）", numText(home.propertyFeeMonthly), "房东承担填 0", true, false);
        addInput(cost, "utilitiesMonthly", "水电燃气估算（元/月）", numText(home.utilitiesMonthly), "按民用/商用单价估算", true, false);
        addInput(cost, "otherMonthly", "其它月费（元/月）", numText(home.otherMonthly), "网费、停车、取暖摊月等", true, false);
        addInput(cost, "commuteMinutes", "门到门通勤（分钟，单程）", home.commuteMinutes == 0 ? "" : String.valueOf(home.commuteMinutes), "含走路、等车、进站", true, false);
        addInput(cost, "commuteCostMonthly", "通勤费（元/月）", numText(home.commuteCostMonthly), "地铁/公交/共享单车", true, false);
        addInput(cost, "areaSqm", "面积（㎡）", numText(home.areaSqm), "用于算租金单价", true, false);
        Button calc = btn("保存并刷新成本", true);
        calc.setOnClickListener(v -> {
            collectInputs(home);
            home.updatedAt = System.currentTimeMillis();
            saveHomes();
            showEditor(home);
        });
        cost.addView(weighted(calc));
        container.addView(cost);

        sectionTitle("主观评分", "1 分最差，5 分最好。没把握就先不评。");
        for (String[] rating : RATINGS) {
            LinearLayout card = card();
            int current = home.ratings.containsKey(rating[0]) ? home.ratings.get(rating[0]) : 0;
            card.addView(text(rating[1] + (current > 0 ? "：" + current + " 分" : "：未评"), 16, C_TEXT, true));
            LinearLayout buttons = row();
            for (int i = 1; i <= 5; i++) {
                int value = i;
                Button b = btn(String.valueOf(i), value == current);
                b.setOnClickListener(v -> {
                    collectInputs(home);
                    home.ratings.put(rating[0], value);
                    home.updatedAt = System.currentTimeMillis();
                    saveHomes();
                    showEditor(home);
                });
                buttons.addView(weighted(b));
            }
            card.addView(buttons);
            container.addView(card);
        }

        sectionTitle("看房与签约清单", "点按钮切换：未查 → 没问题 → 有问题。签约前重点看产权、押金、租金贷和表底读数。");
        for (String[] item : CHECKLIST) {
            int state = home.checklist.containsKey(item[0]) ? home.checklist.get(item[0]) : 0;
            LinearLayout card = card();
            LinearLayout titleRow = row();
            TextView title = text(item[1], 16, C_TEXT, true);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView stateView = text(state == 1 ? "✓ 没问题" : state == 2 ? "✕ 有问题" : "未查",
                    15, state == 1 ? C_GREEN : state == 2 ? C_RED : C_AMBER, true);
            titleRow.addView(title);
            titleRow.addView(stateView);
            card.addView(titleRow);
            Button toggle = btn("切换状态", false);
            toggle.setOnClickListener(v -> {
                collectInputs(home);
                int next = (state + 1) % 3;
                home.checklist.put(item[0], next);
                home.updatedAt = System.currentTimeMillis();
                saveHomes();
                showEditor(home);
            });
            card.addView(weighted(toggle));
            container.addView(card);
        }

        sectionTitle("照片", "最多 12 张，保存在本机。建议拍客厅、卧室、厨房、卫生间、窗外、表底和损坏处。");
        LinearLayout photoCard = card();
        LinearLayout photoActions = row();
        Button camera = btn("拍照", true);
        camera.setOnClickListener(v -> takePhoto(home));
        Button gallery = btn("从相册导入", false);
        gallery.setOnClickListener(v -> importPhotos(home));
        photoActions.addView(weighted(camera));
        photoActions.addView(weighted(gallery));
        photoCard.addView(photoActions);
        if (home.photos.isEmpty()) {
            photoCard.addView(text("还没有照片。", 15, C_MUTED, false));
        } else {
            LinearLayout gridRow = null;
            for (int i = 0; i < home.photos.size(); i++) {
                if (i % 3 == 0) {
                    gridRow = row();
                    photoCard.addView(gridRow);
                }
                String photoName = home.photos.get(i);
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                ImageView image = new ImageView(this);
                Bitmap bmp = decodeSampled(new File(new File(getFilesDir(), "photos"), photoName), 420);
                if (bmp != null) image.setImageBitmap(bmp);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setBackgroundColor(Color.parseColor("#EDE4D6"));
                image.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(104)));
                image.setOnClickListener(v -> showPhoto(photoName));
                cell.addView(image);
                Button remove = btn("删除", false);
                remove.setOnClickListener(v -> {
                    collectInputs(home);
                    home.photos.remove(photoName);
                    new File(new File(getFilesDir(), "photos"), photoName).delete();
                    saveHomes();
                    showEditor(home);
                });
                cell.addView(weighted(remove));
                gridRow.addView(cell);
            }
        }
        container.addView(photoCard);

        sectionTitle("结论与待问问题", null);
        LinearLayout notes = card();
        addInput(notes, "pros", "优点", home.pros, "为什么想租它", false, true);
        addInput(notes, "cons", "缺点/风险", home.cons, "噪音、暗、费用、合同风险", false, true);
        addInput(notes, "questions", "待问房东/中介", home.questions, "能否月付、维修责任、退押金时限", false, true);
        addInput(notes, "notes", "备注", home.notes, "看房时间、天气、邻居、其它观察", false, true);
        Button save = btn("保存记录", true);
        save.setOnClickListener(v -> {
            collectInputs(home);
            home.updatedAt = System.currentTimeMillis();
            saveHomes();
            toast("已保存。");
            showEditor(home);
        });
        notes.addView(weighted(save));
        container.addView(notes);
    }

    private String inputText(String key) {
        EditText input = inputs.get(key);
        return input == null ? "" : input.getText().toString().trim();
    }

    private double inputDouble(String key, double fallback) {
        try {
            String v = inputText(key);
            return v.isEmpty() ? fallback : Double.parseDouble(v);
        } catch (Exception e) {
            return fallback;
        }
    }

    private void collectInputs(RentalHome h) {
        if (inputs.isEmpty()) return;
        h.title = inputText("title"); h.area = inputText("area"); h.address = inputText("address");
        h.source = inputText("source"); h.contact = inputText("contact"); h.layout = inputText("layout");
        h.floor = inputText("floor"); h.orientation = inputText("orientation");
        h.availableDate = inputText("availableDate");
        h.rent = inputDouble("rent", 0);
        h.depositMonths = inputDouble("depositMonths", 1);
        h.paymentMonths = inputDouble("paymentMonths", 3);
        h.agencyFee = inputDouble("agencyFee", 0);
        h.serviceFeeMonthly = inputDouble("serviceFeeMonthly", 0);
        h.propertyFeeMonthly = inputDouble("propertyFeeMonthly", 0);
        h.utilitiesMonthly = inputDouble("utilitiesMonthly", 0);
        h.otherMonthly = inputDouble("otherMonthly", 0);
        h.commuteMinutes = (int) Math.round(inputDouble("commuteMinutes", 0));
        h.commuteCostMonthly = inputDouble("commuteCostMonthly", 0);
        h.areaSqm = inputDouble("areaSqm", 0);
        h.pros = inputText("pros"); h.cons = inputText("cons");
        h.questions = inputText("questions"); h.notes = inputText("notes");
    }

    private void duplicateHome(RentalHome home) {
        try {
            collectInputs(home);
            RentalHome copy = home.copyForDuplicate();
            homes.add(0, copy);
            saveHomes();
            showEditor(copy);
            toast("已复制，照片没有复制。");
        } catch (Exception e) {
            toast("复制失败：" + e.getMessage());
        }
    }

    private void confirmDelete(RentalHome home) {
        new AlertDialog.Builder(this)
                .setTitle("删除这套房源？")
                .setMessage("记录和本机照片都会删除，无法恢复。")
                .setPositiveButton("删除", (d, w) -> {
                    for (String photo : home.photos) {
                        new File(new File(getFilesDir(), "photos"), photo).delete();
                    }
                    homes.remove(home);
                    saveHomes();
                    showList();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- photos ----------
    private File photosDir() {
        File dir = new File(getFilesDir(), "photos");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void takePhoto(RentalHome home) {
        collectInputs(home);
        saveHomes();
        if (home.photos.size() >= MAX_PHOTOS) {
            toast("每套房源最多保存 12 张照片。");
            return;
        }
        try {
            pendingPhoto = new File(photosDir(), home.id + "_" + System.currentTimeMillis() + ".jpg");
            Uri uri = Uri.parse("content://com.kevin.rentalnotes.files/photos/" + pendingPhoto.getName());
            Intent intent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri("photo", uri));
            try {
                for (android.content.pm.ResolveInfo ri : getPackageManager().queryIntentActivities(intent, 0)) {
                    grantUriPermission(ri.activityInfo.packageName, uri,
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                }
            } catch (Exception ignored) { }
            startActivityForResult(intent, REQ_CAMERA);
        } catch (Exception e) {
            toast("打不开系统相机。");
        }
    }

    private void importPhotos(RentalHome home) {
        collectInputs(home);
        saveHomes();
        if (home.photos.size() >= MAX_PHOTOS) {
            toast("每套房源最多保存 12 张照片。");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQ_GALLERY);
        } catch (Exception e) {
            toast("打不开相册选择器。");
        }
    }

    private void showPhoto(String photoName) {
        Bitmap bmp = decodeSampled(new File(photosDir(), photoName), 1600);
        if (bmp == null) {
            toast("照片预览失败。");
            return;
        }
        ImageView image = new ImageView(this);
        image.setImageBitmap(bmp);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(Color.BLACK);
        new AlertDialog.Builder(this)
                .setView(image)
                .setPositiveButton("关闭", null)
                .show();
    }

    private Bitmap decodeSampled(File file, int maxEdge) {
        try {
            if (!file.exists()) return null;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / (sample * 2) >= maxEdge) sample *= 2;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    // ---------- report ----------
    private String buildReportText() {
        List<RentalHome> list = compareHomes();
        String time = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        StringBuilder sb = new StringBuilder();
        sb.append("租房看房对比\n时间：").append(time).append("\n\n");
        int rank = 1;
        for (RentalHome h : list) {
            RentalScore s = score(h);
            sb.append(rank++).append(". ").append(displayTitle(h))
                    .append(" · ").append(s.score).append("分 · ").append(s.grade).append("\n");
            sb.append(joinNonEmpty(" · ", h.status, h.area, h.address, h.layout, h.floor, h.orientation)).append("\n");
            sb.append("租金 ").append(money(h.rent)).append(" 元/月；真实月成本约 ")
                    .append(money(s.monthlyEquivalent)).append(" 元；首笔约 ")
                    .append(money(s.firstOutlay)).append(" 元；年支出(不含押金)约 ")
                    .append(money(s.annualCashExcludingDeposit)).append(" 元\n");
            sb.append("通勤 ").append(h.commuteMinutes > 0 ? h.commuteMinutes + " 分钟" : "未填")
                    .append("；清单已查 ").append(s.checkedCount).append("/").append(CHECKLIST.length)
                    .append("；问题 ").append(s.issueCount).append(" 项\n");
            String issues = issueLabels(h);
            if (!issues.isEmpty()) sb.append("有问题：").append(issues).append("\n");
            if (h.pros != null && !h.pros.trim().isEmpty()) sb.append("优点：").append(h.pros.trim()).append("\n");
            if (h.cons != null && !h.cons.trim().isEmpty()) sb.append("缺点：").append(h.cons.trim()).append("\n");
            if (h.questions != null && !h.questions.trim().isEmpty()) sb.append("待问：").append(h.questions.trim()).append("\n");
            sb.append("\n");
        }
        sb.append("说明：真实月成本含租金、月费、通勤估算和中介费/12；首笔含预付、押金和中介费。分数来自个人评分与清单，不构成租房建议。签约前请核对产权、押金退还、水电计价和租金贷条款。");
        return sb.toString();
    }

    private void generateReport() {
        new Thread(() -> {
            try {
                Bitmap bmp = renderReportBitmap(buildReportText());
                mainHandler.post(() -> {
                    lastReportBitmap = bmp;
                    ImageView preview = new ImageView(this);
                    preview.setImageBitmap(bmp);
                    preview.setAdjustViewBounds(true);
                    preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    new AlertDialog.Builder(this)
                            .setTitle("对比图已生成")
                            .setView(preview)
                            .setPositiveButton("好", null)
                            .show();
                });
            } catch (Exception e) {
                toast("生成对比图失败：" + e.getMessage());
            }
        }).start();
    }

    private Bitmap renderReportBitmap(String report) {
        int width = 1080;
        int padding = 64;
        Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(C_TEXT);
        body.setTextSize(34);
        List<String> lines = new ArrayList<>();
        for (String raw : report.split("\n", -1)) {
            if (raw.isEmpty()) { lines.add(""); continue; }
            String rest = raw;
            while (!rest.isEmpty()) {
                int count = body.breakText(rest, true, width - padding * 2, null);
                if (count <= 0) break;
                lines.add(rest.substring(0, count));
                rest = rest.substring(count);
            }
        }
        int lineHeight = 48;
        int height = 230 + lines.size() * lineHeight + 80;
        Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.parseColor("#FFFBF5"));
        Paint header = new Paint(Paint.ANTI_ALIAS_FLAG);
        header.setColor(C_ORANGE);
        canvas.drawRect(0, 0, width, 150, header);
        Paint headerText = new Paint(Paint.ANTI_ALIAS_FLAG);
        headerText.setColor(Color.WHITE);
        headerText.setTextSize(56);
        headerText.setTypeface(Typeface.DEFAULT_BOLD);
        canvas.drawText("租房看房对比", padding, 98, headerText);
        headerText.setTextSize(28);
        headerText.setTypeface(Typeface.DEFAULT);
        canvas.drawText("看房小本 · 离线生成", padding, 136, headerText);
        int y = 215;
        boolean skipped = false;
        for (String line : lines) {
            if (!skipped && "租房看房对比".equals(line)) { skipped = true; continue; }
            if (line.matches("^\\d+\\..*")) {
                body.setColor(C_ORANGE);
                body.setTypeface(Typeface.DEFAULT_BOLD);
                body.setTextSize(38);
                y += 12;
            } else if (line.startsWith("有问题") || line.startsWith("缺点")) {
                body.setColor(C_RED);
                body.setTypeface(Typeface.DEFAULT);
                body.setTextSize(34);
            } else if (line.startsWith("优点")) {
                body.setColor(C_GREEN);
                body.setTypeface(Typeface.DEFAULT);
                body.setTextSize(34);
            } else {
                body.setColor(C_TEXT);
                body.setTypeface(Typeface.DEFAULT);
                body.setTextSize(34);
            }
            if (!line.isEmpty()) canvas.drawText(line, padding, y, body);
            y += lineHeight;
        }
        Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        small.setColor(C_MUTED);
        small.setTextSize(28);
        canvas.drawText("由“看房小本”离线生成", padding, height - 42, small);
        return bmp;
    }

    private File writeReportPng() throws Exception {
        if (lastReportBitmap == null) lastReportBitmap = renderReportBitmap(buildReportText());
        File dir = new File(getCacheDir(), "report");
        if (!dir.exists()) dir.mkdirs();
        File file = new File(dir, "rental-compare.png");
        try (FileOutputStream out = new FileOutputStream(file)) {
            if (!lastReportBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new Exception("PNG 压缩失败");
            }
        }
        return file;
    }

    private void shareReportImage() {
        new Thread(() -> {
            try {
                File file = writeReportPng();
                Uri uri = Uri.parse("content://com.kevin.rentalnotes.files/report/" + file.getName());
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("image/png");
                intent.putExtra(Intent.EXTRA_STREAM, uri);
                intent.putExtra(Intent.EXTRA_TEXT, "租房看房对比");
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("report", uri));
                mainHandler.post(() -> startActivity(Intent.createChooser(intent, "分享对比图")));
            } catch (Exception e) {
                toast("分享失败：" + e.getMessage());
            }
        }).start();
    }

    private void startSaveReport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("image/png");
        intent.putExtra(Intent.EXTRA_TITLE, "租房看房对比_"
                + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(new Date()) + ".png");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(intent, REQ_SAVE_REPORT); }
        catch (Exception e) { toast("打不开保存界面。"); }
    }

    private void copyReportText() {
        String report = buildReportText();
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("rental-compare", report));
        toast("已复制文字对比。");
    }

    // ---------- backup ----------
    private void startExportBackup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE, "看房小本备份_"
                + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.CHINA).format(new Date()) + ".json");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(intent, REQ_EXPORT_BACKUP); }
        catch (Exception e) { toast("打不开导出界面。"); }
    }

    private void startImportBackup() {
        new AlertDialog.Builder(this)
                .setTitle("导入备份？")
                .setMessage("导入会替换当前全部房源记录。备份不包含照片，导入后照片列表会清空。")
                .setPositiveButton("选择文件", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.setType("application/json");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { startActivityForResult(intent, REQ_IMPORT_BACKUP); }
                    catch (Exception e) { toast("打不开文件选择器。"); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_CAMERA) {
            if (resultCode == RESULT_OK && editing != null && pendingPhoto != null
                    && pendingPhoto.exists() && pendingPhoto.length() > 0) {
                editing.photos.add(pendingPhoto.getName());
                saveHomes();
                showEditor(editing);
            } else {
                if (pendingPhoto != null) pendingPhoto.delete();
                toast("没有拍到照片。");
            }
        } else if (requestCode == REQ_GALLERY) {
            if (resultCode == RESULT_OK && editing != null && data != null) {
                importGalleryData(data);
            }
        } else if (requestCode == REQ_SAVE_REPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                saveReportTo(data.getData());
            }
        } else if (requestCode == REQ_EXPORT_BACKUP) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                exportBackupTo(data.getData());
            }
        } else if (requestCode == REQ_IMPORT_BACKUP) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                importBackupFrom(data.getData());
            }
        }
    }

    private void importGalleryData(Intent data) {
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        RentalHome home = editing;
        new Thread(() -> {
            int added = 0;
            for (Uri uri : uris) {
                if (home.photos.size() >= MAX_PHOTOS) break;
                File outFile = new File(photosDir(), home.id + "_" + System.currentTimeMillis() + "_" + added + ".jpg");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(outFile)) {
                    if (in == null) continue;
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    if (outFile.length() > 0) {
                        home.photos.add(outFile.getName());
                        added++;
                    } else outFile.delete();
                } catch (Exception ignored) {
                    outFile.delete();
                }
            }
            int finalAdded = added;
            mainHandler.post(() -> {
                saveHomes();
                showEditor(home);
                toast(finalAdded > 0 ? "已导入 " + finalAdded + " 张照片。" : "没有导入照片。");
            });
        }).start();
    }

    private void saveReportTo(Uri uri) {
        new Thread(() -> {
            try {
                if (lastReportBitmap == null) lastReportBitmap = renderReportBitmap(buildReportText());
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new Exception("无法写入所选位置");
                    if (!lastReportBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw new Exception("PNG 压缩失败");
                    }
                }
                toast("对比图已保存。");
            } catch (Exception e) {
                toast("保存失败：" + e.getMessage());
            }
        }).start();
    }

    private void exportBackupTo(Uri uri) {
        new Thread(() -> {
            try {
                JSONObject root = new JSONObject();
                root.put("app", "rental-viewing-notes");
                root.put("version", 1);
                root.put("exportedAt", System.currentTimeMillis());
                JSONArray array = new JSONArray();
                for (RentalHome h : homes) {
                    JSONObject o = h.toJson();
                    o.put("photos", new JSONArray());
                    array.put(o);
                }
                root.put("homes", array);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new Exception("无法写入所选位置");
                    out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                }
                toast("备份已导出（不含照片）。");
            } catch (Exception e) {
                toast("导出失败：" + e.getMessage());
            }
        }).start();
    }

    private void importBackupFrom(Uri uri) {
        new Thread(() -> {
            try {
                String text;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new Exception("无法读取所选文件");
                    text = readAll(in);
                }
                JSONObject root = new JSONObject(text);
                JSONArray array = root.optJSONArray("homes");
                if (array == null) throw new Exception("备份格式不正确");
                List<RentalHome> imported = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) {
                    RentalHome h = RentalHome.fromJson(array.getJSONObject(i));
                    h.photos.clear();
                    imported.add(h);
                }
                mainHandler.post(() -> {
                    homes.clear();
                    homes.addAll(imported);
                    saveHomes();
                    showList();
                    toast("已导入 " + imported.size() + " 套房源记录。");
                });
            } catch (Exception e) {
                toast("导入失败：" + e.getMessage());
            }
        }).start();
    }
    // ---------- local AI ----------
    private void showAiPage(RentalHome target) {
        aiMode = true;
        aiTarget = target;
        editing = null;
        compareMode = false;
        inputs.clear();
        startPage("本地 AI 建议",
                (target == null ? "分析全部未淘汰房源。" : "分析：" + displayTitle(target))
                        + "\n模型只在你点下载时联网获取；下载后推理完全在本机进行，房源记录不会上传。"
                        + "\n25B/7B 级模型对手机内存和速度不现实，这里提供 0.5B–4B 的手机可行档位。");

        LinearLayout top = row();
        Button back = btn("返回", false);
        back.setOnClickListener(v -> {
            aiMode = false;
            if (target != null) showEditor(target);
            else showList();
        });
        Button rule = btn("不用模型：规则建议", false);
        rule.setOnClickListener(v -> {
            aiLastAnswer = AiAdvisor.ruleAdvice(homes, target, RATINGS, CHECKLIST);
            if (aiOutputView != null) aiOutputView.setText(aiLastAnswer);
            setAiStatus("已生成本地规则建议。下载模型后可获得更细的分析。");
        });
        top.addView(weighted(back));
        top.addView(weighted(rule));
        container.addView(top);

        aiStatusView = text(aiDeviceStatus(), 15, C_ORANGE, false);
        container.addView(aiStatusView);

        sectionTitle("选择模型", "推荐先下 Qwen2.5-1.5B。4B 模型建议 8GB 以上内存，生成会慢很多。下载支持断点续传和 SHA-256 校验。");
        for (LocalAiEngine.ModelInfo model : LocalAiEngine.MODELS) {
            container.addView(modelCard(model));
        }

        sectionTitle("提问", "可以点预设问题，也可以自己写。");
        LinearLayout questionCard = card();
        aiQuestionInput = new EditText(this);
        aiQuestionInput.setText(target == null
                ? "请综合分析这些房源，给出选择建议、议价点和签约前必须确认的事项。"
                : "请分析这套房是否值得租，给出议价点、风险和签约前必须确认的事项。");
        aiQuestionInput.setTextSize(16);
        aiQuestionInput.setTextColor(C_TEXT);
        aiQuestionInput.setHintTextColor(C_MUTED);
        aiQuestionInput.setBackground(bg(Color.WHITE, 11, true));
        aiQuestionInput.setPadding(dp(12), dp(9), dp(12), dp(9));
        aiQuestionInput.setMinLines(3);
        aiQuestionInput.setGravity(Gravity.TOP);
        questionCard.addView(aiQuestionInput);
        String[][] presets = {
                {"综合建议", "请综合分析，给出选择建议、议价点和签约前必须确认的事项。"},
                {"议价话术", "请根据费用和问题，给我一段可以直接发给房东/中介的议价话术，并说明底线。"},
                {"签约风险", "请只分析签约风险：产权、押金、租金贷、水电计价、提前退租和口头承诺，列出必须写进合同的条款。"},
                {"通勤成本", "请分析通勤时间和真实月成本是否值得，怎样谈价或调整选择。"}
        };
        LinearLayout presetRow = null;
        for (int i = 0; i < presets.length; i++) {
            if (i % 2 == 0) {
                presetRow = row();
                questionCard.addView(presetRow);
            }
            String label = presets[i][0];
            String question = presets[i][1];
            Button preset = btn(label, false);
            preset.setOnClickListener(v -> aiQuestionInput.setText(question));
            presetRow.addView(weighted(preset));
        }
        LinearLayout generateRow = row();
        Button generate = btn(aiGenerating ? "生成中…" : "生成 AI 建议", true);
        generate.setEnabled(!aiGenerating);
        generate.setOnClickListener(v -> generateAiAdvice(target));
        Button stop = btn("停止生成", false);
        stop.setOnClickListener(v -> {
            LocalAiEngine.cancelGenerate();
            setAiStatus("正在停止生成…");
        });
        generateRow.addView(weighted(generate));
        generateRow.addView(weighted(stop));
        questionCard.addView(generateRow);
        container.addView(questionCard);

        sectionTitle("AI 建议", "小模型可能出错，金额和合同条款请以记录与原件为准。");
        LinearLayout outputCard = card();
        aiOutputView = text(aiLastAnswer.isEmpty() ? "还没有生成建议。" : aiLastAnswer, 16, C_TEXT, false);
        aiOutputView.setTextIsSelectable(true);
        outputCard.addView(aiOutputView);
        LinearLayout outputActions = row();
        Button copy = btn("复制建议", false);
        copy.setOnClickListener(v -> {
            if (aiLastAnswer.isEmpty()) { toast("还没有建议可复制。"); return; }
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("rental-ai-advice", aiLastAnswer));
            toast("已复制 AI 建议。");
        });
        Button saveNote = btn(target == null ? "保存到首选房源备注" : "保存到这套房备注", false);
        saveNote.setOnClickListener(v -> saveAiAdviceToNote(target));
        outputActions.addView(weighted(copy));
        outputActions.addView(weighted(saveNote));
        outputCard.addView(outputActions);
        container.addView(outputCard);
    }

    private String aiDeviceStatus() {
        long totalRam = 0;
        try {
            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            totalRam = info.totalMem;
        } catch (Exception ignored) { }
        String ram = totalRam > 0 ? String.format(Locale.CHINA, "%.1fGB", totalRam / 1073741824.0) : "未知";
        return "本机内存约 " + ram + " · CPU " + Runtime.getRuntime().availableProcessors()
                + " 核 · " + (LocalAiEngine.isArm64() ? "arm64-v8a 可运行本地模型" : "非 arm64，本地模型不可用");
    }

    private View modelCard(LocalAiEngine.ModelInfo model) {
        boolean downloaded = LocalAiEngine.isDownloaded(this, model);
        long partial = LocalAiEngine.partialBytes(this, model);
        boolean selected = model.id.equals(selectedModelId);
        LinearLayout card = card();
        LinearLayout titleRow = row();
        TextView title = text(model.name, 17, C_TEXT, true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView state = text(downloaded ? "已下载" : partial > 0 ? "已下载 " + LocalAiEngine.formatBytes(partial) : "未下载",
                15, downloaded ? C_GREEN : C_AMBER, true);
        titleRow.addView(title);
        titleRow.addView(state);
        card.addView(titleRow);
        card.addView(text(model.description, 14, C_MUTED, false));
        card.addView(text("大小 " + model.sizeText() + " · " + model.ramAdvice + " · 许可 " + model.license,
                14, C_MUTED, false));
        ProgressBar progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgress(downloaded ? 1000 : (int) (partial * 1000 / Math.max(1, model.sizeBytes)));
        progress.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(progress);
        LinearLayout actions = row();
        Button select = btn(selected ? "当前模型" : "选用", selected);
        select.setOnClickListener(v -> {
            selectedModelId = model.id;
            getSharedPreferences("ai", MODE_PRIVATE).edit()
                    .putString("selectedModelId", selectedModelId).apply();
            showAiPage(aiTarget);
        });
        Button download = btn(downloaded ? "重新校验" : partial > 0 ? "继续下载" : "下载模型", !downloaded);
        download.setEnabled(!aiDownloading);
        download.setOnClickListener(v -> {
            selectedModelId = model.id;
            getSharedPreferences("ai", MODE_PRIVATE).edit()
                    .putString("selectedModelId", selectedModelId).apply();
            if (downloaded) verifyModel(model);
            else downloadModel(model, progress);
        });
        actions.addView(weighted(select));
        actions.addView(weighted(download));
        if (downloaded || partial > 0) {
            Button delete = btn("删除", false);
            delete.setOnClickListener(v -> confirmDeleteModel(model));
            actions.addView(weighted(delete));
        }
        card.addView(actions);
        return card;
    }

    private void setAiStatus(String message) {
        mainHandler.post(() -> {
            if (aiStatusView != null) aiStatusView.setText(message);
        });
    }

    private void downloadModel(LocalAiEngine.ModelInfo model, ProgressBar progress) {
        if (aiDownloading) return;
        new AlertDialog.Builder(this)
                .setTitle("下载 " + model.name + "？")
                .setMessage("将从 Hugging Face 下载 " + model.sizeText()
                        + " 模型文件，建议连接 Wi-Fi。下载后推理完全在本机进行，不上传房源记录。\n许可："
                        + model.license)
                .setPositiveButton("开始下载", (d, w) -> {
                    aiDownloading = true;
                    downloadCancelled.set(false);
                    setAiStatus("正在下载 " + model.name + "…可离开此页，下载会在后台继续。");
                    new Thread(() -> LocalAiEngine.download(this, model, downloadCancelled,
                            new LocalAiEngine.DownloadCallback() {
                                @Override public void onProgress(long downloaded, long total) {
                                    mainHandler.post(() -> {
                                        if (progress != null) {
                                            progress.setProgress((int) (downloaded * 1000 / Math.max(1, total)));
                                        }
                                        setAiStatus("下载 " + model.name + "："
                                                + LocalAiEngine.formatBytes(downloaded) + " / " + model.sizeText()
                                                + "（" + (downloaded * 100 / Math.max(1, total)) + "%）");
                                    });
                                }
                                @Override public void onDone(File file) {
                                    aiDownloading = false;
                                    mainHandler.post(() -> {
                                        toast(model.name + " 下载并校验完成。");
                                        if (aiMode) showAiPage(aiTarget);
                                    });
                                }
                                @Override public void onError(String message) {
                                    aiDownloading = false;
                                    mainHandler.post(() -> {
                                        setAiStatus("下载未完成：" + message);
                                        toast(message);
                                        if (aiMode) showAiPage(aiTarget);
                                    });
                                }
                            })).start();
                    showAiPage(aiTarget);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void verifyModel(LocalAiEngine.ModelInfo model) {
        setAiStatus("正在校验 " + model.name + "…");
        new Thread(() -> {
            try {
                String sha = LocalAiEngine.sha256(LocalAiEngine.modelFile(this, model));
                mainHandler.post(() -> setAiStatus(model.sha256.equalsIgnoreCase(sha)
                        ? model.name + " 校验通过，可以使用。"
                        : model.name + " 校验失败，请删除后重新下载。"));
            } catch (Exception e) {
                setAiStatus("校验失败：" + e.getMessage());
            }
        }).start();
    }

    private void confirmDeleteModel(LocalAiEngine.ModelInfo model) {
        new AlertDialog.Builder(this)
                .setTitle("删除模型？")
                .setMessage(model.name + " 将从本机删除，房源记录不受影响。")
                .setPositiveButton("删除", (d, w) -> {
                    LocalAiEngine.modelFile(this, model).delete();
                    new File(LocalAiEngine.modelDir(this), model.fileName + ".part").delete();
                    showAiPage(aiTarget);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void generateAiAdvice(RentalHome target) {
        if (aiGenerating) return;
        LocalAiEngine.ModelInfo model = LocalAiEngine.byId(selectedModelId);
        if (!LocalAiEngine.isDownloaded(this, model)) {
            toast("请先下载当前选中的模型：" + model.name);
            return;
        }
        String question = aiQuestionInput == null ? "" : aiQuestionInput.getText().toString();
        String prompt = AiAdvisor.buildPrompt(homes, target, question, RATINGS, CHECKLIST);
        aiGenerating = true;
        aiLastAnswer = "";
        if (aiOutputView != null) aiOutputView.setText("正在本机生成…首次加载模型会慢一些。");
        setAiStatus("正在用 " + model.name + " 本机推理，不联网上传记录。");
        StringBuilder streamed = new StringBuilder();
        new Thread(() -> {
            long start = System.currentTimeMillis();
            String answer = LocalAiEngine.generate(
                    LocalAiEngine.modelFile(this, model),
                    AiAdvisor.SYSTEM_PROMPT,
                    prompt,
                    640,
                    bytes -> {
                        String piece = new String(bytes, StandardCharsets.UTF_8);
                        synchronized (streamed) {
                            streamed.append(piece);
                            String snapshot = streamed.toString();
                            mainHandler.post(() -> {
                                if (aiOutputView != null) aiOutputView.setText(snapshot);
                            });
                        }
                    });
            aiGenerating = false;
            aiLastAnswer = answer;
            long seconds = Math.max(1, (System.currentTimeMillis() - start) / 1000);
            mainHandler.post(() -> {
                if (aiOutputView != null) aiOutputView.setText(answer);
                setAiStatus(model.name + " 生成完成，用时约 " + seconds + " 秒。");
                if (aiMode) showAiPage(aiTarget);
            });
        }).start();
        showAiPage(aiTarget);
    }

    private void saveAiAdviceToNote(RentalHome target) {
        if (aiLastAnswer.isEmpty()) {
            toast("还没有建议可保存。");
            return;
        }
        RentalHome home = target;
        if (home == null) {
            RentalScore bestScore = null;
            for (RentalHome h : homes) {
                if ("淘汰".equals(h.status)) continue;
                RentalScore s = score(h);
                if (home == null || s.score > bestScore.score) {
                    home = h;
                    bestScore = s;
                }
            }
        }
        if (home == null) {
            toast("没有可保存的房源。");
            return;
        }
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date());
        home.notes = (home.notes == null || home.notes.trim().isEmpty() ? "" : home.notes.trim() + "\n\n")
                + "【本地 AI 建议 " + stamp + "】\n" + aiLastAnswer;
        home.updatedAt = System.currentTimeMillis();
        saveHomes();
        toast("已保存到「" + displayTitle(home) + "」备注。");
    }

}
