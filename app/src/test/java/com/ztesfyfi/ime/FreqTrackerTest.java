package com.ztesfyfi.ime;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** FreqTracker 的落盘格式、上限、快照隔离与攒批落盘语义。 */
public class FreqTrackerTest {

    private MemoryPrefs prefs;
    /** 手动触发攒批落盘：记录 postDelayed 收到的任务，测试里自己跑。 */
    private final List<Runnable> pendingSaves = new ArrayList<>();
    private FreqTracker tracker;

    @Before
    public void setUp() {
        prefs = new MemoryPrefs();
        tracker = new FreqTracker(prefs, (task, delayMillis) -> pendingSaves.add(task));
    }

    private void runPendingSaves() {
        for (Runnable task : new ArrayList<>(pendingSaves)) task.run();
        pendingSaves.clear();
    }

    @Test
    public void bump_thenFlush_roundTripsThroughPrefs() throws Exception {
        tracker.bump("你好");
        runPendingSaves();

        FreqTracker reloaded = new FreqTracker(prefs, (task, d) -> { });
        reloaded.load();
        assertEquals(1, reloaded.model().count("你好"));
        assertTrue(reloaded.model().lastUsed("你好") > 0);
    }

    @Test
    public void bump_capsAt99() throws Exception {
        // 直接灌满 99 次，再 bump 也不该涨
        JSONObject full = new JSONObject();
        full.put("词", 99);
        prefs.put("user_freq", full.toString());
        tracker.load();
        tracker.bump("词");
        assertEquals(99, tracker.model().count("词"));
    }

    @Test
    public void bump_keepsSingleEventNotPerCandidatePosition() {
        tracker.bump("词");
        tracker.bump("词");
        assertEquals(2, tracker.model().count("词"));
    }

    @Test
    public void downrank_addsPenalty_onlyForThatWord() {
        tracker.downrank("fossil");
        assertEquals(12000, tracker.model().penalty("fossil"));
        assertEquals(0, tracker.model().penalty("别的"));
        // 空词忽略，不写盘
        tracker.downrank("");
        tracker.downrank(null);
        assertTrue(prefs.get("downranked_words", "").contains("fossil"));
        assertFalse(prefs.get("downranked_words", "").contains("别的"));
    }

    @Test
    public void snapshot_freezesCounts_againstLaterBumps() {
        tracker.bump("词");
        Dictionary.Freq snap = tracker.snapshot();
        assertEquals(1, snap.count("词"));
        tracker.bump("词");
        tracker.bump("词");
        // 快照不受后续 bump 影响；实时视图反映最新值
        assertEquals(1, snap.count("词"));
        assertEquals(3, tracker.model().count("词"));
    }

    @Test
    public void delayedSave_runsOnceForBurst_thenFlushes() throws Exception {
        tracker.bump("一");
        tracker.bump("一");
        tracker.bump("一");
        // 攒批：连打 3 个字只挂 1 个延迟保存任务
        assertEquals(1, pendingSaves.size());
        runPendingSaves();
        JSONObject counts = new JSONObject(prefs.get("user_freq", ""));
        assertEquals(3, counts.getInt("一"));
        assertFalse(tracker.isDirty());
    }

    @Test
    public void flushIfDirty_writesOnlyWhenDirty() {
        tracker.flushIfDirty(); // 没改过不该写盘
        assertFalse(prefs.map.containsKey("user_freq"));
        tracker.bump("词");
        tracker.flushIfDirty();
        assertTrue(prefs.map.containsKey("user_freq"));
    }
}
