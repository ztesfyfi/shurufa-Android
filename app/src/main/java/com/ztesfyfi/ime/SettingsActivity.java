package com.ztesfyfi.ime;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 设置页：启用自检、默认方案、常用语、麦克风权限、皮肤/高度、同步参数、版本。 */
public class SettingsActivity extends Activity {

    private static final int REQ_SKIN = 1001;

    private TextView statusView;
    private TextView micView;
    private SharedPreferences prefs;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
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
        box.setPadding(dp(20), dp(24), dp(20), dp(24));
        scroll.addView(box);

        TextView title = new TextView(this);
        title.setText("我的输入法 · 设置");
        title.setTextSize(22);
        title.setTextColor(Color.parseColor("#1A7FF3"));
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
        statusView.setTextColor(Color.parseColor("#1A7FF3"));
        statusView.setPadding(0, dp(12), 0, dp(12));
        box.addView(statusView);

        Button enable = new Button(this);
        enable.setText("① 去系统启用输入法");
        enable.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        });
        box.addView(enable);

        Button pick = new Button(this);
        pick.setText("② 弹出输入法切换框");
        pick.setOnClickListener(v -> {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        box.addView(pick);
        box.addView(info("顺序：先点 ① 打开「我的输入法」开关 → 返回 → 点 ② 选「我的输入法」→ 再点任意输入框。"));

        section(box, "默认输入方案");
        RadioGroup group = new RadioGroup(this);
        RadioButton stroke = new RadioButton(this);
        stroke.setId(1);
        stroke.setText("笔画输入（一 丨 丿 丶 乙）");
        RadioButton pinyin = new RadioButton(this);
        pinyin.setId(2);
        pinyin.setText("拼音输入");
        group.addView(stroke);
        group.addView(pinyin);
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

        section(box, "语音输入（需要麦克风权限）");
        micView = new TextView(this);
        micView.setTextSize(13);
        micView.setPadding(0, dp(4), 0, dp(8));
        box.addView(micView);
        Button mic = new Button(this);
        mic.setText("申请麦克风权限");
        mic.setOnClickListener(v -> requestMic());
        box.addView(mic);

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
        box.addView(importSkin);
        box.addView(info("导入后会自动切换到这套皮肤，并记住它；在皮肤页长按可删除。"));

        section(box, "Cloudflare 同步（参数先保存，同步逻辑后续接入）");
        EditText url = new EditText(this);
        url.setHint("Worker 地址，例如 https://xxx.workers.dev");
        url.setText(prefs.getString("cf_url", ""));
        box.addView(url);
        EditText token = new EditText(this);
        token.setHint("Token");
        token.setText(prefs.getString("cf_token", ""));
        box.addView(token);
        Button save = new Button(this);
        save.setText("保存同步设置");
        save.setOnClickListener(v -> {
            prefs.edit()
                    .putString("cf_url", url.getText().toString())
                    .putString("cf_token", token.getText().toString())
                    .apply();
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
        });
        box.addView(save);

        section(box, "怎么启用");
        box.addView(info("1. 系统设置 → 键盘与输入法 → 管理输入法 → 打开「我的输入法」\n"
                + "2. 点任意输入框 → 选择输入法 → 我的输入法\n"
                + "3. 若提示「应用未安装」，先卸载同文输入法（签名不同，不能覆盖）。"));
        box.addView(info("笔画键位：一=h、丨=s、丿=p、丶=n、乙=z，? 是任意笔画。例：「十」打 h s，「人」打 p n。"));

        TextView version = new TextView(this);
        version.setText("我的输入法 " + versionText() + " · 本地编译版");
        version.setTextColor(Color.parseColor("#9AA0A8"));
        version.setTextSize(12);
        version.setPadding(0, dp(24), 0, 0);
        box.addView(version);

        setContentView(scroll);
        refreshStatus();
        refreshMic();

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

    /** 版本号来自安装包本身，不会和实际版本脱节。 */
    private String versionText() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return "v" + pi.versionName + "（" + pi.versionCode + "）";
        } catch (PackageManager.NameNotFoundException e) {
            return "未知";
        }
    }

    /** 让系统文件选择器挑一个 .ssf 皮肤包。 */
    private void pickSkinFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_SKIN);
        } catch (Exception e) {
            Toast.makeText(this, "这台手机没有文件选择器：" + e, Toast.LENGTH_LONG).show();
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
        micView.setTextColor(ok ? Color.parseColor("#1A7FF3") : Color.parseColor("#D9534F"));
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
