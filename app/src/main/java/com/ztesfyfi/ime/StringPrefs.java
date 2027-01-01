package com.ztesfyfi.ime;

import java.util.Map;

/**
 * 持久化的最小读写接口（ARCHITECTURE 第 5 层与存储后端之间的缝）。
 * 生产实现包 {@link SharedPrefsStore}（SharedPreferences）；
 * JVM 单测用内存实现，个人数据层因此可以在桌面直接测。
 * 只覆盖存储类实际用到的操作：字符串读写与删除。
 */
public interface StringPrefs {

    String get(String key, String def);

    void put(String key, String value);

    /** 一次原子写入多个键（对齐 SharedPreferences 一次 edit 的语义）。 */
    void putAll(Map<String, String> values);

    void remove(String key);
}
