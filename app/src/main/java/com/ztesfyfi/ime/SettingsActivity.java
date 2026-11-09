package com.ztesfyfi.ime;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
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

import java.util.List;

/** 简洁设置中心：输入、外观、语音与 Cloudflare 同步。 */
public class SettingsActivity extends Activity {
    private static final int REQ_SKIN = 1001;
    private static final int REQ_MIC = 100;
    private static final int ACCENT = Color.rgb(45, 105, 220);
    private static final int TEXT = Color.rgb(32, 35, 40);
    private static final int MUTED = Color.rgb(112, 118, 128);
    private SharedPreferences prefs;
    private TextView imeStatus;
    private TextView micStatus;
    private TextView skinStatus;
    private TextView syncStatus;
    private Button syncButton;

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("myime", MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(246, 247, 249));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(22), dp(16), dp(28));
        scroll.addView(page);

        TextView title = text("设置", 26, TEXT, true);
        page.addView(title);
        TextView subtitle = text("MyIME  ·  " + versionText(), 13, MUTED, false);
        subtitle.setPadding(0, dp(4), 0, dp(18));
        page.addView(subtitle);

        // 输入设置
        LinearLayout inputCard = card(page, "输入设置");
        imeStatus = text("", 13, MUTED, false);
        imeStatus.setPadding(0, 0, 0, dp(10));
        inputCard.addView(imeStatus);

        RadioGroup modes = new RadioGroup(this);
        modes.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton stroke = new RadioButton(this);
        stroke.setId(1);
        stroke.setText("笔画");
        RadioButton pinyin = new RadioButton(this);
        pinyin.setId(2);
        pinyin.setText("拼音");
        modes.addView(stroke);
        modes.addView(pinyin);
        modes.check("pinyin".equals(prefs.getString("default_mode", "stroke")) ? 2 : 1);
        modes.setOnCheckedChangeListener((group, id) ->
                prefs.edit().putString("default_mode", id == 2 ? "pinyin" : "stroke").apply());
        inputCard.addView(modes);

        addButton(inputCard, "启用输入法", v ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        addButton(inputCard, "选择当前输入法", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });

        // 词库和个人数据
        LinearLayout dataCard = card(page, "个人词库");
        int phraseCount = countLines(prefs.getString("phrases", ""));
        int wordCount = countLines(prefs.getString("user_words", ""));
        dataCard.addView(text("常用语  " + phraseCount + " 条", 14, TEXT, false));
        TextView words = text("自造词  " + wordCount + " 条", 14, TEXT, false);
        words.setPadding(0, dp(10), 0, dp(10));
        dataCard.addView(words);
        Button clearWords = addButton(dataCard, "清空自造词", v -> {
            prefs.edit().putString("user_words", "").apply();
            words.setText("自造词  0 条");
            v.setEnabled(false);
            Toast.makeText(this, "自造词已清空", Toast.LENGTH_SHORT).show();
        });
        clearWords.setEnabled(wordCount > 0);

        // 外观
        LinearLayout appearanceCard = card(page, "外观");
        skinStatus = text("", 14, MUTED, false);
        appearanceCard.addView(skinStatus);
        addButton(appearanceCard, "导入皮肤包（.ssf / .zip）", v -> pickSkinFile());

        // 语音
        LinearLayout voiceCard = card(page, "语音输入");
        micStatus = text("", 14, MUTED, false);
        voiceCard.addView(micStatus);
        addButton(voiceCard, "麦克风权限", v -> requestMic());

        // Cloudflare
        LinearLayout cloudCard = card(page, "Cloudflare 同步");
        TextView cloudHint = text("将个人词频、常用语和自造词同步到自己的 Cloudflare。", 13, MUTED, false);
        cloudHint.setPadding(0, 0, 0, dp(10));
        cloudCard.addView(cloudHint);

        EditText url = edit(prefs.getString("cf_url", ""), "Worker 地址（https://…）", false);
        cloudCard.addView(url);
        EditText token = edit(prefs.getString("cf_token", ""), "同步 Token（可留空）", true);
        cloudCard.addView(token);

        CheckBox autoSync = new CheckBox(this);
        autoSync.setText("后台自动同步");
        autoSync.setTextColor(TEXT);
        autoSync.setChecked(SyncScheduler.autoEnabled(prefs));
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
        cloudCard.addView(interval);

        autoSync.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(SyncScheduler.PREF_AUTO, checked).apply();
            interval.setEnabled(checked);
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
            saveSync(url, token);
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

        TextView footer = text("MyIME  ·  无广告 · 个人数据由你管理", 12, MUTED, false);
        footer.setGravity(android.view.Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        page.addView(footer);

        setContentView(scroll);
        SyncScheduler.apply(this);
        refreshImeStatus();
        refreshMicStatus();
        refreshSkinStatus();

        if (getIntent() != null && getIntent().getBooleanExtra("import_skin", false)
                && state == null) {
            scroll.postDelayed(this::pickSkinFile, 250);
        }
        if (getIntent() != null && getIntent().getBooleanExtra("request_mic", false)
                && state == null) {
            scroll.postDelayed(this::requestMic, 250);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshImeStatus();
        refreshMicStatus();
        refreshSkinStatus();
        if (syncStatus != null) syncStatus.setText(SyncClient.lastSyncText(prefs));
    }

    private LinearLayout card(LinearLayout page, String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(dp(14));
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
        b.setOnClickListener(listener);
        parent.addView(b, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private EditText edit(String value, String hint, boolean password) {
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
        bg.setColor(Color.rgb(248, 249, 251));
        bg.setCornerRadius(dp(9));
        bg.setStroke(dp(1), Color.rgb(226, 229, 234));
        e.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        returnEditLayout(e, lp);
        return e;
    }

    private void returnEditLayout(EditText e, LinearLayout.LayoutParams lp) {
        // Kept separate so both Cloudflare fields share identical spacing.
        pendingEditLayout = lp;
    }
    private LinearLayout.LayoutParams pendingEditLayout;

    private void saveSync(EditText url, EditText token) {
        prefs.edit().putString("cf_url", url.getText().toString().trim())
                .putString("cf_token", token.getText().toString().trim()).apply();
        SyncScheduler.apply(this);
        Toast.makeText(this, "同步设置已保存", Toast.LENGTH_SHORT).show();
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
    }

    private void refreshMicStatus() {
        if (micStatus == null) return;
        boolean granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        micStatus.setText(granted ? "麦克风权限已授予" : "麦克风权限未授予");
        micStatus.setTextColor(granted ? ACCENT : MUTED);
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

    private void requestMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "麦克风权限已授予", Toast.LENGTH_SHORT).show();
            refreshMicStatus();
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_MIC) {
            refreshMicStatus();
            Toast.makeText(this, results.length > 0
                    && results[0] == PackageManager.PERMISSION_GRANTED
                    ? "麦克风权限已授予" : "未授予麦克风权限", Toast.LENGTH_SHORT).show();
        }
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
        if (requestCode != REQ_SKIN || resultCode != RESULT_OK || data == null
                || data.getData() == null) return;
        try {
            Skin skin = SogouSkin.importFrom(this, data.getData());
            SkinStore.saveCustom(this, skin);
            prefs.edit().putString("skin_id", skin.id).apply();
            Toast.makeText(this, "已导入并切换：" + skin.name, Toast.LENGTH_LONG).show();
            refreshSkinStatus();
        } catch (Throwable e) {
            Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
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
