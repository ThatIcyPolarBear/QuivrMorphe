package be.quivrmorphe.extension.quivr.favorites;

import android.annotation.SuppressLint;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;

import java.util.Calendar;

import be.quivrmorphe.extension.quivr.widget.WidgetPrefs;

/**
 * Schedules a daily network-aware JobScheduler task to check whether the user's favorite
 * restaurant serves any favorited dish today.
 */
public final class FavoriteDishScheduler {
    private static final String TAG = "QuivrFavDishes";
    private static final int JOB_ID = 49101;
    private static final long DEADLINE_WINDOW_MS = 30L * 60L * 1000L;
    private static final long IMMEDIATE_DELAY_MS = 60L * 1000L;

    private FavoriteDishScheduler() {
    }

    @SuppressLint("MissingPermission")
    public static void scheduleDailyCheck(Context context) {
        if (context == null || !FavoriteDishPrefs.isPatchEnabled(context)) {
            return;
        }
        if (!FavoriteDishPrefs.isNotificationsEnabled(context)) {
            cancelScheduledCheck(context);
            return;
        }
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }

        long delayMs = computeNextDelayMs(context);
        ComponentName service = new ComponentName(context, FavoriteDishCheckJobService.class);
        JobInfo.Builder builder = new JobInfo.Builder(JOB_ID, service)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(delayMs)
                .setOverrideDeadline(delayMs + DEADLINE_WINDOW_MS)
                .setPersisted(true);

        try {
            scheduler.schedule(builder.build());
        } catch (Throwable t) {
            // Fallback without setPersisted if RECEIVE_BOOT_COMPLETED is unavailable.
            try {
                JobInfo fallback = new JobInfo.Builder(JOB_ID, service)
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setMinimumLatency(delayMs)
                        .setOverrideDeadline(delayMs + DEADLINE_WINDOW_MS)
                        .build();
                scheduler.schedule(fallback);
            } catch (Throwable ignored) {
                Log.w(TAG, "Failed to schedule favorite dish daily check", t);
            }
        }
    }

    public static void cancelScheduledCheck(Context context) {
        if (context == null) {
            return;
        }
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) {
            scheduler.cancel(JOB_ID);
        }
    }

    private static long computeNextDelayMs(Context context) {
        int targetHour = FavoriteDishPrefs.getNotificationHour(context);
        int targetMinute = FavoriteDishPrefs.getNotificationMinute(context);

        Calendar now = Calendar.getInstance();
        Calendar target = Calendar.getInstance();
        target.set(Calendar.HOUR_OF_DAY, targetHour);
        target.set(Calendar.MINUTE, targetMinute);
        target.set(Calendar.SECOND, 0);
        target.set(Calendar.MILLISECOND, 0);

        String todayIso = WidgetPrefs.todayStamp();
        boolean notifiedToday = FavoriteDishPrefs.hasAnyNotificationToday(context, todayIso);

        if (target.getTimeInMillis() > now.getTimeInMillis() && !notifiedToday) {
            return target.getTimeInMillis() - now.getTimeInMillis();
        }

        // If target time passed today, we haven't notified yet, and it's still before 20:00, check soon.
        if (!notifiedToday && now.get(Calendar.HOUR_OF_DAY) < 20) {
            return IMMEDIATE_DELAY_MS;
        }

        // Otherwise schedule for tomorrow at the configured target time.
        target.add(Calendar.DAY_OF_YEAR, 1);
        long diff = target.getTimeInMillis() - now.getTimeInMillis();
        return Math.max(IMMEDIATE_DELAY_MS, diff);
    }
}
