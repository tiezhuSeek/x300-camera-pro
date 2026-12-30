package io.github.z905888415_beep.x300camerapro;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static io.github.z905888415_beep.x300camerapro.Options.*;

public final class MainActivity extends Activity {
    private static final class Feature {
        final int bit;
        final String badge, title, subtitle;

        Feature(int bit, String badge, String title, String subtitle) {
            this.bit = bit;
            this.badge = badge;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    /** 集中管理页面状态，避免字段散落与配置重建丢失同步结果。 */
    private static final class UiState {
        String saved;
        String savedModel = "";
        String cameraConfig;
        String cameraHealth;
        boolean busy;
        boolean ready;
        boolean sharedReady;
        int tab;
    }

    private static final String[] TAB_NAMES = {"总览", "专业", "滤镜", "水印"};
    private static final int[] TAB_GLYPHS = {R.drawable.glyph_overview, R.drawable.glyph_pro,
            R.drawable.glyph_filter, R.drawable.glyph_watermark};
    private static final String[] PAGE_TITLES = {"X300 相机增强", "专业影像", "色彩滤镜", "相机水印"};
    private static final String[] PRESET_LABELS = {"推荐预设", "全部开启", "原厂纯净"};
    private static final int[] PRESET_VALUES = {RECOMMENDED, AVAILABLE, 0};

    private static final Feature[][] PAGES = {
        {},
        {
            new Feature(PRO_VIDEO, "V4", "专业录像 V4", "新版布局 · 白平衡 · Log LUT"),
            new Feature(HUMAN, "3.5", "人文街拍 Pro", "专业测光 · 6 档画幅比例"),
            new Feature(FILM_STYLE, "24P", "电影风格模式", "电影色调 · 24帧 · 黑边水印"),
        },
        {
            new Feature(PHOTO_ULTRA, "15", "旗舰胶片滤镜", "暖光 · 冷影 · 晴天 · 人文银盐"),
            new Feature(PORTRAIT_S60, "12", "S60 拍立得人像", "拍立得四色 · 前后置人像"),
            new Feature(VIDEO_LUT, "4K", "全 4K 录像 LUT", "29 款统一管线 · 8bit 满量程"),
            new Feature(PHOTO_CLASSIC, "19", "经典城市滤镜", "黑金 · 赛博 · 镰仓 · 普罗旺斯"),
        },
        {
            new Feature(WM_PRO, "12", "旗舰旅拍水印", "蔡司 · 蓝图 · 打卡 · 坐标无框"),
            new Feature(WM_COLLAB, "7", "联名限定水印", "罗小黑 · 光遇 · 迪士尼 2026"),
            new Feature(WM_CAMPUS, "13", "高校限定水印", "毕业季 · 校徽 · 华科 · 浙大"),
        },
    };

    private static final String[][] MODELS = {
        {"跟随手机", ""}, {"X300 Pro", "vivo X300 Pro"}, {"X300 Ultra", "vivo X300 Ultra"},
        {"X300s", "vivo X300s"}, {"X500", "vivo X500"}, {"X500 Pro", "vivo X500 Pro"},
    };

    private final UiState ui = new UiState();
    private final Map<Integer, ToggleView> switches = new LinkedHashMap<>();
    private final List<ScrollView> pages = new ArrayList<>();
    private final List<View> tabs = new ArrayList<>();
    private final List<TextView> modelChips = new ArrayList<>();
    private final TextView[] pageSubs = new TextView[PAGES.length];
    private final TextView[] statusTexts = new TextView[PAGES.length];
    private final TextView[] bentoCounts = new TextView[PAGES.length];
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "x300-user-action");
        t.setDaemon(true);
        return t;
    });

    private Kit kit;
    private SharedPreferences prefs;
    private LiquidBackdropView backdrop;
    private FrostedBarLayout tabBar;
    private FrameLayout applyOrb;
    private TextView metricCount, metricMode, wmSub, syncStatus, syncSub, modelValue;
    private StripView heroStrip;
    private DialView dial;
    private SegmentedGlassView presetSeg;
    private EditText modelField;
    private volatile Process activeProc;

    @SuppressWarnings("deprecation")
    private SharedPreferences openPrefs() {
        try {
            SharedPreferences sp = getSharedPreferences(PREF, MODE_WORLD_READABLE);
            ui.sharedReady = true;
            return sp;
        } catch (SecurityException e) {
            ui.sharedReady = false;
            return getSharedPreferences(PREF, MODE_PRIVATE);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        kit = new Kit(this);
        prefs = openPrefs();
        ui.saved = prefs.getString(KEY, null);
        ui.savedModel = cleanModel(prefs.getString(MODEL_KEY, ""));
        if (state != null) {
            ui.cameraConfig = state.getString("cameraConfig", null);
            ui.cameraHealth = state.getString("cameraHealth", null);
        }

        FrameLayout root = new FrameLayout(this);
        backdrop = new LiquidBackdropView(this);
        root.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout stage = new FrameLayout(this);
        root.addView(stage, new FrameLayout.LayoutParams(-1, -1));
        for (int i = 0; i < PAGES.length; i++) {
            LinearLayout body = kit.column();
            int side = kit.px(R.dimen.page_margin);
            body.setPadding(side, kit.dp(10), side, kit.px(R.dimen.scroll_tail));
            if (i == 0) buildOverview(body); else buildSection(body, i);
            ScrollView scroll = new ScrollView(this);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
                backdrop.setScrollShift(sy);
                if (tabBar != null) tabBar.markBlurDirty();
            });
            scroll.addView(body);
            stage.addView(scroll);
            pages.add(scroll);
        }

        LinearLayout dockRow = buildSplitDock(stage);
        FrameLayout.LayoutParams dp = new FrameLayout.LayoutParams(-1, kit.px(R.dimen.tab_bar_height), Gravity.BOTTOM);
        dp.leftMargin = dp.rightMargin = kit.px(R.dimen.tab_bar_side);
        root.addView(dockRow, dp);
        setContentView(root);
        layOutEdges(root, stage, dockRow, dp);

        boolean draft = state != null && state.containsKey("draft");
        modelField.setText(draft ? state.getString("model", "") : ui.savedModel);
        select(draft ? state.getInt("draft") : ui.saved == null ? RECOMMENDED : bits(ui.saved));
        ui.ready = true;
        open(state == null ? 0 : state.getInt("tab"));
        refresh();
    }

    @Override
    protected void onDestroy() {
        Process proc = activeProc;
        if (proc != null && proc.isAlive()) proc.destroyForcibly();
        executor.shutdownNow();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void layOutEdges(View root, View stage, View dock, FrameLayout.LayoutParams dockParams) {
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop(), bottom = insets.getSystemWindowInsetBottom();
            boolean typing = bottom > kit.dp(120);
            stage.setPadding(0, top, 0, typing ? bottom : 0);
            dock.setVisibility(typing ? View.GONE : View.VISIBLE);
            dockParams.bottomMargin = Math.max(kit.px(R.dimen.tab_bar_bottom), bottom + kit.dp(8));
            dock.setLayoutParams(dockParams);
            return insets.consumeSystemWindowInsets();
        });
    }

    private void addHeader(LinearLayout body, int page) {
        LinearLayout head = kit.row();
        head.setMinimumHeight(kit.dp(50));
        int inset = kit.px(R.dimen.header_inset);
        head.setPadding(inset, 0, inset, 0);

        LinearLayout names = kit.column();
        names.addView(kit.title(PAGE_TITLES[page], R.dimen.type_screen_title, R.color.text_1));
        TextView sub = kit.prose(page == 0
                ? Build.DEVICE + " · 相机 " + cameraVersion() + " · V" + versionName()
                : "", R.color.text_2);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        names.addView(sub, Kit.fill(kit.dp(3)));
        pageSubs[page] = sub;
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView st = kit.label("● 已就绪", R.color.signal_emerald);
        statusTexts[page] = st;
        head.addView(kit.statusPill(st), Kit.wrap(kit.dp(8)));
        body.addView(head, Kit.fill(0));
    }

    private void buildOverview(LinearLayout body) {
        addHeader(body, 0);

        LinearLayout stage = kit.row();
        stage.setBackground(kit.glassSurface(R.dimen.radius_wide));
        stage.setMinimumHeight(kit.px(R.dimen.stage_height));
        stage.setPadding(kit.dp(18), kit.dp(12), kit.dp(10), kit.dp(12));

        LinearLayout left = kit.column();
        left.addView(kit.label("4K 统一管线", R.color.accent_cyan));

        LinearLayout metricRow = kit.row();
        metricRow.setGravity(Gravity.BOTTOM);
        metricCount = kit.text("7", R.dimen.type_metric, R.color.text_1, kit.heavy);
        metricCount.setIncludeFontPadding(false);
        metricRow.addView(metricCount);
        TextView total = kit.text(" / " + Integer.bitCount(AVAILABLE), R.dimen.type_metric_sub, R.color.text_2, kit.medium);
        total.setPadding(0, 0, 0, kit.dp(6));
        metricRow.addView(total);
        left.addView(metricRow, Kit.fill(kit.dp(6)));

        metricMode = kit.label("推荐预设", R.color.accent_cyan);
        left.addView(metricMode, Kit.fill(kit.dp(4)));

        heroStrip = new StripView(kit, Integer.bitCount(AVAILABLE));
        left.addView(heroStrip, Kit.fill(kit.dp(10)));
        stage.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        dial = new DialView(kit, kit.px(R.dimen.object_size), Integer.bitCount(AVAILABLE));
        stage.addView(dial, Kit.wrap(kit.dp(4)));
        body.addView(stage, Kit.fill(kit.dp(12)));

        presetSeg = new SegmentedGlassView(kit, PRESET_LABELS);
        presetSeg.setOnSelectListener(idx -> {
            int val = PRESET_VALUES[idx];
            if (val == 0) modelField.setText("");
            select(val);
        });
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(-1, kit.px(R.dimen.segment_height));
        segLp.topMargin = kit.px(R.dimen.tile_gap);
        body.addView(presetSeg, segLp);

        int gap = kit.px(R.dimen.tile_gap);
        int bh = kit.px(R.dimen.bento_height);
        LinearLayout r1 = kit.row();
        r1.addView(bentoTile(1, R.drawable.glyph_pro, "专业影像", "V4 · 街拍 · 24P", v -> open(1)),
                Kit.share(0, bh, 1f));
        r1.addView(bentoTile(2, R.drawable.glyph_filter, "色彩滤镜", "4K LUT · 拍立得", v -> open(2)),
                Kit.share(gap, bh, 1f));
        body.addView(r1, Kit.fill(gap));

        LinearLayout r2 = kit.row();
        View wmCard = bentoTile(3, R.drawable.glyph_watermark, "相机水印", "", v -> open(3));
        r2.addView(wmCard, Kit.share(0, bh, 1f));
        r2.addView(syncBentoTile(), Kit.share(gap, bh, 1f));
        body.addView(r2, Kit.fill(gap));

        LinearLayout actions = kit.row();
        actions.addView(kit.actionPill(R.drawable.glyph_restart, "保存并重开相机", true, v -> save(true)),
                Kit.share(0, kit.px(R.dimen.action_height), 1.45f));
        actions.addView(kit.actionPill(R.drawable.glyph_save, "仅保存", false, v -> save(false)),
                Kit.share(gap, kit.px(R.dimen.action_height), 1f));
        body.addView(actions, Kit.fill(kit.dp(14)));
    }

    private View bentoTile(int page, int glyphId, String name, String subtitle, View.OnClickListener click) {
        LinearLayout card = kit.column();
        card.setBackground(kit.glassSurface(R.dimen.radius_tile));
        card.setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12));

        LinearLayout top = kit.row();
        top.addView(kit.glyph(glyphId, R.color.accent_cyan, kit.dp(20)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView cnt = kit.label("0/0", R.color.text_1);
        bentoCounts[page] = cnt;
        top.addView(cnt);
        card.addView(top);

        card.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        card.addView(kit.title(name, R.dimen.type_bento_title, R.color.text_1));
        TextView sub = kit.prose(subtitle, R.color.text_2);
        if (page == 3) wmSub = sub;
        card.addView(sub, Kit.fill(kit.dp(2)));
        kit.pressable(card, click);
        return card;
    }

    private View syncBentoTile() {
        LinearLayout card = kit.column();
        card.setBackground(kit.glassSurface(R.dimen.radius_tile));
        card.setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12));

        LinearLayout top = kit.row();
        top.addView(kit.glyph(R.drawable.glyph_save, R.color.accent_cyan, kit.dp(20)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        syncStatus = kit.label("点按核对", R.color.text_2);
        top.addView(syncStatus);
        card.addView(top);

        card.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        card.addView(kit.title("读取核对", R.dimen.type_bento_title, R.color.text_1));
        syncSub = kit.prose("默认推荐", R.color.text_2);
        card.addView(syncSub, Kit.fill(kit.dp(2)));
        kit.pressable(card, v -> check());
        return card;
    }

    private void buildSection(LinearLayout body, int page) {
        addHeader(body, page);
        if (page == 3) body.addView(buildModelCard(), Kit.fill(kit.dp(12)));

        LinearLayout sheet = kit.column();
        sheet.setBackground(kit.glassSurface(R.dimen.radius_wide));
        sheet.setPadding(kit.dp(14), kit.dp(4), kit.dp(14), kit.dp(4));

        Feature[] items = PAGES[page];
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                View sep = new View(this);
                sep.setBackgroundColor(kit.color(R.color.divider));
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, kit.px(R.dimen.hairline));
                sp.leftMargin = kit.px(R.dimen.badge_size) + kit.dp(12);
                sheet.addView(sep, sp);
            }
            sheet.addView(buildFeatureRow(items[i]));
        }
        body.addView(sheet, Kit.fill(kit.dp(12)));
    }

    private View buildFeatureRow(Feature f) {
        LinearLayout row = kit.row();
        row.setMinimumHeight(kit.px(R.dimen.row_height));
        row.setPadding(0, kit.dp(10), 0, kit.dp(10));

        row.addView(kit.badge(f.badge));
        LinearLayout mid = kit.column();
        mid.addView(kit.title(f.title, R.dimen.type_row_title, R.color.text_1));
        mid.addView(kit.prose(f.subtitle, R.color.text_2), Kit.fill(kit.dp(2)));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(0, -2, 1f);
        mp.leftMargin = kit.dp(12);
        row.addView(mid, mp);

        ToggleView toggle = new ToggleView(kit);
        toggle.setContentDescription(f.title);
        row.addView(toggle, Kit.wrap(kit.dp(10)));
        switches.put(f.bit, toggle);
        toggle.setOnCheckedChangeListener((button, on) -> refresh());
        kit.pressable(row, v -> toggle.toggle());
        return row;
    }

    private View buildModelCard() {
        LinearLayout card = kit.column();
        card.setBackground(kit.glassSurface(R.dimen.radius_wide));
        card.setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12));

        LinearLayout cap = kit.row();
        cap.addView(kit.label("水印机型", R.color.text_1), new LinearLayout.LayoutParams(0, -2, 1f));
        modelValue = kit.label("", R.color.accent_cyan);
        cap.addView(modelValue);
        card.addView(cap);

        modelField = new EditText(this);
        modelField.setTypeface(kit.bold);
        modelField.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(R.dimen.type_field));
        modelField.setTextColor(kit.color(R.color.text_1));
        modelField.setHintTextColor(kit.color(R.color.text_3));
        modelField.setHint("跟随手机 · " + phoneModel());
        modelField.setContentDescription("水印机型");
        modelField.setSingleLine(true);
        modelField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        modelField.setImeOptions(EditorInfo.IME_ACTION_DONE);
        modelField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MODEL_MAX)});
        modelField.setPadding(kit.dp(14), 0, kit.dp(14), 0);
        modelField.setMinHeight(kit.px(R.dimen.field_height));
        modelField.setBackground(kit.glassField(false));
        modelField.setOnFocusChangeListener((v, on) -> v.setBackground(kit.glassField(on)));
        modelField.setOnEditorActionListener((v, action, event) -> {
            doneTyping();
            return false;
        });
        modelField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refresh(); }
        });
        card.setFocusableInTouchMode(true);
        card.addView(modelField, Kit.fill(kit.dp(10)));

        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = kit.row();
        for (int i = 0; i < MODELS.length; i++) {
            final String model = MODELS[i][1];
            TextView chip = kit.chip(MODELS[i][0], v -> {
                modelField.setText(model);
                doneTyping();
            });
            modelChips.add(chip);
            LinearLayout.LayoutParams cp = Kit.wrap(i == 0 ? 0 : kit.dp(8));
            cp.height = kit.px(R.dimen.chip_height);
            chips.addView(chip, cp);
        }
        scroll.addView(chips);
        card.addView(scroll, Kit.fill(kit.dp(10)));
        return card;
    }

    private void doneTyping() {
        modelField.clearFocus();
        ((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(modelField.getWindowToken(), 0);
    }

    private LinearLayout buildSplitDock(View stage) {
        LinearLayout row = kit.row();
        tabBar = new FrostedBarLayout(kit, TAB_NAMES.length);
        tabBar.bindBlurSources(backdrop, stage);
        LinearLayout inner = kit.row();
        int pad = kit.dp(4);
        inner.setPadding(pad, pad, pad, pad);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            LinearLayout item = kit.column();
            item.setGravity(Gravity.CENTER);
            item.addView(kit.glyph(TAB_GLYPHS[i], R.color.text_1, kit.px(R.dimen.tab_glyph)));
            TextView name = kit.text(TAB_NAMES[i], R.dimen.type_tab, R.color.text_1, kit.bold);
            LinearLayout.LayoutParams lp = Kit.wrap(0);
            lp.topMargin = kit.dp(3);
            item.addView(name, lp);
            item.setContentDescription(TAB_NAMES[i]);
            kit.pressable(item, v -> open(index));
            inner.addView(item, new LinearLayout.LayoutParams(0, -1, 1f));
            tabs.add(item);
        }
        tabBar.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        int h = kit.px(R.dimen.tab_bar_height);
        row.addView(tabBar, new LinearLayout.LayoutParams(0, h, 1f));

        applyOrb = new FrameLayout(this);
        applyOrb.setBackground(kit.glassSurface(R.dimen.radius_full));
        applyOrb.addView(kit.glyph(R.drawable.glyph_restart, R.color.text_1, kit.dp(22)),
                new FrameLayout.LayoutParams(kit.dp(22), kit.dp(22), Gravity.CENTER));
        applyOrb.setContentDescription("保存并重开相机");
        kit.pressable(applyOrb, v -> save(true));
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(h, h);
        op.leftMargin = kit.dp(10);
        row.addView(applyOrb, op);
        return row;
    }

    private void open(int index) {
        if (index != ui.tab && modelField.hasFocus()) doneTyping();
        boolean animate = ui.tab != index && ui.ready;
        ui.tab = index;
        for (int i = 0; i < pages.size(); i++) {
            pages.get(i).setVisibility(i == index ? View.VISIBLE : View.GONE);
            tabs.get(i).setSelected(i == index);
            tabs.get(i).setAlpha(i == index ? 1f : 0.68f);
        }
        backdrop.setScrollShift(pages.get(index).getScrollY());
        tabBar.selectTab(index, animate);
        tabBar.markBlurDirty();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName.replaceAll("-.*", "");
        } catch (Exception e) {
            return "2.7.0";
        }
    }

    private String cameraVersion() {
        try {
            return getPackageManager().getPackageInfo(CAM, 0).versionName;
        } catch (Exception e) {
            return "未知";
        }
    }

    private static String phoneModel() {
        try {
            Object name = Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                    .invoke(null, "ro.vivo.market.name");
            if (name instanceof String && !((String) name).isEmpty()) return (String) name;
        } catch (Exception ignored) {}
        return Build.MODEL;
    }

    // ---- 状态 ----

    private int selection() {
        int result = 0;
        for (Map.Entry<Integer, ToggleView> e : switches.entrySet()) {
            if (e.getValue().isChecked()) result |= e.getKey();
        }
        return result & AVAILABLE;
    }

    private String model() {
        return cleanModel(modelField.getText().toString());
    }

    private void select(int value) {
        boolean was = ui.ready;
        ui.ready = false;
        for (Map.Entry<Integer, ToggleView> e : switches.entrySet()) {
            e.getValue().setChecked((value & e.getKey()) != 0);
        }
        ui.ready = was;
        refresh();
    }

    private int changes(int b, String model) {
        return Integer.bitCount(b ^ (ui.saved == null ? RECOMMENDED : bits(ui.saved)))
                + (model.equals(ui.savedModel) ? 0 : 1);
    }

    private void refresh() {
        if (!ui.ready) return;
        int b = selection();
        String model = model();
        int count = Integer.bitCount(b);
        int changed = changes(b, model);
        boolean dirty = ui.sharedReady && (ui.saved == null || changed > 0);

        metricCount.setText(String.valueOf(count));
        dial.set(count);
        boolean[] allCells = new boolean[Integer.bitCount(AVAILABLE)];
        int ci = 0;
        for (int p = 1; p < PAGES.length; p++) {
            int on = 0;
            for (Feature f : PAGES[p]) {
                boolean checked = (b & f.bit) != 0;
                if (checked) on++;
                if (ci < allCells.length) allCells[ci++] = checked;
            }
            bentoCounts[p].setText(on + "/" + PAGES[p].length);
            pageSubs[p].setText("已启用 " + on + " / " + PAGES[p].length + " 项");
        }
        heroStrip.set(allCells);

        int presetIdx = b == RECOMMENDED ? 0 : b == AVAILABLE ? 1 : b == 0 ? 2 : -1;
        presetSeg.setSelectedIndex(presetIdx, true);
        metricMode.setText(presetIdx >= 0 ? PRESET_LABELS[presetIdx] : "自定义");

        String shownModel = model.isEmpty() ? phoneModel() : ModelNameFix.shown(model);
        wmSub.setText(model.isEmpty() ? "跟随 · " + phoneModel() : shownModel);
        modelValue.setText(shownModel);
        for (int i = 0; i < MODELS.length; i++) kit.chipSelected(modelChips.get(i), MODELS[i][1].equals(model));

        if (ui.cameraHealth != null && !ui.cameraHealth.isEmpty()) {
            syncSub.setText(ui.cameraHealth);
        } else {
            syncSub.setText(ui.cameraConfig != null ? ui.cameraConfig : ui.saved == null ? "默认推荐" : "已存配置");
        }
        if (applyOrb != null) {
            applyOrb.setBackground(dirty ? kit.glassHighlight(R.dimen.radius_full) : kit.glassSurface(R.dimen.radius_full));
        }
        if (tabBar != null) tabBar.markBlurDirty();

        if (ui.busy) return;
        String expected = ui.saved == null ? "default:" + RECOMMENDED : ui.saved;
        if (!ui.sharedReady) {
            setStatus("! 未接管", R.color.signal_amber);
        } else if (ui.cameraConfig != null && ui.cameraConfig.equals(expected) && changed == 0) {
            setStatus("✓ 已同步", R.color.signal_emerald);
        } else if (changed > 0) {
            setStatus("● 待保存", R.color.accent_cyan);
        } else {
            setStatus("● 已就绪", R.color.signal_emerald);
        }
    }

    private void setStatus(String label, int colorId) {
        int c = kit.color(colorId);
        for (TextView t : statusTexts) {
            if (t == null) continue;
            t.setText(label);
            t.setTextColor(c);
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("draft", selection());
        state.putString("model", modelField.getText().toString());
        state.putInt("tab", ui.tab);
        state.putString("cameraConfig", ui.cameraConfig);
        state.putString("cameraHealth", ui.cameraHealth);
        super.onSaveInstanceState(state);
    }

    // ---- 动作 ----

    private void save(boolean restart) {
        if (ui.busy) return;
        if (!ui.sharedReady) {
            toast("请在 LSPosed 中启用模块");
            return;
        }
        String next = pack(System.currentTimeMillis(), selection());
        String model = model();
        try {
            if (!prefs.edit().putString(KEY, next).putString(MODEL_KEY, model).commit()) {
                toast("保存失败");
                return;
            }
        } catch (Exception e) {
            toast("保存失败，请检查 LSPosed");
            return;
        }
        ui.saved = next;
        ui.savedModel = model;
        ui.cameraConfig = null;
        ui.cameraHealth = null;
        syncStatus.setText("待核对");
        syncStatus.setTextColor(kit.color(R.color.text_2));
        refresh();
        if (!restart) {
            toast("已保存，重开相机生效");
            return;
        }
        runCommand(true);
    }

    private void check() {
        if (ui.busy) return;
        if (changes(selection(), model()) > 0) {
            toast("请先保存当前改动");
            return;
        }
        runCommand(false);
    }

    private static final String RESTART = "[ -n \"$(getprop log.tag.X300Fix)\" ] || setprop log.tag.X300Fix I; "
            + "am force-stop com.android.camera && ! pidof com.android.camera >/dev/null";
    private static final String CHECK = "set -- $(pidof com.android.camera); [ $# -ge 1 ] || exit 4; "
            + "p=$1; out=$(logcat -b all -d --pid=$p -s 'X300Fix:I' '*:S'); "
            + "r=$(printf '%s\\n' \"$out\" | grep -F 'CONFIG ' | tail -n 1); "
            + "h=$(printf '%s\\n' \"$out\" | grep -F 'HEALTH ' | tail -n 1); "
            + "if [ -n \"$r\" ]; then echo \"$r\"; [ -n \"$h\" ] && echo \"$h\"; exit 0; fi; "
            + "[ -n \"$(getprop log.tag.X300Fix)\" ] && exit 6; setprop log.tag.X300Fix I; exit 5";

    private void runCommand(final boolean restart) {
        ui.busy = true;
        setStatus(restart ? "重开中…" : "核对中…", R.color.accent_cyan);
        final String expected = ui.saved == null ? "default:" + RECOMMENDED : ui.saved;
        executor.execute(() -> {
            int code = -1;
            String configLine = "", healthLine = "";
            Process proc = null;
            try {
                proc = new ProcessBuilder("su", "-c", restart ? RESTART : CHECK).redirectErrorStream(true).start();
                activeProc = proc;
                if (proc.waitFor(10, TimeUnit.SECONDS)) {
                    code = proc.exitValue();
                    if (code == 0 && !restart) {
                        try (BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                if (line.contains("CONFIG ")) configLine = line;
                                else if (line.contains("HEALTH ")) healthLine = line;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (proc != null && proc.isAlive()) proc.destroyForcibly();
                if (activeProc == proc) activeProc = null;
            }
            final int result = code;
            final String record = configLine;
            final String health = healthLine;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                ui.busy = false;
                if (restart) finishRestart(result == 0); else finishCheck(result, record, health, expected);
            });
        });
    }

    private void finishRestart(boolean stopped) {
        refresh();
        if (!stopped) {
            toast("已保存，请授权 Root 或手动重开相机");
            return;
        }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(CAM);
            if (i == null) i = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).setPackage(CAM);
            startActivity(i);
        } catch (Exception e) {
            toast("请手动打开原相机");
        }
    }

    private static String summarizeHealth(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        int idx = raw.indexOf("HEALTH ");
        if (idx < 0) return null;
        String body = raw.substring(idx + 7).trim();
        StringBuilder sb = new StringBuilder();
        for (String tok : body.split("\\s+")) {
            if (tok.startsWith("tierB=") || tok.startsWith("wm=") || tok.startsWith("look=")) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(tok.replace("tierB=", "B").replace("wm=", "WM").replace("look=", "LUT"));
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    private void finishCheck(int code, String record, String health, String expected) {
        if (code == 5) {
            syncStatus.setText("需重开");
            syncStatus.setTextColor(kit.color(R.color.signal_amber));
            toast("已放开日志，请重开相机再核对");
            refresh();
            return;
        }
        if (code != 0 && code != 6) {
            syncStatus.setText("未读取");
            syncStatus.setTextColor(kit.color(R.color.signal_amber));
            toast("请先打开相机并确认 Root 授权");
            refresh();
            return;
        }
        Matcher m = Pattern.compile("CONFIG (default:[0-9]+|" + VALUE_PATTERN + ") source=LSPosed").matcher(record);
        if (!m.find()) {
            syncStatus.setText("无记录");
            syncStatus.setTextColor(kit.color(R.color.signal_amber));
            toast("未找到相机配置日志");
            refresh();
            return;
        }
        ui.cameraConfig = m.group(1);
        ui.cameraHealth = summarizeHealth(health);
        boolean matched = ui.cameraConfig.equals(expected);
        syncStatus.setText(matched ? "✓ 一致" : "× 旧配置");
        syncStatus.setTextColor(kit.color(matched ? R.color.signal_emerald : R.color.signal_amber));
        toast(matched ? "相机已读取最新配置" : "请重开相机生效");
        refresh();
    }
}
