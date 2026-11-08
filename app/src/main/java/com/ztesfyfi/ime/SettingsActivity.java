package com.ztesfyfi.ime;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

/** 设置页：启用自检、默认方案、常用语、麦克风权限、皮肤/高度、同步参数、版本。 */
public class SettingsActivity extends Activity {

    private static final int REQ_SKIN = 1001;
    private static final int ACCENT = 0xFF1A7FF3;

    private TextView statusView;
    private TextView micView;
    private SharedPreferences prefs;
    /** 电视包（或检测到电视）：字号整体放大、控件要能在触摸模式下聚焦。 */
    private boolean tv;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static boolean detectTv(Context c) {
        try {
            Configuration cfg = c.getResources().getConfiguration();
            if ((cfg.uiMode & Configuration.UI_MODE_TYPE_MASK)
                    == Configuration.UI_MODE_TYPE_TELEVISION) {
                return true;
            }
            PackageManager pm = c.getPackageManager();
            return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                    && !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void attachBaseContext(Context base) {
        tv = detectTv(base);
        if (!tv) {
            super.attachBaseContext(base);
            return;
        }
        // 电视离得远，整页字号统一放大，不用一个控件一个控件改
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.fontScale = Math.max(cfg.fontScale, 1.3f);
        super.attachBaseContext(base.createConfigurationContext(cfg));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("myime", MODE_PRIVATE);
        // 从键盘皮肤页点「导入皮肤」直接过来时，自动弹文件选择器
        if (getIntent() != null && getIntent().getBooleanExtra("import_skin", false)
                && savedInstanceState == null) {
            findViewById(android.R.id.content).postDelayed(this::pickSkinFile, 400);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(tv ? 56 : 20), dp(tv ? 28 : 24), dp(tv ? 56 : 20), dp(24));
        scroll.addView(box);

        TextView title = new TextView(this);
        title.setText("我的输入法 · 设置");
        title.setTextSize(22);
        title.setTextColor(ACCENT);
        box.addView(title);

        TextView versionTop = new TextView(this);
        versionTop.setText("版本 " + versionText());
        versionTop.setTextColor(Color.parseColor("#9AA0A8"));
        versionTop.setTextSize(13);
        versionTop.setPadding(0, dp(4), 0, 0);
        box.addView(versionTop);

        // ---- 启用状态自检 + 一键入口 ----
        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setTextColor(ACCENT);
        statusView.setPadding(0, dp(12), 0, dp(12));
        box.addView(statusView);

        Button enable = new Button(this);
        enable.setText("① 去系统启用输入法");
        enable.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        box.addView(touchable(enable));

        Button pick = new Button(this);
        pick.setText("② 弹出输入法切换框");
        pick.setOnClickListener(v -> {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        box.addView(touchable(pick));
        box.addView(info("顺序：先点 ① 打开「我的输入法」开关 → 返回 → 点 ② 选「我的输入法」→ 再点任意输入框。"));

        // ---- 试打区：电视上没地方点输入框，这里留一个专门试键盘的格子 ----
        section(box, "试打区（下面这个框点一下就会弹键盘）");
        final EditText testBox = new EditText(this);
        testBox.setHint(tv ? "遥控器按 OK 在这里试打几个字" : "在这里试打几个字");
        testBox.setTextSize(tv ? 20 : 16);
        testBox.setSingleLine(false);
        testBox.setMinLines(2);
        testBox.setInputType(InputType.TYPE_CLASS_TEXT);
        testBox.setBackground(editBoxBg());
        testBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(testBox);
        // 电视上没有「点一下就弹输入法」的默认行为，点一次框就主动弹一次
        testBox.setOnClickListener(v -> {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(testBox, InputMethodManager.SHOW_IMPLICIT);
        });
        Button showIme = new Button(this);
        showIme.setText("弹出键盘");
        showIme.setOnClickListener(v -> {
            testBox.requestFocus();
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(testBox, InputMethodManager.SHOW_IMPLICIT);
        });
        box.addView(touchable(showIme));
        // 遥控器把焦点移到框上时也直接弹键盘，不用再按一次 OK
        testBox.setOnFocusChangeListener((v, has) -> {
            if (!has) return;
            v.postDelayed(() -> {
                InputMethodManager imm =
                        (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT);
            }, 120);
        });

        section(box, "默认输入方案");
        RadioGroup group = new RadioGroup(this);
        RadioButton stroke = new RadioButton(this);
        stroke.setId(1);
        stroke.setText("笔画输入（一 丨 丿 丶 乙）");
        RadioButton pinyin = new RadioButton(this);
        pinyin.setId(2);
        pinyin.setText("拼音输入");
        group.addView(touchable(stroke));
        group.addView(touchable(pinyin));
        group.check("pinyin".equals(prefs.getString("default_mode", "stroke")) ? 2 : 1);
        group.setOnCheckedChangeListener((g, id) ->
                prefs.edit().putString("default_mode", id == 2 ? "pinyin" : "stroke").apply());
        box.addView(group);
        box.addView(info("默认是笔画输入。改完后重新弹出键盘即生效；键盘首行「⌨️ 输入方式」可临时切换。"));

        section(box, "常用语（键盘里管理和自动学习）");
        box.addView(info("键盘首行「设置(APP图标)」→「常用语」，点一条直接上屏，长按删除。\n"
                + "同一句话连续打 3 次会自动收进去；也能点「＋存当前」把输入框里刚打的地址、邮箱存成常用语。"));
        TextView phraseNow = new TextView(this);
        phraseNow.setTextSize(13);
        phraseNow.setPadding(0, dp(4), 0, 0);
        String rawPhrases = prefs.getString("phrases", "");
        int phraseCount = 0;
        for (String line : rawPhrases.split("\n")) {
            if (!line.trim().isEmpty()) phraseCount++;
        }
        phraseNow.setText("已收录常用语：" + phraseCount + " 条");
        box.addView(phraseNow);

        section(box, "自造词（拼音逐字组词自动收录）");
        box.addView(info("拼音打一个词，候选里没有（比如「优化师」），先选「优」、再选「化」、再选「师」"
                + "——这一串会被自动收成词。下次打全拼 youhuashi 或简拼 yhs 就能整词出来。\n"
                + "选了整词、打了空格标点、回删，都算这一轮组词结束。最多记 1500 个。"));
        final TextView wordNow = new TextView(this);
        wordNow.setTextSize(13);
        wordNow.setPadding(0, dp(4), 0, dp(8));
        final int wcount = countLines(prefs.getString("user_words", ""));
        wordNow.setText("已收录自造词：" + wcount + " 个");
        box.addView(wordNow);
        Button clearWords = new Button(this);
        clearWords.setText("清空自造词（" + wcount + " 个）");
        clearWords.setEnabled(wcount > 0);
        clearWords.setOnClickListener(v -> {
            prefs.edit().putString("user_words", "").apply();
            wordNow.setText("已收录自造词：0 个");
            Toast.makeText(this, "已清空，重新弹出键盘后生效", Toast.LENGTH_SHORT).show();
            v.setEnabled(false);
        });
        box.addView(touchable(clearWords));

        section(box, "语音输入（需要麦克风权限）");
        micView = new TextView(this);
        micView.setTextSize(13);
        micView.setPadding(0, dp(4), 0, dp(8));
        box.addView(micView);
        Button mic = new Button(this);
        mic.setText("申请麦克风权限");
        mic.setOnClickListener(v -> requestMic());
        box.addView(touchable(mic));

        section(box, "皮肤 / 键盘高度");
        box.addView(info("键盘首行点「设置(APP图标)」→「皮肤」直接切换，立即生效。\n"
                + "内置 8 套简约皮肤（极简白/极简黑/雾灰/雾霾蓝/抹茶绿/樱花粉/奶油黄/青墨），"
                + "另外可以直接导入搜狗皮肤包（.ssf / .zip）：会读取包里的配色和背景图。"));
        TextView skinNow = new TextView(this);
        skinNow.setTextSize(13);
        skinNow.setPadding(0, dp(4), 0, 0);
        int kh = prefs.getInt("key_height", 56);
        String hName = kh >= 64 ? "宽大" : (kh <= 52 ? "紧凑" : "标准");
        java.util.List<Skin> skins = SkinStore.load(this);
        String cur = prefs.getString("skin_id", "");
        String curName = skins.isEmpty() ? "极简白" : skins.get(0).name;
        for (Skin sk : skins) {
            if (sk.id.equals(cur)) {
                curName = sk.name;
                break;
            }
        }
        skinNow.setText("当前皮肤：" + curName + "（共 " + skins.size() + " 套）"
                + "　键盘高度：" + hName);
        box.addView(skinNow);

        Button importSkin = new Button(this);
        importSkin.setText("导入搜狗皮肤（.ssf / .zip）");
        importSkin.setOnClickListener(v -> pickSkinFile());
        box.addView(touchable(importSkin));
        box.addView(info("导入后会自动切换到这套皮肤，并记住它；在皮肤页长按可删除。"));

        section(box, "Cloudflare 同步");
        box.addView(info("把「词频 / 常用语 / 自造词」同步到 Cloudflare，多台设备共用一套打字习惯。\n"
                + "先在 Cloudflare 部署本项目 cloudflare-sync/worker 里的 Worker（见那份 README），"
                + "把 Worker 网址和自己设置的同步密码（SYNC_TOKEN）填到这里；这不是 Cloudflare 账户 API Token。\n"
                + "同步是双向合并：词频取两边大的、常用语和自造词取并集，两台设备谁都不会覆盖谁。\n"
                + "自己用嫌麻烦可以完全不要密码：Cloudflare 里不要设 SYNC_TOKEN，Token 这里留空即可（走免密模式）。"));
        EditText url = new EditText(this);
        url.setHint("Worker 地址，例如 https://xxx.workers.dev");
        url.setText(prefs.getString("cf_url", ""));
        url.setBackground(editBoxBg());
        box.addView(url);
        EditText token = new EditText(this);
        token.setHint("Token（可留空：Worker 没设 SYNC_TOKEN 就免密）");
        token.setText(prefs.getString("cf_token", ""));
        token.setBackground(editBoxBg());
        box.addView(token);

        // 后台定时同步：WorkManager 周期任务，改完立刻重排
        final CheckBox autoSync = new CheckBox(this);
        autoSync.setText("后台定时自动同步");
        autoSync.setChecked(SyncScheduler.autoEnabled(prefs));
        box.addView(autoSync);

        final Spinner autoHours = new Spinner(this);
        final String[] hourLabels = {"每 1 小时", "每 6 小时", "每 12 小时", "每 24 小时"};
        ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, hourLabels);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        autoHours.setAdapter(ad);
        int curHours = SyncScheduler.hours(prefs);
        int sel = 1;
        for (int i = 0; i < SyncScheduler.HOURS_CHOICES.length; i++) {
            if (SyncScheduler.HOURS_CHOICES[i] == curHours) sel = i;
        }
        autoHours.setSelection(sel);
        autoSync.setEnabled(true);
        autoHours.setEnabled(autoSync.isChecked());
        box.addView(autoHours);

        autoSync.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(SyncScheduler.PREF_AUTO, checked).apply();
            autoHours.setEnabled(checked);
            SyncScheduler.apply(this);
            Toast.makeText(this, checked ? "已开启后台自动同步" : "已关闭后台自动同步",
                    Toast.LENGTH_SHORT).show();
        });
        autoHours.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                int h = SyncScheduler.HOURS_CHOICES[Math.max(0,
                        Math.min(pos, SyncScheduler.HOURS_CHOICES.length - 1))];
                if (h != SyncScheduler.hours(prefs)) {
                    prefs.edit().putInt(SyncScheduler.PREF_HOURS, h).apply();
                    SyncScheduler.apply(SettingsActivity.this);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        box.addView(info("后台同步由系统调度：加了「需要网络」约束，没网时不跑、有网再补；"
                + "深睡或省电模式下可能被顺延，实际间隔会比设定值长一些。\n"
                + "想立刻同步就在键盘面板点「同步数据」。后台跑完的结果同样记在下面「上次同步」里。"));

        final TextView cfStatus = new TextView(this);
        cfStatus.setTextSize(13);
        cfStatus.setPadding(0, dp(4), 0, dp(8));
        cfStatus.setText(SyncClient.lastSyncText(prefs));
        box.addView(cfStatus);

        Button save = new Button(this);
        save.setText("保存同步设置");
        save.setOnClickListener(v -> {
            prefs.edit()
                    .putString("cf_url", url.getText().toString().trim())
                    .putString("cf_token", token.getText().toString().trim())
                    .apply();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        });
        box.addView(touchable(save));

        Button syncNow = new Button(this);
        syncNow.setText("立即同步（双向合并）");
        syncNow.setOnClickListener(v -> {
            // 顺手把输入框里的值存下来，避免改了没点保存就同步
            prefs.edit()
                    .putString("cf_url", url.getText().toString().trim())
                    .putString("cf_token", token.getText().toString().trim())
                    .apply();
            syncNow.setEnabled(false);
            syncNow.setText("同步中…");
            cfStatus.setTextColor(ACCENT);
            cfStatus.setText("正在连接云端…");
            SyncClient.syncAsync(this, (ok, msg) -> {
                syncNow.setEnabled(true);
                syncNow.setText("立即同步（双向合并）");
                cfStatus.setText((ok ? "✅ " : "❌ ") + msg);
                cfStatus.setTextColor(ok ? ACCENT : Color.parseColor("#D9534F"));
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            });
        });
        box.addView(touchable(syncNow));
        box.addView(info("同步完再弹出键盘就生效（键盘会自动重新加载词频和自造词）。\n"
                + "键盘里也能同步：首行「设置」→ 面板里的「同步数据」，进度和结果会显示在面板标题上。\n"
                + "第一次用：一台设备先同步一次把本机数据传上去，另一台再同步就会合并下来。"));

        section(box, tv ? "电视上怎么用" : "怎么启用");
        if (tv) {
            box.addView(info("1. 系统设置 → 设备偏好设置 → 键盘 → 管理键盘 → 打开「我的输入法 TV」\n"
                    + "2. 再选「当前键盘」→ 我的输入法 TV\n"
                    + "3. 回到任意输入框，按遥控器 OK 就会弹出键盘\n"
                    + "方向键在键盘格子上走，OK 上屏；返回键先退编码、再退面板、最后才收键盘。"));
        } else {
            box.addView(info("1. 系统设置 → 键盘与输入法 → 管理输入法 → 打开「我的输入法」\n"
                    + "2. 点任意输入框 → 选择输入法 → 我的输入法\n"
                    + "3. 若提示「应用未安装」，先卸载同文输入法（签名不同，不能覆盖）。"));
        }
        box.addView(info("笔画键位：一=h、丨=s、丿=p、丶=n、乙=z，? 是任意笔画。例：「十」打 h s，「人」打 p n。"));

        TextView version = new TextView(this);
        version.setText("我的输入法 " + versionText()
                + " · 本地编译版");
        version.setTextColor(Color.parseColor("#9AA0A8"));
        version.setTextSize(12);
        version.setPadding(0, dp(24), 0, 0);
        box.addView(version);

        setContentView(scroll);
        // 进设置页就按当前设置重排一次后台同步：填了网址但没动开关时也要挂上
        SyncScheduler.apply(this);
        refreshStatus();
        refreshMic();

        // 电视：进页面就把焦点放在「弹出键盘」上，一下 OK 就能验证
        if (tv) {
            showIme.post(() -> {
                showIme.requestFocus();
                scroll.smoothScrollTo(0, testBox.getTop() - dp(20));
            });
        }

        // 从键盘「语音输入」跳过来时直接申请权限
        if (savedInstanceState == null && getIntent() != null
                && getIntent().getBooleanExtra("request_mic", false)) {
            requestMic();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        refreshMic();
    }

    /** 数一下多行文本里有几条（自造词 / 常用语都按一行一条存）。 */
    private static int countLines(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        int n = 0;
        for (String line : raw.split("\n")) {
            if (!line.trim().isEmpty()) n++;
        }
        return n;
    }

    /** 版本号来自安装包本身，不会和实际版本脱节。 */
    private String versionText() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + pi.versionName + "（" + pi.versionCode + "）";
        } catch (PackageManager.NameNotFoundException e) {
            return "未知";
        }
    }

    /**
     * 让控件在电视上也能被遥控器选中：
     * 系统一直处于触摸模式，只加 focusable 是拿不到焦点的，必须再加 focusableInTouchMode，
     * 同时画一圈描边，否则按了方向键也看不出焦点在哪。
     */
    private <T extends View> T touchable(T v) {
        v.setFocusable(true);
        if (tv) {
            v.setFocusableInTouchMode(true);
            if (Build.VERSION.SDK_INT >= 26) v.setDefaultFocusHighlightEnabled(false);
            if (v.getForeground() == null) v.setForeground(focusRing());
        }
        return v;
    }

    /** 焦点框只在被选中时显示，平时透明，不然整页控件都套着蓝框。 */
    private Drawable focusRing() {
        GradientDrawable on = new GradientDrawable();
        on.setColor(Color.TRANSPARENT);
        on.setCornerRadius(dp(8));
        on.setStroke(Math.max(2, dp(tv ? 4 : 2)), ACCENT);
        GradientDrawable off = new GradientDrawable();
        off.setColor(Color.TRANSPARENT);
        off.setCornerRadius(dp(8));
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[]{android.R.attr.state_pressed}, on);
        sl.addState(new int[]{}, off);
        return sl;
    }

