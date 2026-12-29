package com.reelcounter.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import java.util.Calendar;

/**
 * Shared state + the live notification for the wall-free manual counter.
 * Only permission involved is POST_NOTIFICATIONS (a normal runtime grant) —
 * no accessibility, usage access, overlay or foreground service.
 */
public final class Counts {

    private Counts() {}

    public static final String PREFS = "reel_counter";
    public static final String KEY_TODAY = "today_count";
    public static final String KEY_TOTAL = "count";
    public static final String KEY_DATE = "today_date";
    public static final String KEY_GOAL = "daily_goal";
    public static final String KEY_NOTIF = "live_notif";
    public static final int DEFAULT_GOAL = 100;

    public static final String ACTION_INC = "com.reelcounter.app.INC";
    public static final String ACTION_RESET = "com.reelcounter.app.RESET";

    private static final String CHANNEL_ID = "reel_counter_live";
    private static final int NOTIF_ID = 1001;

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void rollover(SharedPreferences prefs) {
        int today = dayStamp();
        if (prefs.getInt(KEY_DATE, 0) != today) {
            prefs.edit().putInt(KEY_DATE, today).putInt(KEY_TODAY, 0).apply();
        }
    }

    /** Apply a delta to today's count (today never goes below 0) and total. */
    public static int apply(SharedPreferences prefs, int delta) {
        rollover(prefs);
        int today = Math.max(0, prefs.getInt(KEY_TODAY, 0) + delta);
        SharedPreferences.Editor e = prefs.edit().putInt(KEY_TODAY, today);
        if (delta > 0) {
            e.putInt(KEY_TOTAL, prefs.getInt(KEY_TOTAL, 0) + delta);
        }
        e.apply();
        return today;
    }

    public static void resetToday(SharedPreferences prefs) {
        prefs.edit().putInt(KEY_TODAY, 0).apply();
    }

    public static int dayStamp() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    public static void createChannel(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Reel counter", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    /** Post / refresh the ongoing notification with +1 and Reset actions. */
    public static void postNotification(Context ctx) {
        SharedPreferences prefs = prefs(ctx);
        if (!prefs.getBoolean(KEY_NOTIF, true)) {
            clearNotification(ctx);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                && ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }
        createChannel(ctx);
        rollover(prefs);
        int today = prefs.getInt(KEY_TODAY, 0);
        int goal = Math.max(1, prefs.getInt(KEY_GOAL, DEFAULT_GOAL));

        PendingIntent open = PendingIntent.getActivity(ctx, 0,
                new Intent(ctx, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent inc = PendingIntent.getBroadcast(ctx, 1,
                new Intent(ctx, CountReceiver.class).setAction(ACTION_INC),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent reset = PendingIntent.getBroadcast(ctx, 2,
                new Intent(ctx, CountReceiver.class).setAction(ACTION_RESET),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_reel)
                .setContentTitle("Reels today: " + today + " / " + goal)
                .setContentText("Tap +1 as you watch — no permissions needed")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(0, "+1 reel", inc)
                .addAction(0, "Reset", reset)
                .build();
        nm.notify(NOTIF_ID, n);
    }

    public static void clearNotification(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
    }
}
