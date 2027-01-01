package com.ztesfyfi.ime;

import android.content.SharedPreferences;

import java.util.Map;

/** 生产环境的 {@link StringPrefs} 实现：包装 SharedPreferences。 */
final class SharedPrefsStore implements StringPrefs {

    private final SharedPreferences prefs;

    SharedPrefsStore(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    @Override
    public String get(String key, String def) {
        return prefs.getString(key, def);
    }

    @Override
    public void put(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    @Override
    public void putAll(Map<String, String> values) {
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, String> e : values.entrySet()) {
            editor.putString(e.getKey(), e.getValue());
        }
        editor.apply();
    }

    @Override
    public void remove(String key) {
        prefs.edit().remove(key).apply();
    }
}
