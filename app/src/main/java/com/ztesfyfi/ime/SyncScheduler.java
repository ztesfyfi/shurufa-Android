package com.ztesfyfi.ime;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/**
 * 后台定时同步的排期器。
 *
 * 用 WorkManager 的「唯一周期任务」：同一个名字只会有一条，改间隔就是 UPDATE 覆盖，
 * 关掉就是 cancel，不会攒出一堆重复任务。
 *
 * 几个系统限制得知道：
 *   - 最小周期 15 分钟，这里给的是小时级，没问题；
 *   - 加了「需要网络」约束，没网时不会跑，等有网了系统再补；
 *   - 深睡/省电模式下系统可能把执行往后推，实际间隔会比设定值长——这是系统行为，
 *     不是没生效。真要立刻同步，键盘面板里点「同步数据」。
 */
final class SyncScheduler {

    static final String WORK_NAME = "myime-cloud-sync";
    /** 开关：后台定时同步。 */
    static final String PREF_AUTO = "cf_auto";
    /** 间隔小时数。 */
    static final String PREF_HOURS = "cf_auto_hours";

    static final int DEFAULT_HOURS = 6;
    /** 界面上给的几档。 */
    static final int[] HOURS_CHOICES = {1, 6, 12, 24};

    private SyncScheduler() {
    }

    static boolean autoEnabled(SharedPreferences sp) {
        return sp.getBoolean(PREF_AUTO, true);
    }

    static int hours(SharedPreferences sp) {
        int h = sp.getInt(PREF_HOURS, DEFAULT_HOURS);
        return h < 1 || h > 24 ? DEFAULT_HOURS : h;
    }

    /** 按当前设置重新排期：开着且配了网址就挂上周期任务，否则取消。可以反复调用。 */
    static void apply(Context ctx) {
        Context app = ctx.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(SyncClient.PREF, Context.MODE_PRIVATE);
        WorkManager wm = WorkManager.getInstance(app);
        if (!autoEnabled(sp) || !SyncClient.isConfigured(sp)) {
            wm.cancelUniqueWork(WORK_NAME);
            return;
        }
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(
                SyncWorker.class, hours(sp), TimeUnit.HOURS)
                .setConstraints(new Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .addTag(WORK_NAME)
                .build();
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req);
    }
}
