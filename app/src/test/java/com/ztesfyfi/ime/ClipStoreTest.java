package com.ztesfyfi.ime;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** ClipStore 的置顶重排、捕获去重与上限裁剪语义。 */
public class ClipStoreTest {

    @Test
    public void capture_insertsAfterPinned_dedupsExisting() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.capture("a");
        store.capture("b");
        store.capture("c");
        store.setPinned("a", true);
        store.reorder();
        store.savePinned();

        // 捕获已有内容 = 提到置顶之后的第一位，而不是重复
        store.capture("b");
        assertEquals(Arrays.asList("a", "b", "c"), store.history);
    }

    @Test
    public void reorder_putsPinnedFirst_keepsRelativeOrder() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.capture("x");
        store.capture("y");
        store.capture("z");
        store.setPinned("z", true);
        store.setPinned("x", true);
        store.reorder();
        // 置顶按 pinned 集合的插入顺序在前（先 z 后 x），其余保持原相对顺序
        assertEquals(Arrays.asList("z", "x", "y"), store.history);
    }

    @Test
    public void capture_trimsToLimit_keepingNewest() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        for (int i = 0; i < ClipStore.CLIP_LIMIT + 20; i++) {
            store.capture("条目-" + i);
        }
        assertEquals(ClipStore.CLIP_LIMIT, store.history.size());
        assertEquals("条目-" + (ClipStore.CLIP_LIMIT + 19), store.history.get(0));
        assertFalse(store.history.contains("条目-0"));
    }

    @Test
    public void load_restoresPinnedFirst_fromPrefs() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.capture("m1");
        store.capture("m2");
        store.setPinned("m2", true);
        store.reorder();
        store.save();
        store.savePinned();

        ClipStore reloaded = new ClipStore(prefs);
        reloaded.load();
        assertEquals(Arrays.asList("m2", "m1"), reloaded.history);
        assertTrue(reloaded.pinned.contains("m2"));
    }

    @Test
    public void remove_clearsFromHistoryAndPinned() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.capture("a");
        store.capture("b");
        store.setPinned("a", true);
        store.reorder();
        store.remove("a");
        assertEquals(Arrays.asList("b"), store.history);
        assertFalse(store.pinned.contains("a"));
    }

    @Test
    public void clear_wipesEverything_andRemovesPinnedKey() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.capture("a");
        store.setPinned("a", true);
        store.savePinned();
        store.clear();
        assertTrue(store.history.isEmpty());
        assertTrue(store.pinned.isEmpty());
        assertFalse(prefs.map.containsKey("clip_pinned"));
        // 历史文件仍存在，只是空数组
        assertEquals("[]", prefs.get("clip_history", "?"));
    }

    @Test
    public void savePinned_joinsWithNewline_skippingNulls() {
        MemoryPrefs prefs = new MemoryPrefs();
        ClipStore store = new ClipStore(prefs);
        store.setPinned("第一", true);
        store.setPinned("第二", true);
        store.savePinned();
        assertEquals("第一\n第二", prefs.get("clip_pinned", ""));
    }
}
