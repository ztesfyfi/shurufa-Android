package com.ztesfyfi.ime;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/**
 * 后台定时同步任务：系统调度到点后跑一次「拉云端 → 合并 → 推回云端」。
 *
 * 结果不需要弹提示——用户没在看键盘。写回 prefs 后把 {@link SyncClient#reloadNeeded}
 * 置位，下次弹出键盘时自动换成新数据；设置页的「上次同步」也会显示这次的时间和结果。
 */
public class SyncWorker extends Worker {

    public SyncWorker(@NonNull Context ctx, @NonNull WorkerParameters params) {
        super(ctx, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            SyncClient.syncBlocking(getApplicationContext());
            SyncClient.reloadNeeded = true;
            return Result.success();
        } catch (IllegalStateException e) {
            // 配置问题（没填网址、401、HTTP 非 200）：重试也不会变好，直接失败
            return Result.failure();
        } catch (Throwable t) {
            // 网络抖动、超时：交给系统按指数退避重试
            return Result.retry();
        }
    }
}
