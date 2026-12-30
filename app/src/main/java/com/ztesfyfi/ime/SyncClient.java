package com.ztesfyfi.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cloudflare 同步（手机端）。
 *
 * 用 cloudflare-sync/worker 里那个 Worker：它把每个文件存在 KV 里，
 * 这里只用一个文件 {@link #FILE_NAME}，内容格式见 {@link SyncPayload}。
 *
 * 同步 = 拉云端 → 和本地合并 → 写回本地 → 推回云端。
 * 这样两台设备谁都不会覆盖谁：词频取大、常用语和自造词取并集。
 *
 * 没有任何第三方依赖，直接 HttpURLConnection。
 */
final class SyncClient {

    static final String PREF = "myime";
    /** 云端存的文件名（Worker 里的 NAME_RE 允许点、横线）。 */
    static final String FILE_NAME = "myime-prefs.txt";

    private static final String KEY_URL = "cf_url";
    private static final String KEY_TOKEN = "cf_token";
    private static final String KEY_FREQ = "user_freq";
    private static final String KEY_FREQ_TIME = "user_freq_time";
    private static final String KEY_DOWNRANK = "downranked_words";
    private static final String KEY_PHRASES = "phrases";
    private static final String KEY_WORDS = "user_words";
    private static final String KEY_LAST_AT = "cf_last_at";
    private static final String KEY_LAST_MSG = "cf_last_msg";

    /** 同步把数据写回本地后置位，键盘下次弹出时会重新加载内存里的词频/自造词。 */
    static volatile boolean reloadNeeded = false;

    interface Callback {
        /** 回调在主线程。 */
        void done(boolean ok, String msg);
    }

    private SyncClient() {
    }

    /** 只有 HTTPS 地址和至少 32 字符 Token 都配置完整时才允许同步/调度。 */
    static boolean isConfigured(SharedPreferences sp) {
        if (sp == null) return false;
        String url = trim(sp.getString(KEY_URL, ""));
        String token = trim(sp.getString(KEY_TOKEN, ""));
        return url.startsWith("https://") && token.length() >= 32;
    }

    static void syncAsync(Context ctx, Callback cb) {
        Context app = ctx.getApplicationContext();
        new Thread(() -> {
            boolean ok;
            String msg;
            try {
                msg = syncBlocking(app);
                ok = true;
            } catch (Throwable t) {
                String m = t.getMessage();
                msg = (m == null || m.isEmpty()) ? t.toString() : m;
                ok = false;
                app.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                        .putLong(KEY_LAST_AT, System.currentTimeMillis())
                        .putString(KEY_LAST_MSG, "失败：" + msg).apply();
            }
            final boolean fOk = ok;
            final String fMsg = msg;
            new Handler(Looper.getMainLooper()).post(() -> cb.done(fOk, fMsg));
        }, "myime-sync").start();
    }

    /** 同步一次，返回给用户看的摘要；出错抛异常，消息就是提示语。 */
    static String syncBlocking(Context ctx) throws Exception {
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String base = trim(sp.getString(KEY_URL, ""));
        String token = trim(sp.getString(KEY_TOKEN, ""));
        if (base.isEmpty()) {
            throw new IllegalStateException("请先填写 Cloudflare Worker 的 HTTPS 地址");
        }
        if (!base.startsWith("https://")) {
            throw new IllegalStateException("同步仅允许 HTTPS 地址，不能使用 HTTP");
        }
        if (token.length() < 32) {
            throw new IllegalStateException("请配置至少 32 个字符的 SYNC_TOKEN；未配置 Token 时同步会被拒绝");
        }
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);

        SyncPayload local = readLocal(sp);
        String url = base + "/api/files/" + FILE_NAME;

        // 1) 拉云端
        HttpURLConnection get = open(url, token, "GET");
        SyncPayload remote = new SyncPayload();
        boolean cloudHasData = true;
        try {
            int code = get.getResponseCode();
            if (code == 200) {
                remote = SyncPayload.parse(readText(get.getInputStream()));
            } else if (code == 404) {
                cloudHasData = false;    // 云端还没传过，第一次同步
            } else if (code == 401) {
                throw new IllegalStateException("云端认证失败（401）：请确认 Worker 已配置至少 32 个字符的 SYNC_TOKEN Secret、已重新 Deploy，且本机 Token 与 Secret 完全一致。只填写 Token 本体。");
            } else {
                throw new IllegalStateException("读取云端失败（HTTP " + code + "）"
                        + snippet(get));
            }
        } finally {
            get.disconnect();
        }

        // 2) 合并，写回本地（先本地后云端：这样即使上传失败，本机也已经拿到云端的数据）
        SyncPayload merged = SyncPayload.merge(local, remote);
        merged.time = System.currentTimeMillis() / 1000L;
        writeLocal(sp, merged);
        reloadNeeded = true;

        // 3) 推回云端
        String body = merged.serialize();
        HttpURLConnection put = open(url, token, "PUT");
        boolean changed = true;
        try {
            put.setDoOutput(true);
            put.setFixedLengthStreamingMode(body.getBytes("UTF-8").length);
            try (OutputStream out = put.getOutputStream()) {
                out.write(body.getBytes("UTF-8"));
            }
            int code = put.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("上传失败（HTTP " + code + "）" + snippet(put));
            }
            String resp = readText(put.getInputStream());
            changed = !resp.contains("\"changed\":false");
        } finally {
            put.disconnect();
        }

        String msg = (cloudHasData ? "同步完成：" : "首次同步完成（云端原本是空的）：")
                + merged.summary() + (changed ? "" : "，云端内容没变化");
        sp.edit().putLong(KEY_LAST_AT, System.currentTimeMillis())
                .putString(KEY_LAST_MSG, msg).apply();
        return msg;
    }

    /** 上次同步的时间与结果，给设置页显示。 */
    static String lastSyncText(SharedPreferences sp) {
        long at = sp.getLong(KEY_LAST_AT, 0);
        if (at == 0) return "还没同步过";
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA);
        String msg = sp.getString(KEY_LAST_MSG, "");
        return "上次同步 " + f.format(new java.util.Date(at))
                + (msg.isEmpty() ? "" : "　" + msg);
    }

    // ---------------- 本地读写 ----------------

    static SyncPayload readLocal(SharedPreferences sp) {
        SyncPayload p = new SyncPayload();
        // 词频：本地存的是 JSON（词 → 次数），老版本就是这格式
        String freqRaw = sp.getString(KEY_FREQ, "");
        if (!freqRaw.isEmpty()) {
            try {
                JSONObject obj = new JSONObject(freqRaw);
                Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    p.freq.put(k, obj.optInt(k, 1));
                }
            } catch (JSONException ignored) {
            }
        }
        String timesRaw = sp.getString(KEY_FREQ_TIME, "");
        if (!timesRaw.isEmpty()) {
            try {
                JSONObject times = new JSONObject(timesRaw);
                Iterator<String> keys = times.keys();
                while (keys.hasNext()) {
                    String word = keys.next();
                    p.freqTimes.put(word, times.optLong(word, 0L));
                }
            } catch (JSONException ignored) { }
        }
        String downrankRaw = sp.getString(KEY_DOWNRANK, "");
        if (!downrankRaw.isEmpty()) {
            try {
                JSONArray values = new JSONArray(downrankRaw);
                for (int i = 0; i < values.length(); i++) {
                    String word = values.optString(i, "");
                    if (!word.isEmpty()) p.downrankedWords.add(word);
                }
            } catch (JSONException ignored) { }
        }
        for (String line : sp.getString(KEY_PHRASES, "").split("\n")) {
            String s = trim(line);
            if (!s.isEmpty() && !p.phrases.contains(s)) p.phrases.add(s);
        }
        LinkedHashMap<String, UserDictionary.Entry> parsedWords =
                UserDictionary.parse(sp.getString(KEY_WORDS, ""), null);
        for (UserDictionary.Entry entry : parsedWords.values()) {
            p.words.put(entry.word, entry.pinyin);
            p.wordWeights.put(entry.word, entry.weight);
        }
        return p;
    }

    static void writeLocal(SharedPreferences sp, SyncPayload p) {
        JSONObject freq = new JSONObject();
        for (Map.Entry<String, Integer> e : p.freq.entrySet()) {
            try {
                freq.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        JSONObject times = new JSONObject();
        for (Map.Entry<String, Long> e : p.freqTimes.entrySet()) {
            try { times.put(e.getKey(), e.getValue()); }
            catch (JSONException ignored) { }
        }
        JSONArray downranked = new JSONArray();
        for (String word : p.downrankedWords) downranked.put(word);
        StringBuilder phrases = new StringBuilder();
        for (String s : p.phrases) {
            if (phrases.length() > 0) phrases.append('\n');
            phrases.append(s);
        }
        List<UserDictionary.Entry> wordEntries = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : p.words.entrySet()) {
            int weight = p.wordWeights.containsKey(e.getKey())
                    ? p.wordWeights.get(e.getKey()) : UserDictionary.DEFAULT_WEIGHT;
            wordEntries.add(new UserDictionary.Entry(e.getValue(), e.getKey(), weight));
        }
        String words = UserDictionary.serialize(wordEntries);
        sp.edit()
                .putString(KEY_FREQ, freq.toString())
                .putString(KEY_FREQ_TIME, times.toString())
                .putString(KEY_DOWNRANK, downranked.toString())
                .putString(KEY_PHRASES, phrases.toString())
                .putString(KEY_WORDS, words)
                .apply();
    }

    // ---------------- HTTP 小工具 ----------------

    private static HttpURLConnection open(String url, String token, String method) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        // Worker 强制认证；调用方必须先校验 Token，始终发送 Bearer Token。
        if (token != null && !token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        c.setRequestProperty("Accept", "text/plain");
        if ("PUT".equals(method)) c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        return c;
    }

    private static String readText(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream i = in) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8");
        }
    }

    /** 把云端返回的报错内容截一小段，方便排除问题。 */
    private static String snippet(HttpURLConnection c) {
        try {
            InputStream es = c.getErrorStream();
            if (es == null) return "";
            String s = readText(es).trim();
            if (s.isEmpty()) return "";
            if (s.length() > 120) s = s.substring(0, 120) + "…";
            return "：" + s;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