    private Drawable editBoxBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), tv ? ACCENT : 0xFFD0D4DA);
        return g;
    }

    /** 让系统文件选择器挑一个 .ssf 皮肤包。 */
    private void pickSkinFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_SKIN);
        } catch (Exception e) {
            Toast.makeText(this, "这台电视没有文件选择器：" + e, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SKIN || resultCode != RESULT_OK || data == null) return;
        if (data.getData() == null) return;
        try {
            Skin skin = SogouSkin.importFrom(this, data.getData());
            SkinStore.saveCustom(this, skin);
            prefs.edit().putString("skin_id", skin.id).apply();
            Toast.makeText(this, "已导入并切换：" + skin.name
                    + "\n回到输入框就能看到效果（长按皮肤可删除）", Toast.LENGTH_LONG).show();
            recreate();
        } catch (Throwable t) {
            Toast.makeText(this, "导入失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    private void requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "麦克风权限已授予", Toast.LENGTH_SHORT).show();
            refreshMic();
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 100);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                          int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshMic();
        if (requestCode == 100) {
            boolean ok = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            Toast.makeText(this, ok ? "已授予麦克风权限，可回键盘语音输入"
                    : "未授予麦克风权限，语音输入不可用", Toast.LENGTH_SHORT).show();
        }
    }

    private void refreshMic() {
        if (micView == null) return;
        boolean ok = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        micView.setText(ok ? "麦克风权限：已授予 ✅" : "麦克风权限：未授予 ❎　点下面按钮申请");
        micView.setTextColor(ok ? ACCENT : Color.parseColor("#D9534F"));
    }

    private void refreshStatus() {
        InputMethodManager imm =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        boolean recognized = false;
        boolean enabled = false;
        if (imm != null) {
            for (InputMethodInfo info : imm.getInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) {
                    recognized = true;
                    break;
                }
            }
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) {
                if (info.getPackageName().equals(getPackageName())) {
                    enabled = true;
                    break;
                }
            }
        }
        String current = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean isDefault = current != null && current.contains(getPackageName());
        statusView.setText("自检 → 系统已识别：" + (recognized ? "是" : "否")
                + "　已启用：" + (enabled ? "是" : "否")
                + "\n当前默认输入法：" + (isDefault ? "我的输入法" :
                (current == null ? "未设置" : current)));
    }

    private void section(LinearLayout box, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(Color.parseColor("#1A1A1A"));
        tv.setPadding(0, dp(22), 0, dp(8));
        box.addView(tv);
    }

    private TextView info(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(Color.parseColor("#666666"));
        tv.setPadding(0, dp(6), 0, dp(6));
        return tv;
    }
}
