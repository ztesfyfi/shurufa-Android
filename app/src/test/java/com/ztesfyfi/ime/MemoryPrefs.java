package com.ztesfyfi.ime;

import java.util.HashMap;
import java.util.Map;

/** 测试用的内存 {@link StringPrefs}：无 Android 依赖，行为与 SharedPreferences 一致。 */
final class MemoryPrefs implements StringPrefs {

    final Map<String, String> map = new HashMap<>();

    @Override
    public String get(String key, String def) {
        return map.containsKey(key) ? map.get(key) : def;
    }

    @Override
    public void put(String key, String value) {
        map.put(key, value);
    }

    @Override
    public void putAll(Map<String, String> values) {
        map.putAll(values);
    }

    @Override
    public void remove(String key) {
        map.remove(key);
    }
}
