package com.reelcounter.app;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;

import java.util.Calendar;
import java.util.List;

/**
 * Shared keys + helpers. Usage time/opens come from the official
 * {@link UsageStatsManager}; reel counts are written by the accessibility
 * service. No running service, no foreground-start restrictions.
 */
public final class Usage {

    private Usage() {}

    public static final String PREFS = "reel_counter";

    // Reels (written by the accessibility service)
    public static final String KEY_REELS_TODAY = "today_count";
    public static final String KEY_REELS_TOTAL = "count";
    public static final String KEY_REELS_DATE = "today_date";
    public static final String KEY_GOAL = "daily_goal";       // reels/day
    public static final String KEY_REELS_ONLY = "reels_only";
    public static final int DEFAULT_GOAL = 100;

    // Usage stats
    public static final String KEY_TODAY_MS = "ig_today_ms";
    public static final String KEY_OPENS = "ig_opens_today";
    public static final String KEY_WEEK_MS = "ig_week_ms";

    public static final String KEY_SHOW_BUBBLE = "show_bubble";

    public static final String INSTAGRAM_PKG = "com.instagram.android";

    /** Whether the user has granted "Usage access". */
    public static boolean hasUsageAccess(Context ctx) {
        AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
        if (ops == null) {
            return false;
        }
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), ctx.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    /** Query Instagram time + opens for today and total for the last 7 days. */
    public static void refresh(Context ctx, SharedPreferences prefs) {
        if (!hasUsageAccess(ctx)) {
            return;
        }
        UsageStatsManager usm =
                (UsageStatsManager) ctx.getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long dayStart = startOfToday();

        long todayMs = 0;
        int opens = 0;
        long lastResume = -1;
        UsageEvents events = usm.queryEvents(dayStart, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.getNextEvent(e)) {
            if (!INSTAGRAM_PKG.equals(e.getPackageName())) {
                continue;
            }
            int type = e.getEventType();
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                lastResume = e.getTimeStamp();
                opens++;
            } else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND && lastResume >= 0) {
                todayMs += e.getTimeStamp() - lastResume;
                lastResume = -1;
            }
        }
        if (lastResume >= 0) {
            todayMs += now - lastResume;
        }

        long weekMs = 0;
        List<UsageStats> stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, now - 7L * 86400_000L, now);
        if (stats != null) {
            for (UsageStats s : stats) {
                if (INSTAGRAM_PKG.equals(s.getPackageName())) {
                    weekMs += s.getTotalTimeInForeground();
                }
            }
        }

        prefs.edit()
                .putLong(KEY_TODAY_MS, todayMs)
                .putInt(KEY_OPENS, opens)
                .putLong(KEY_WEEK_MS, weekMs)
                .apply();
    }

    public static long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static int dayStamp() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }
}
