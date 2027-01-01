package com.ztesfyfi.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.GridLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;

/** 简洁设置中心：输入、外观与 Cloudflare 同步。 */
public class SettingsActivity extends Activity {
    private static final int REQ_SKIN = 1001;
    private static final int REQ_IMPORT_WORDS = 1002;
    private static final int REQ_EXPORT_WORDS = 1003;
    private static final int REQ_EXPORT_MISSING = 1004;
    private static final String MISSING_CHARS_KEY = "missing_char_feedback";
    private static final int MAX_IMPORT_BYTES = 8 * 1024 * 1024;
    private static final int ACCENT = Color.rgb(45, 105, 220);
    private int TEXT = Color.rgb(32, 35, 40);
    private int MUTED = Color.rgb(112, 118, 128);
    private int PAGE_BG = Color.rgb(246, 247, 249);
    private int CARD_BG = Color.WHITE;
    private int FIELD_BG = Color.rgb(248, 249, 251);
    private int BORDER = Color.rgb(226, 229, 234);
    private int activePage = -1;
    private ScrollView settingsScroll;
    private final int[] pageScrollPositions = new int[4];
    private boolean appliedDarkMode;
    private SharedPreferences prefs;
    private TextView imeStatus;
    private TextView imeSummary;
    private TextView skinStatus;
    private TextView syncStatus;
    private Button syncButton;
    private TextView userWordStatus;
    private TextView phraseStatus;
    private Button clearUserWordsButton;
    private final java.util.List<LinearLayout> settingsPageViews = new java.util.ArrayList<>();
    private final java.util.List<TextView> settingsTabViews = new java.util.ArrayList<>();

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 把颜色向目标色按比例混合（ratio 0~1）：按钮渐变、禁用底色都用它。 */
    private static int blend(int color, int target, float ratio) {
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) + (Color.red(target) - Color.red(color)) * ratio),
                Math.round(Color.green(color) + (Color.green(target) - Color.green(color)) * ratio),
                Math.round(Color.blue(color) + (Color.blue(target) - Color.blue(color)) * ratio));
    }

    private boolean isDarkModeEnabled() {
        boolean follow = getSharedPreferences("myime", MODE_PRIVATE)
                .getBoolean("follow_system_dark", true);
        return follow && (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private void applyPalette(boolean dark) {
        appliedDarkMode = dark;
        TEXT = dark ? Color.rgb(238, 240, 244) : Color.rgb(32, 35, 40);
        MUTED = dark ? Color.rgb(165, 172, 184) : Color.rgb(112, 118, 128);
        PAGE_BG = dark ? Color.rgb(18, 20, 24) : Color.rgb(246, 247, 249);
        CARD_BG = dark ? Color.rgb(30, 33, 39) : Color.WHITE;
        FIELD_BG = dark ? Color.rgb(39, 43, 51) : Color.rgb(248, 249, 251);
        BORDER = dark ? Color.rgb(65, 71, 82) : Color.rgb(226, 229, 234);
    }

    @Override
    protected void onCreate(Bundle state) {
        applyPalette(isDarkModeEnabled());
        setTheme(appliedDarkMode ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        CrashDiagnostics.install(this);
        CrashDiagnostics.log("settings", "settings_opened", "activity_created");
        prefs = getSharedPreferences("myime", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAGE_BG);
        imeSummary = text("● 检查输入法状态…", 14, MUTED, true);
        imeSummary.setPadding(dp(16), dp(12), dp(16), dp(12));
        root.addView(imeSummary, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));

        ScrollView scroll = new ScrollView(this);
        settingsScroll = scroll;
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAGE_BG);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(22), dp(16), dp(28));
        // Keep the settings content pinned to the activity's full available width.
        // Explicit width avoids a narrow/wrap-content measurement during first layout.
        scroll.addView(page, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView title = text("设置", 26, TEXT, true);
        page.addView(title);
        TextView subtitle = text("MyIME  ·  " + versionText(), 13, MUTED, false);
        subtitle.setPadding(0, dp(4), 0, dp(18));
        page.addView(subtitle);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(CARD_BG);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        page.addView(tabs, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        LinearLayout pages = new LinearLayout(this);
        pages.setOrientation(LinearLayout.VERTICAL);
        page.addView(pages, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        String[] sectionNames = {"输入", "词库", "外观", "同步"};
        for (int i = 0; i < sectionNames.length; i++) {
            final int index = i;
            TextView tab = text(sectionNames[i], 14, MUTED, true);
            tab.setGravity(android.view.Gravity.CENTER);
            tab.setOnClickListener(v -> selectSettingsPage(index));
            tabs.addView(tab, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1));
            settingsTabViews.add(tab);
            LinearLayout section = new LinearLayout(this);
            section.setOrientation(LinearLayout.VERTICAL);
            section.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
            pages.addView(section);
            settingsPageViews.add(section);
        }

        LinearLayout inputPage = settingsPageViews.get(0);
        LinearLayout dataPage = settingsPageViews.get(1);
        LinearLayout appearancePage = settingsPageViews.get(2);
        LinearLayout syncPage = settingsPageViews.get(3);

        // 输入设置
        LinearLayout inputCard = card(inputPage, "输入设置");
        imeStatus = text("", 13, MUTED, false);
        imeStatus.setPadding(0, 0, 0, dp(10));
        inputCard.addView(imeStatus);
        Button enableImeButton = addButton(inputCard, "启用输入法", v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        Button chooseImeButton = addButton(inputCard, "选择当前输入法", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });

        GridLayout modes = new GridLayout(this);
        modes.setColumnCount(2);
        modes.setUseDefaultMargins(true);
        String[][] modeOptions = {
                {"拼音 26 键", "pinyin"},
                {"拼音 9 键", "pinyin9"},
                {"双拼", "shuangpin"},
                {"U 拆字", "u"},
                {"86 五笔", "wubi"},
                {"笔画", "stroke"},
                {"英文 26 键", "english"},
                {"英文 9 键", "english9"},
                {"粤拼", "jyutping"}
        };
        // 优先使用完整 default_mode（例如 english9），旧版本只保存英文开关时再回退。
        String savedMode = prefs.getString("default_mode",
                prefs.getBoolean("default_english_mode", false) ? "english" : "pinyin");
        int checkedId = -1;
        for (int i = 0; i < modeOptions.length; i++) {
            RadioButton option = new RadioButton(this);
            option.setId(100 + i);
            option.setText(modeOptions[i][0]);
            option.setTextColor(TEXT);
            option.setPadding(0, dp(3), 0, dp(3));
            GridLayout.LayoutParams optionLp = new GridLayout.LayoutParams();
            optionLp.width = 0;
            optionLp.height = dp(48);
            optionLp.columnSpec = GridLayout.spec(i % 2, 1f);
            optionLp.rowSpec = GridLayout.spec(i / 2);
            modes.addView(option, optionLp);
            if (modeOptions[i][1].equals(savedMode)) checkedId = option.getId();
        }
        if (checkedId < 100) {
            // 偏好值可能来自旧版本或手工编辑；必须保证界面始终有一个有效选中项。
            savedMode = "pinyin";
            checkedId = 100;
            prefs.edit().putString("default_mode", savedMode)
                    .putBoolean("default_english_mode", false).apply();
        }
        if (checkedId >= 100) {
            int selectedIndex = checkedId - 100;
            for (int i = 0; i < modes.getChildCount(); i++) {
                ((RadioButton) modes.getChildAt(i)).setChecked(i == selectedIndex);
            }
        }
        inputCard.addView(modes);
        TextView modeHint = text(modeDescription(savedMode), 12, MUTED, false);
        modeHint.setPadding(0, dp(4), 0, dp(8));
        inputCard.addView(modeHint);
        for (int i = 0; i < modeOptions.length; i++) {
            final int index = i;
            ((RadioButton) modes.getChildAt(i)).setOnClickListener(v -> {
                for (int j = 0; j < modes.getChildCount(); j++) {
                    ((RadioButton) modes.getChildAt(j)).setChecked(j == index);
                }
                String selectedMode = modeOptions[index][1];
                prefs.edit().putString("default_mode", selectedMode)
                        .putBoolean("default_english_mode", selectedMode.startsWith("english")).apply();
                modeHint.setText(modeDescription(selectedMode));
                Toast.makeText(this, "默认输入方式已保存", Toast.LENGTH_SHORT).show();
            });
        }

        CheckBox showRare = new CheckBox(this);
        showRare.setText("显示生僻字（关闭时同音候选只显示常用字）");
        showRare.setTextColor(TEXT);
        showRare.setChecked(prefs.getBoolean("show_rare_chars", false));
        showRare.setPadding(0, dp(8), 0, dp(8));
        showRare.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean("show_rare_chars", checked).apply());
        inputCard.addView(showRare);

        LinearLayout diagnosticsCard = card(inputPage, "故障诊断");
        diagnosticsCard.addView(text(
                "如果输入法闪退或键盘突然消失，重新打开设置后复制诊断日志并发给开发者。"
                        + "日志仅保存在本机，不包含输入内容、候选词或剪贴板内容。",
                12, MUTED, false));
        addButton(diagnosticsCard, "复制诊断日志", v -> copyDiagnosticsLog());

        LinearLayout feedbackCard = card(inputPage, "按键反馈");
        CheckBox keyVibrate = new CheckBox(this);
        keyVibrate.setText("按键振动");
        keyVibrate.setTextColor(TEXT);
        keyVibrate.setChecked(prefs.getBoolean("key_vibrate_enabled", false));
        keyVibrate.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean("key_vibrate_enabled", checked).apply());
        feedbackCard.addView(keyVibrate);
        CheckBox keySound = new CheckBox(this);
        keySound.setText("按键音");
        keySound.setTextColor(TEXT);
        keySound.setChecked(prefs.getBoolean("key_sound_enabled", false));
        keySound.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean("key_sound_enabled", checked).apply());
        feedbackCard.addView(keySound);
        feedbackCard.addView(text("振动强度", 13, MUTED, false));
        TextView feedbackLevel = text("", 13, TEXT, true);
        SeekBar intensity = new SeekBar(this);
        intensity.setMax(2);
        intensity.setProgress(Math.max(0, Math.min(2,
                prefs.getInt("key_feedback_level", 2) - 1)));
        String[] intensityNames = {"轻", "中", "强"};
        feedbackLevel.setText(intensityNames[intensity.getProgress()]);
        intensity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                feedbackLevel.setText(intensityNames[progress]);
                if (fromUser) prefs.edit().putInt("key_feedback_level", progress + 1).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        feedbackCard.addView(feedbackLevel);
        feedbackCard.addView(intensity, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        feedbackCard.addView(text("按键音和振动默认关闭；强度仅影响振动。", 12, MUTED, false));



        // 词库和个人数据
        LinearLayout dataCard = card(dataPage, "个人词库");
        int phraseCount = countLines(prefs.getString("phrases", ""));
        int wordCount = countLines(prefs.getString("user_words", ""));
        phraseStatus = text("常用语  " + phraseCount + " 条  ›", 14, ACCENT, true);
        phraseStatus.setPadding(0, dp(8), 0, dp(8));
        phraseStatus.setMinHeight(dp(48));
        phraseStatus.setGravity(android.view.Gravity.CENTER_VERTICAL);
        phraseStatus.setOnClickListener(v -> showPhraseManager());
        dataCard.addView(phraseStatus);
        userWordStatus = text("自造词  " + wordCount + " 条", 14, TEXT, false);
        userWordStatus.setPadding(0, dp(10), 0, dp(10));
        dataCard.addView(userWordStatus);
        LinearLayout transferRow = new LinearLayout(this);
        transferRow.setOrientation(LinearLayout.HORIZONTAL);
        Button importButton = addButton(transferRow, "导入 TXT / TSV", v -> pickUserDictionaryFile());
        Button exportButton = addButton(transferRow, "导出 TSV", v -> createUserDictionaryExport());
        LinearLayout.LayoutParams transferLp = (LinearLayout.LayoutParams) importButton.getLayoutParams();
        transferLp.width = 0;
        transferLp.weight = 1;
        transferLp.rightMargin = dp(6);
        importButton.setLayoutParams(transferLp);
        LinearLayout.LayoutParams exportLp = (LinearLayout.LayoutParams) exportButton.getLayoutParams();
        exportLp.width = 0;
        exportLp.weight = 1;
        exportLp.leftMargin = dp(6);
        exportButton.setLayoutParams(exportLp);
        dataCard.addView(transferRow);
        addButton(dataCard, "手动添加单字 / 词（拼音）", v -> showManualUserWordDialog());
        addButton(dataCard, "查看 / 删除自造词", v -> showUserWordManager());
        addButton(dataCard, "反馈打不出的字（仅本机收集）", v -> showMissingCharacterDialog());
        addButton(dataCard, "导出缺失字列表（TXT）", v -> createMissingCharactersExport());

        LinearLayout dangerCard = card(dataPage, "危险操作");
        dangerCard.addView(text("清空操作仅影响本机数据，且不能自动撤销云端内容。", 12, MUTED, false));
        clearUserWordsButton = addButton(dangerCard, "清空自造词", v ->
                new AlertDialog.Builder(this)
                        .setTitle("清空本机自造词？")
                        .setMessage("仅清除这台设备上的自造词，不会同步撤销云端或其他设备已有内容。此操作无法恢复，请先导出备份。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("清空", (dialog, which) -> {
                            prefs.edit().putString("user_words", "").apply();
                            SyncClient.reloadNeeded = true;
                            userWordStatus.setText("自造词  0 条");
                            v.setEnabled(false);
                            Toast.makeText(this, "本机自造词已清空", Toast.LENGTH_SHORT).show();
                        }).show());
        clearUserWordsButton.setEnabled(wordCount > 0);

        // 外观
        LinearLayout appearanceCard = card(appearancePage, "外观");
        skinStatus = text("", 14, MUTED, false);
        appearanceCard.addView(skinStatus);
        CheckBox followDark = new CheckBox(this);
        followDark.setText("皮肤跟随系统深色模式");
        followDark.setTextColor(TEXT);
        followDark.setChecked(prefs.getBoolean("follow_system_dark", true));
        followDark.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean("follow_system_dark", checked).apply();
            recreate();
        });
        appearanceCard.addView(followDark);
        appearanceCard.addView(text("开启后，系统进入深色模式时自动使用护眼深色键盘配色；关闭则始终使用皮肤原色。",
                12, MUTED, false));
        addButton(appearanceCard, "恢复默认皮肤", v -> new AlertDialog.Builder(this)
                .setMessage("将当前皮肤恢复为「极简白」？")
                .setNegativeButton("取消", null)
                .setPositiveButton("恢复默认", (dialog, which) -> {
                    prefs.edit().remove("skin_id").apply();
                    refreshSkinStatus();
                    Toast.makeText(this, "已恢复默认皮肤", Toast.LENGTH_SHORT).show();
                }).show());
        addButton(appearanceCard, "导入皮肤包（.ssf / .zip）", v -> pickSkinFile());

        // Cloudflare
        LinearLayout cloudCard = card(syncPage, "Cloudflare 同步");
        TextView cloudHint = text("将个人词频、常用语和自造词同步到自己的 Cloudflare。", 13, MUTED, false);
        cloudHint.setPadding(0, 0, 0, dp(10));
        cloudCard.addView(cloudHint);

        EditText url = edit(cloudCard, prefs.getString("cf_url", ""), "Worker 地址（https://…）", false);
        EditText token = edit(cloudCard, prefs.getString("cf_token", ""), "SYNC_TOKEN（至少 32 个字符）", true);
        TextView tokenWarning = text("", 12, Color.rgb(190, 55, 55), false);
        tokenWarning.setPadding(0, 0, 0, dp(10));
        cloudCard.addView(tokenWarning);
        Runnable refreshTokenWarning = () -> {
            String value = token.getText().toString().trim();
            if (value.length() < 32) {
                tokenWarning.setText("安全警告：未配置至少 32 个字符的 Token 时，云同步将不可用。请先在 Cloudflare Worker 设置 SYNC_TOKEN Secret。");
                tokenWarning.setTextColor(Color.rgb(190, 55, 55));
            } else {
                tokenWarning.setText("Token 长度符合要求。请确保它与 Cloudflare Worker 的 SYNC_TOKEN Secret 完全一致，并仅通过 HTTPS 同步。");
                tokenWarning.setTextColor(ACCENT);
            }
        };
        refreshTokenWarning.run();
        token.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                refreshTokenWarning.run();
            }
            @Override public void afterTextChanged(Editable s) { }
        });

        CheckBox autoSync = new CheckBox(this);
        autoSync.setText("后台自动同步");
        autoSync.setTextColor(TEXT);
        autoSync.setChecked(SyncScheduler.autoEnabled(prefs) && SyncClient.isConfigured(prefs));
        cloudCard.addView(autoSync);

        Spinner interval = new Spinner(this);
        String[] labels = {"每 1 小时", "每 6 小时", "每 12 小时", "每 24 小时"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        interval.setAdapter(adapter);
        int selected = 1;
        for (int i = 0; i < SyncScheduler.HOURS_CHOICES.length; i++) {
            if (SyncScheduler.HOURS_CHOICES[i] == SyncScheduler.hours(prefs)) selected = i;
        }
        interval.setSelection(selected);
        interval.setEnabled(autoSync.isChecked());
        interval.setVisibility(autoSync.isChecked() ? View.VISIBLE : View.GONE);
        cloudCard.addView(interval);

        autoSync.setOnCheckedChangeListener((button, checked) -> {
            if (checked && !validSyncConfig(url.getText().toString(), token.getText().toString())) {
                autoSync.setChecked(false);
                Toast.makeText(this, "请先填写 HTTPS Worker 地址和至少 32 个字符的 Token", Toast.LENGTH_LONG).show();
                return;
            }
            prefs.edit().putBoolean(SyncScheduler.PREF_AUTO, checked).apply();
            interval.setEnabled(checked);
            interval.setVisibility(checked ? View.VISIBLE : View.GONE);
            SyncScheduler.apply(this);
        });
        interval.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                int h = SyncScheduler.HOURS_CHOICES[Math.max(0,
                        Math.min(position, SyncScheduler.HOURS_CHOICES.length - 1))];
                if (h != SyncScheduler.hours(prefs)) {
                    prefs.edit().putInt(SyncScheduler.PREF_HOURS, h).apply();
                    SyncScheduler.apply(SettingsActivity.this);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        syncStatus = text(SyncClient.lastSyncText(prefs), 12, MUTED, false);
        syncStatus.setPadding(0, dp(8), 0, dp(8));
        cloudCard.addView(syncStatus);

        addButton(cloudCard, "保存同步设置", v -> saveSync(url, token));
        syncButton = addButton(cloudCard, "立即同步", v -> {
            if (!saveSync(url, token)) return;
            syncButton.setEnabled(false);
            syncButton.setText("同步中…");
            syncStatus.setText("正在连接 Cloudflare…");
            SyncClient.syncAsync(this, (ok, message) -> {
                syncButton.setEnabled(true);
                syncButton.setText("立即同步");
                syncStatus.setText((ok ? "✓ " : "失败：") + message);
                syncStatus.setTextColor(ok ? ACCENT : Color.rgb(190, 55, 55));
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            });
        });
        syncButton.setEnabled(SyncClient.isConfigured(prefs));

        LinearLayout toolbarCard = card(inputPage, "键盘工具栏");
        toolbarCard.addView(text("可调整图标顺序并隐藏不常用入口；「收起」始终保留。", 13, MUTED, false));
        addButton(toolbarCard, "自定义工具栏", v -> showToolbarCustomization());

        TextView footer = text("MyIME  ·  无广告 · 个人数据由你管理", 12, MUTED, false);
        footer.setGravity(android.view.Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        page.addView(footer);

        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        int initialSection = getIntent() == null ? 0
                : Math.max(0, Math.min(3, getIntent().getIntExtra("settings_section",
                        getIntent().getBooleanExtra("import_skin", false) ? 2 : 0)));
        if (state != null) {
            initialSection = Math.max(0, Math.min(3, state.getInt("settings_active_page", initialSection)));
            int[] savedPositions = state.getIntArray("settings_page_scroll_positions");
            if (savedPositions != null && savedPositions.length == pageScrollPositions.length) {
                System.arraycopy(savedPositions, 0, pageScrollPositions, 0, pageScrollPositions.length);
            }
        }
        selectSettingsPage(initialSection);
        SyncScheduler.apply(this);
        refreshImeStatus();
        refreshSkinStatus();

        if (getIntent() != null && getIntent().getBooleanExtra("import_skin", false)
                && state == null) {
            selectSettingsPage(2);
            scroll.postDelayed(this::pickSkinFile, 250);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (activePage >= 0 && settingsScroll != null) {
            pageScrollPositions[activePage] = settingsScroll.getScrollY();
        }
        outState.putInt("settings_active_page", Math.max(0, activePage));
        outState.putIntArray("settings_page_scroll_positions", pageScrollPositions.clone());
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isDarkModeEnabled() != appliedDarkMode) {
            recreate();
            return;
        }
        refreshImeStatus();
        refreshSkinStatus();
        if (syncStatus != null) syncStatus.setText(SyncClient.lastSyncText(prefs));
        if (syncButton != null) syncButton.setEnabled(SyncClient.isConfigured(prefs));
    }

    private void copyDiagnosticsLog() {
        String log = CrashDiagnostics.readLog(this);
        android.content.ClipboardManager clipboard =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "无法访问系统剪贴板", Toast.LENGTH_LONG).show();
            return;
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                "MyIME 诊断日志", log));
        Toast.makeText(this, "诊断日志已复制（" + log.length() + " 字符）",
                Toast.LENGTH_LONG).show();
    }

    private void selectSettingsPage(int selected) {
        selected = Math.max(0, Math.min(settingsPageViews.size() - 1, selected));
        if (activePage >= 0 && settingsScroll != null) {
            pageScrollPositions[activePage] = settingsScroll.getScrollY();
        }
        activePage = selected;
        for (int i = 0; i < settingsPageViews.size(); i++) {
            boolean active = i == selected;
            settingsPageViews.get(i).setVisibility(active ? View.VISIBLE : View.GONE);
            TextView tab = settingsTabViews.get(i);
            tab.setTextColor(active ? (appliedDarkMode ? Color.rgb(133, 177, 255) : ACCENT) : MUTED);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(active ? (appliedDarkMode ? Color.rgb(42, 59, 83)
                    : Color.rgb(235, 242, 255)) : Color.TRANSPARENT);
            bg.setCornerRadius(dp(12));
            tab.setBackground(bg);
        }
        if (settingsScroll != null) {
            final int target = pageScrollPositions[selected];
            settingsScroll.post(() -> settingsScroll.scrollTo(0, target));
        }
    }

    private LinearLayout card(LinearLayout page, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD_BG);
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        if (BuildVersion.sdk() >= 21) card.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        page.addView(card, lp);
        TextView h = text(heading, 16, TEXT, true);
        h.setPadding(0, 0, 0, dp(12));
        card.addView(h);
        return card;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private Button addButton(LinearLayout parent, String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        b.setStateListAnimator(null); // 去掉原生按钮的投影，扁平更干净
        // 文字：可用时白色，禁用时灰
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_enabled}},
                new int[]{MUTED, Color.WHITE}));
        // 主按钮：主色纵向微渐变 + 12dp 圆角；禁用时退回中性灰底
        GradientDrawable enabledBg = new GradientDrawable();
        enabledBg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        enabledBg.setColors(new int[]{blend(ACCENT, Color.WHITE, 0.14f),
                ACCENT, blend(ACCENT, Color.BLACK, 0.08f)});
        enabledBg.setCornerRadius(dp(12));
        GradientDrawable disabledBg = new GradientDrawable();
        disabledBg.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        disabledBg.setColors(new int[]{blend(BORDER, CARD_BG, 0.35f), BORDER});
        disabledBg.setCornerRadius(dp(12));
        android.graphics.drawable.RippleDrawable enabledRipple =
                new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(Color.argb(42, 255, 255, 255)),
                        enabledBg, null);
        android.graphics.drawable.StateListDrawable bg = new android.graphics.drawable.StateListDrawable();
        bg.addState(new int[]{-android.R.attr.state_enabled}, disabledBg);
        bg.addState(new int[]{}, enabledRipple);
        b.setBackground(bg);
        b.setOnClickListener(listener);
        parent.addView(b, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private EditText edit(LinearLayout parent, String value, String hint, boolean password) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setText(value);
        e.setHint(hint);
        e.setTextSize(14);
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        e.setInputType(password
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(FIELD_BG);
        bg.setCornerRadius(dp(12));
        bg.setStroke(dp(1), BORDER);
        e.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        parent.addView(e, lp);
        return e;
    }

    private boolean validSyncConfig(String rawUrl, String rawToken) {
        String address = rawUrl == null ? "" : rawUrl.trim();
        String secret = rawToken == null ? "" : rawToken.trim();
        if (address.isEmpty() && secret.isEmpty()) return true; // 允许清空并停用同步
        return address.startsWith("https://") && secret.length() >= 32;
    }

    private boolean saveSync(EditText url, EditText token) {
        String address = url.getText().toString().trim();
        String secret = token.getText().toString().trim();
        if (!validSyncConfig(address, secret)) {
            Toast.makeText(this, "保存失败：必须填写 HTTPS Worker 地址和至少 32 个字符的 SYNC_TOKEN", Toast.LENGTH_LONG).show();
            return false;
        }
        prefs.edit().putString("cf_url", address)
                .putString("cf_token", secret).apply();
        SyncScheduler.apply(this);
        if (syncButton != null) syncButton.setEnabled(SyncClient.isConfigured(prefs));
        Toast.makeText(this, "同步设置已保存", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void showToolbarCustomization() {
        final String[] ids = {"more", "clip", "emoji", "symbols", "mode", "collapse"};
        final String[] labels = {"更多", "剪贴板", "表情", "符号", "输入方式", "收起"};
        final java.util.ArrayList<String> order = new java.util.ArrayList<>();
        String saved = prefs.getString("toolbar_order", "more,clip,emoji,symbols,mode,collapse");
        for (String id : saved.split(",")) if (java.util.Arrays.asList(ids).contains(id) && !order.contains(id)) order.add(id);
        for (String id : ids) if (!order.contains(id)) order.add(id);
        final java.util.HashSet<String> hidden = new java.util.HashSet<>();
        for (String id : prefs.getString("toolbar_hidden", "").split(",")) if (!id.isEmpty()) hidden.add(id);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(18), dp(8), dp(18), dp(4));
        final java.util.HashMap<String, CheckBox> checks = new java.util.HashMap<>();
        final Runnable[] render = new Runnable[1];
        render[0] = () -> {
            list.removeAllViews();
            for (int i = 0; i < order.size(); i++) {
                final String id = order.get(i);
                final int index = i;
                LinearLayout row = new LinearLayout(this);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                CheckBox check = new CheckBox(this);
                check.setText(labels[java.util.Arrays.asList(ids).indexOf(id)]);
                check.setTextColor(TEXT);
                check.setChecked(!hidden.contains(id));
                check.setEnabled(!"collapse".equals(id));
                check.setOnCheckedChangeListener((button, checked) -> {
                    if (checked) hidden.remove(id);
                    else if (!"collapse".equals(id)) hidden.add(id);
                });
                checks.put(id, check);
                row.addView(check, new LinearLayout.LayoutParams(0, dp(48), 1));
                TextView up = text("↑", 18, TEXT, true);
                up.setGravity(android.view.Gravity.CENTER);
                up.setPadding(dp(12), dp(8), dp(12), dp(8));
                up.setOnClickListener(v -> {
                    if (index > 0) { java.util.Collections.swap(order, index, index - 1); render[0].run(); }
                });
                TextView down = text("↓", 18, TEXT, true);
                down.setGravity(android.view.Gravity.CENTER);
                down.setPadding(dp(12), dp(8), dp(12), dp(8));
                down.setOnClickListener(v -> {
                    if (index + 1 < order.size()) { java.util.Collections.swap(order, index, index + 1); render[0].run(); }
                });
                row.addView(up);
                row.addView(down);
                list.addView(row);
            }
        };
        render[0].run();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("自定义工具栏")
                .setMessage("勾选显示，使用上下箭头调整顺序。")
                .setView(list)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            java.util.ArrayList<String> hiddenIds = new java.util.ArrayList<>();
            for (String id : ids) {
                CheckBox check = checks.get(id);
                if (check != null && !check.isChecked() && !"collapse".equals(id)) hiddenIds.add(id);
            }
            prefs.edit().putString("toolbar_order", android.text.TextUtils.join(",", order))
                    .putString("toolbar_hidden", android.text.TextUtils.join(",", hiddenIds)).apply();
            Toast.makeText(this, "工具栏已更新，下次弹出键盘生效", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void refreshImeStatus() {
        if (imeStatus == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        boolean enabled = false;
        boolean current = false;
        if (imm != null) {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) enabled = true;
            }
        }
        String id = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD);
        current = id != null && id.contains(getPackageName());
        imeStatus.setText((enabled ? "已启用" : "尚未启用")
                + "  ·  " + (current ? "当前正在使用" : "尚未设为当前输入法"));
        imeStatus.setTextColor(enabled && current ? ACCENT : MUTED);
        if (imeSummary != null) {
            imeSummary.setText((enabled ? "● 已启用" : "● 未启用")
                    + "    " + (current ? "● 当前使用" : "● 未设为当前"));
            imeSummary.setTextColor(enabled && current ? Color.rgb(35, 145, 85) : MUTED);
        }
    }

    private void refreshSkinStatus() {
        if (skinStatus == null) return;
        List<Skin> skins = SkinStore.load(this);
        String currentId = prefs.getString("skin_id", "");
        String name = "极简白";
        for (Skin skin : skins) if (skin.id.equals(currentId)) { name = skin.name; break; }
        skinStatus.setText("当前皮肤： " + name + "  ·  共 " + skins.size() + " 套");
        skinStatus.setPadding(0, 0, 0, dp(8));
    }

    private void pickSkinFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, REQ_SKIN);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开文件选择器：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_IMPORT_WORDS) {
            importUserDictionary(data.getData());
            return;
        }
        if (requestCode == REQ_EXPORT_WORDS) {
            exportUserDictionary(data.getData());
            return;
        }
        if (requestCode == REQ_EXPORT_MISSING) {
            exportMissingCharacters(data.getData());
            return;
        }
        if (requestCode != REQ_SKIN) return;
        try {
            Skin skin = SogouSkin.importFrom(this, data.getData());
            SkinStore.saveCustom(this, skin);
            refreshSkinStatus();
            showImportedSkinPreview(skin);
        } catch (Throwable e) {
            String reason = e.getMessage();
            if (reason == null || reason.trim().isEmpty()) {
                reason = "文件格式不受支持、内容损坏或缺少必要的皮肤配置。";
            }
            new AlertDialog.Builder(this)
                    .setTitle("皮肤导入失败")
                    .setMessage(reason)
                    .setPositiveButton("知道了", null)
                    .show();
        }
    }

    private void showImportedSkinPreview(Skin skin) {
        String[] colors = skin.colors();
        LinearLayout preview = new LinearLayout(this);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setPadding(dp(18), dp(12), dp(18), dp(8));

        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < Math.min(5, colors.length); i++) {
            View swatch = new View(this);
            GradientDrawable color = new GradientDrawable();
            try {
                color.setColor(Color.parseColor(colors[i]));
            } catch (IllegalArgumentException ignored) {
                color.setColor(Color.LTGRAY);
            }
            color.setCornerRadius(dp(8));
            swatch.setBackground(color);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1);
            lp.setMargins(dp(3), 0, dp(3), 0);
            swatches.addView(swatch, lp);
        }
        preview.addView(swatches);

        TextView sample = text("中文输入  abc  123", 18, TEXT, true);
        sample.setGravity(android.view.Gravity.CENTER);
        sample.setPadding(dp(10), dp(14), dp(10), dp(14));
        GradientDrawable sampleBg = new GradientDrawable();
        try {
            sampleBg.setColor(Color.parseColor(colors[1]));
            sample.setTextColor(Color.parseColor(colors[4]));
            sampleBg.setStroke(dp(1), Color.parseColor(colors[3]));
        } catch (RuntimeException ignored) {
            sampleBg.setColor(CARD_BG);
            sample.setTextColor(TEXT);
        }
        sampleBg.setCornerRadius(dp(10));
        sample.setBackground(sampleBg);
        LinearLayout.LayoutParams sampleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sampleLp.topMargin = dp(12);
        preview.addView(sample, sampleLp);

        TextView hint = text("皮肤已保存到本机。确认后立即设为当前皮肤；取消则保留在皮肤列表中。",
                13, MUTED, false);
        hint.setPadding(0, dp(10), 0, 0);
        preview.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("皮肤预览 · " + skin.name)
                .setView(preview)
                .setNegativeButton("稍后应用", null)
                .setPositiveButton("立即应用", (dialog, which) -> {
                    prefs.edit().putString("skin_id", skin.id).apply();
                    refreshSkinStatus();
                    Toast.makeText(this, "已应用皮肤：" + skin.name, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showManualUserWordDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(8), dp(20), 0);
        EditText pinyin = new EditText(this);
        pinyin.setSingleLine(true);
        pinyin.setHint("拼音，例如：zhong qing");
        form.addView(pinyin);
        EditText word = new EditText(this);
        word.setSingleLine(true);
        word.setHint("汉字或词，例如：重庆");
        form.addView(word);
        new AlertDialog.Builder(this)
                .setTitle("手动添加词条")
                .setMessage("为多音字明确指定读音，保存后可立即用于拼音输入。")
                .setView(form)
                .setNegativeButton("取消", null)
                .setPositiveButton("添加", (dialog, which) -> {
                    String code = UserDictionary.normalizePinyin(pinyin.getText().toString());
                    String value = word.getText().toString().trim();
                    if (code.isEmpty() || value.isEmpty()) {
                        Toast.makeText(this, "请填写有效拼音和汉字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    LinkedHashMap<String, UserDictionary.Entry> merged =
                            UserDictionary.parse(prefs.getString("user_words", ""), null);
                    if (!merged.containsKey(value) && merged.size() >= UserDictionary.MAX_ENTRIES) {
                        Toast.makeText(this, "个人词库已满，请先导出或清理旧词", Toast.LENGTH_LONG).show();
                        return;
                    }
                    merged.put(value, new UserDictionary.Entry(code, value, UserDictionary.DEFAULT_WEIGHT));
                    prefs.edit().putString("user_words", UserDictionary.serialize(merged.values())).apply();
                    SyncClient.reloadNeeded = true;
                    userWordStatus.setText("自造词  " + merged.size() + " 条");
                    clearUserWordsButton.setEnabled(true);
                    Toast.makeText(this, "已添加：" + value, Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void showUserWordManager() {
        LinkedHashMap<String, UserDictionary.Entry> entries =
                UserDictionary.parse(prefs.getString("user_words", ""), null);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), 0);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索自造词或拼音");
        content.addView(search);
        ListView list = new ListView(this);
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        for (UserDictionary.Entry entry : entries.values()) {
            labels.add(entry.word + "   ·   " + entry.pinyin);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, labels);
        list.setAdapter(adapter);
        content.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(340)));
        TextView empty = text(entries.isEmpty()
                ? "目前没有自造词，可通过逐字输入自动学习或手动添加词条。"
                : "点选词条可单独删除。", 12, MUTED, false);
        empty.setPadding(dp(4), dp(6), dp(4), dp(6));
        content.addView(empty);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.getFilter().filter(s);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("自造词（" + entries.size() + "）")
                .setView(content)
                .setNegativeButton("关闭", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String label = adapter.getItem(position);
            if (label == null) return;
            int separator = label.indexOf("   ·   ");
            String selected = separator < 0 ? label : label.substring(0, separator);
            new AlertDialog.Builder(this).setTitle("删除自造词")
                    .setMessage("确定删除「" + selected + "」？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (confirm, choice) -> {
                        LinkedHashMap<String, UserDictionary.Entry> latest =
                                UserDictionary.parse(prefs.getString("user_words", ""), null);
                        latest.remove(selected);
                        prefs.edit().putString("user_words",
                                UserDictionary.serialize(latest.values())).apply();
                        SyncClient.reloadNeeded = true;
                        userWordStatus.setText("自造词  " + latest.size() + " 条");
                        clearUserWordsButton.setEnabled(!latest.isEmpty());
                        Toast.makeText(this, "已删除：" + selected, Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        showUserWordManager();
                    }).show();
        });
        dialog.show();
    }

    private void showPhraseManager() {
        final java.util.ArrayList<String> phrases = new java.util.ArrayList<>();
        for (String line : prefs.getString("phrases", "").split("\\r?\\n")) {
            String value = line.trim();
            if (!value.isEmpty()) phrases.add(value);
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), 0);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索常用语");
        content.addView(search);
        ListView list = new ListView(this);
        java.util.ArrayList<String> filtered = new java.util.ArrayList<>(phrases);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, filtered);
        list.setAdapter(adapter);
        content.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(320)));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                adapter.getFilter().filter(s);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("常用语（" + phrases.size() + "）")
                .setView(content)
                .setNegativeButton("关闭", null)
                .create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            String selected = adapter.getItem(position);
            if (selected == null) return;
            new AlertDialog.Builder(this).setTitle("删除常用语")
                    .setMessage("确定从本机删除「" + selected + "」？")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除", (confirm, which) -> {
                        java.util.ArrayList<String> latest = new java.util.ArrayList<>();
                        for (String line : prefs.getString("phrases", "").split("\\r?\\n")) {
                            String value = line.trim();
                            if (!value.isEmpty() && !value.equals(selected)) latest.add(value);
                        }
                        prefs.edit().putString("phrases",
                                android.text.TextUtils.join("\n", latest)).apply();
                        SyncClient.reloadNeeded = true;
                        phraseStatus.setText("常用语  " + latest.size() + " 条  ›");
                        Toast.makeText(this, "已删除常用语", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        showPhraseManager();
                    }).show();
        });
        dialog.show();
    }

    private void showMissingCharacterDialog() {
        EditText input = new EditText(this);
        input.setMinLines(3);
        input.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        input.setHint("把打不出的汉字粘贴到这里，可一次输入多个");
        new AlertDialog.Builder(this)
                .setTitle("反馈打不出的字")
                .setMessage("内容只保存在本机，不会自动上传。可稍后导出 TXT 发给开发者。")
                .setView(input)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    java.util.LinkedHashSet<String> chars = new java.util.LinkedHashSet<>();
                    String old = prefs.getString(MISSING_CHARS_KEY, "");
                    for (String line : old.split("\\r?\\n")) {
                        if (!line.trim().isEmpty()) chars.add(line.trim());
                    }
                    String value = input.getText().toString();
                    for (int i = 0; i < value.length();) {
                        int cp = value.codePointAt(i);
                        if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
                            chars.add(new String(Character.toChars(cp)));
                        }
                        i += Character.charCount(cp);
                    }
                    StringBuilder saved = new StringBuilder();
                    for (String ch : chars) saved.append(ch).append('\n');
                    prefs.edit().putString(MISSING_CHARS_KEY, saved.toString()).apply();
                    Toast.makeText(this, "已在本机收集 " + chars.size() + " 个字", Toast.LENGTH_SHORT).show();
                }).show();
    }

    private void createMissingCharactersExport() {
        String content = prefs.getString(MISSING_CHARS_KEY, "");
        if (content.trim().isEmpty()) {
            Toast.makeText(this, "还没有收集缺失字", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "MyIME-missing-characters.txt");
        try {
            startActivityForResult(intent, REQ_EXPORT_MISSING);
        } catch (Exception e) {
            Toast.makeText(this, "无法创建导出文件：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void exportMissingCharacters(Uri uri) {
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IllegalStateException("无法写入目标文件");
            out.write(prefs.getString(MISSING_CHARS_KEY, "").getBytes(StandardCharsets.UTF_8));
            Toast.makeText(this, "缺失字列表已导出", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void pickUserDictionaryFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"text/plain", "text/tab-separated-values", "text/yaml", "application/yaml", "application/x-yaml", "text/*", "application/octet-stream"});
        try {
            startActivityForResult(intent, REQ_IMPORT_WORDS);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开文件选择器：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void createUserDictionaryExport() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/tab-separated-values");
        intent.putExtra(Intent.EXTRA_TITLE, "MyIME-user-dictionary.tsv");
        try {
            startActivityForResult(intent, REQ_EXPORT_WORDS);
        } catch (Exception e) {
            Toast.makeText(this, "无法创建导出文件：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void importUserDictionary(Uri uri) {
        Toast.makeText(this, "正在读取并合并词库…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String incoming = readText(uri);
                // Build a lightweight single-character reverse index instead of loading
                // the entire 230k-entry Dictionary a second time from Settings.
                UserDictionary.PinyinResolver resolver = loadUserWordPinyinResolver();
                LinkedHashMap<String, UserDictionary.Entry> merged =
                        UserDictionary.parse(prefs.getString("user_words", ""), resolver);
                LinkedHashMap<String, UserDictionary.Entry> imported =
                        UserDictionary.parse(incoming, resolver);
                int processed = 0;
                for (UserDictionary.Entry entry : imported.values()) {
                    if (merged.containsKey(entry.word)
                            || merged.size() < UserDictionary.MAX_ENTRIES) {
                        merged.put(entry.word, entry);
                        processed++;
                    }
                }
                int processedCount = processed;
                String saved = UserDictionary.serialize(merged.values());
                prefs.edit().putString("user_words", saved).apply();
                new Handler(Looper.getMainLooper()).post(() -> {
                    SyncClient.reloadNeeded = true;
                    userWordStatus.setText("自造词  " + merged.size() + " 条");
                    clearUserWordsButton.setEnabled(!merged.isEmpty());
                    Toast.makeText(this, "导入完成：处理 " + processedCount
                            + " 条（含更新），当前共 " + merged.size()
                            + " 条；超出上限或无法补音的条目未导入", Toast.LENGTH_LONG).show();
                });
            } catch (Throwable e) {
                new Handler(Looper.getMainLooper()).post(() ->
                        Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }, "myime-user-dict-import").start();
    }

    private UserDictionary.PinyinResolver loadUserWordPinyinResolver() throws Exception {
        Map<Integer, String> codes = new HashMap<>();
        Map<Integer, Integer> weights = new HashMap<>();
        try (InputStream in = getAssets().open("pinyin_words.tsv");
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 32768)) {
            String line;
            while ((line = reader.readLine()) != null) {
                int first = line.indexOf('\t');
                if (first <= 0) continue;
                int second = line.indexOf('\t', first + 1);
                if (second <= first + 1) continue;
                String word = line.substring(first + 1, second);
                if (word.codePointCount(0, word.length()) != 1) continue;
                int cp = word.codePointAt(0);
                String code = UserDictionary.normalizePinyin(line.substring(0, first));
                if (code.isEmpty()) continue;
                int weight = 1;
                try {
                    weight = Integer.parseInt(line.substring(second + 1).trim());
                } catch (NumberFormatException ignored) { }
                Integer old = weights.get(cp);
                if (old == null || weight > old) {
                    weights.put(cp, weight);
                    codes.put(cp, code);
                }
            }
        }
        return codes::get;
    }

    private void exportUserDictionary(Uri uri) {
        try {
            LinkedHashMap<String, UserDictionary.Entry> entries =
                    UserDictionary.parse(prefs.getString("user_words", ""), null);
            byte[] bytes = UserDictionary.serialize(entries.values()).getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new IllegalStateException("无法写入所选文件");
                out.write(bytes);
                out.flush();
            }
            Toast.makeText(this, "已导出 " + entries.size() + " 条用户词库（含拼音和权重）",
                    Toast.LENGTH_LONG).show();
        } catch (Throwable e) {
            Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String readText(Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IllegalStateException("无法读取所选文件");
            byte[] buffer = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buffer)) != -1) {
                total += n;
                if (total > MAX_IMPORT_BYTES) {
                    throw new IllegalArgumentException("词库文件超过 8 MB，请拆分后再导入");
                }
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private String modeDescription(String mode) {
        if ("pinyin".equals(mode)) return "全拼 / 简拼 / 智能拼音 · 适合大多数用户";
        if ("pinyin9".equals(mode)) return "九宫格拼音 · 数字键输入";
        if ("shuangpin".equals(mode)) return "双拼 · 需选择对应双拼方案";
        if ("u".equals(mode)) return "U 拆字 · 按部件拆分输入生僻字";
        if ("wubi".equals(mode)) return "86 五笔 · 字根编码输入";
        if ("stroke".equals(mode)) return "笔画 · 按横竖撇捺折输入";
        if ("english".equals(mode)) return "英文 26 键 · 字母键盘";
        if ("english9".equals(mode)) return "英文九宫格 · 数字键输入";
        if ("jyutping".equals(mode)) return "粤拼 · 粤语拼音输入";
        return "选择默认输入方式";
    }

    private String versionText() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName + " (" + info.versionCode + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "未知版本";
        }
    }

    private static int countLines(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        int count = 0;
        for (String line : raw.split("\\n")) if (!line.trim().isEmpty()) count++;
        return count;
    }

    /** Small API helper avoids branching throughout the layout code. */
    private static final class BuildVersion {
        static int sdk() { return android.os.Build.VERSION.SDK_INT; }
    }
}
