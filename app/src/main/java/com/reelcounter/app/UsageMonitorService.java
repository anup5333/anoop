package com.reelcounter.app;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Calendar;
import java.util.List;

/**
 * Play-compliant replacement for the old accessibility counter.
 *
 * Instead of reading Instagram's screen, this foreground service polls Android's
 * official {@link UsageStatsManager} to measure how long you've used Instagram
 * today and how many times you've opened it, then shows that live in a
 * notification and (optionally) a floating overlay bubble. No accessibility
 * service, no screen scraping, no internet — all sanctioned APIs.
 */
public class UsageMonitorService extends Service {

    public static final String PREFS = "reel_counter";
    public static final String KEY_TODAY_MS = "ig_today_ms";
    public static final String KEY_OPENS = "ig_opens_today";
    public static final String KEY_WEEK_MS = "ig_week_ms";
    public static final String KEY_GOAL_MIN = "goal_min";
    public static final String KEY_SHOW_BUBBLE = "show_bubble";
    public static final String KEY_MONITORING = "monitoring";
    public static final int DEFAULT_GOAL_MIN = 60;

    // Reel-count keys (written by ReelCounterService accessibility service).
    public static final String KEY_REELS_TODAY = "today_count";
    public static final String KEY_REELS_TOTAL = "count";
    public static final String KEY_REELS_DATE = "today_date";
    public static final String KEY_GOAL = "daily_goal";      // reels/day
    public static final String KEY_REELS_ONLY = "reels_only";
    public static final int DEFAULT_GOAL = 100;

    public static final String INSTAGRAM_PKG = "com.instagram.android";
    public static final String ACTION_STOP = "com.reelcounter.app.STOP";

    private static final String CHANNEL_ID = "reel_counter_live";
    private static final int NOTIF_ID = 1001;
    private static final long POLL_MS = 3000L;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private UsageStatsManager usm;
    private WindowManager windowManager;
    private Vibrator vibrator;

    private View overlayView;
    private TextView overlayLabel;
    private TextView overlayCount;
    private TextView overlayTime;
    private WindowManager.LayoutParams overlayParams;
    private boolean minimized = false;
    private boolean igForeground = false;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            poll();
            handler.postDelayed(this, POLL_MS);
        }
    };

    /** Whether the user has granted "Usage access" to this app. */
    public static boolean hasUsageAccess(Context ctx) {
        AppOpsManager ops = (AppOpsManager) ctx.getSystemService(APP_OPS_SERVICE);
        if (ops == null) {
            return false;
        }
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), ctx.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> {
                // React instantly when the accessibility service increments reels,
                // or when the goal / bubble toggle changes.
                if (KEY_REELS_TODAY.equals(key) || KEY_GOAL.equals(key)
                        || KEY_SHOW_BUBBLE.equals(key)) {
                    boolean bump = KEY_REELS_TODAY.equals(key);
                    refresh(bump);
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        usm = (UsageStatsManager) getSystemService(USAGE_STATS_SERVICE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        createChannel();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
    }

    /** Re-render overlay + notification from the latest stored stats. */
    private void refresh(boolean bump) {
        long todayMs = prefs.getLong(KEY_TODAY_MS, 0);
        int opens = prefs.getInt(KEY_OPENS, 0);
        updateNotification(todayMs, opens);
        updateOverlay(todayMs, opens, bump);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopMonitoring();
            return START_NOT_STICKY;
        }
        startForegroundSafely();
        prefs.edit().putBoolean(KEY_MONITORING, true).apply();
        handler.removeCallbacks(poller);
        handler.post(poller);
        return START_STICKY;
    }

    private void startForegroundSafely() {
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }

    private void stopMonitoring() {
        prefs.edit().putBoolean(KEY_MONITORING, false).apply();
        handler.removeCallbacks(poller);
        removeOverlay();
        stopForeground(true);
        stopSelf();
    }

    // ---- Polling / usage ---------------------------------------------------

    private void poll() {
        if (usm == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long dayStart = startOfToday();

        long todayMs = 0;
        int opens = 0;
        long lastResume = -1;
        boolean fg = false;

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
            } else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                if (lastResume >= 0) {
                    todayMs += e.getTimeStamp() - lastResume;
                    lastResume = -1;
                }
            }
        }
        if (lastResume >= 0) {
            todayMs += now - lastResume;
            fg = true;
        }
        igForeground = fg;

        long weekMs = weekForegroundMs(now);

        prefs.edit()
                .putLong(KEY_TODAY_MS, todayMs)
                .putInt(KEY_OPENS, opens)
                .putLong(KEY_WEEK_MS, weekMs)
                .apply();

        updateNotification(todayMs, opens);
        updateOverlay(todayMs, opens, false);
    }

    private long weekForegroundMs(long now) {
        long weekAgo = now - 7L * 24 * 60 * 60 * 1000;
        List<UsageStats> stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, weekAgo, now);
        long total = 0;
        if (stats != null) {
            for (UsageStats s : stats) {
                if (INSTAGRAM_PKG.equals(s.getPackageName())) {
                    total += s.getTotalTimeInForeground();
                }
            }
        }
        return total;
    }

    private long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    // ---- Notification ------------------------------------------------------

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Live Instagram usage", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        return notificationFor(prefs.getLong(KEY_TODAY_MS, 0), prefs.getInt(KEY_OPENS, 0));
    }

    private void updateNotification(long todayMs, int opens) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, notificationFor(todayMs, opens));
        }
    }

    private Notification notificationFor(long todayMs, int opens) {
        int reels = prefs.getInt(KEY_REELS_TODAY, 0);
        int goal = Math.max(1, prefs.getInt(KEY_GOAL, DEFAULT_GOAL));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, UsageMonitorService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_reel)
                .setContentTitle("Reels today: " + reels + " / " + goal)
                .setContentText(minutes(todayMs) + "m on Instagram · " + opens + " opens")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addAction(0, "Stop", stop)
                .build();
    }

    private int minutes(long ms) {
        return (int) (ms / 60000);
    }

    // ---- Overlay -----------------------------------------------------------

    private void updateOverlay(long todayMs, int opens, boolean bump) {
        // Show the bubble whenever reels have been counted today, or while
        // Instagram is in the foreground.
        int reels = prefs.getInt(KEY_REELS_TODAY, 0);
        boolean wantBubble = prefs.getBoolean(KEY_SHOW_BUBBLE, true)
                && Settings.canDrawOverlays(this)
                && (igForeground || reels > 0);
        if (!wantBubble) {
            if (overlayView != null) {
                overlayView.setVisibility(View.GONE);
            }
            return;
        }
        ensureOverlay();
        if (overlayView == null) {
            return;
        }
        int goal = Math.max(1, prefs.getInt(KEY_GOAL, DEFAULT_GOAL));
        int min = minutes(todayMs);
        overlayView.setVisibility(View.VISIBLE);
        overlayView.post(() -> {
            overlayCount.setText(String.valueOf(reels));
            overlayTime.setText(min + "m · " + opens + " opens");
            applyBubbleColor(reels, goal);
            if (bump) {
                overlayCount.animate().cancel();
                overlayCount.setScaleX(1.4f);
                overlayCount.setScaleY(1.4f);
                overlayCount.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
                buzz(14);
            }
        });
    }

    private void ensureOverlay() {
        if (overlayView != null || windowManager == null || !Settings.canDrawOverlays(this)) {
            return;
        }
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_counter, null);
        overlayLabel = overlayView.findViewById(R.id.overlay_label);
        overlayCount = overlayView.findViewById(R.id.overlay_count);
        overlayTime = overlayView.findViewById(R.id.overlay_time);
        overlayLabel.setText("REELS");

        overlayParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        overlayParams.x = dp(12);
        overlayParams.y = dp(140);
        overlayView.setOnTouchListener(new GestureListener());
        try {
            windowManager.addView(overlayView, overlayParams);
        } catch (Exception ex) {
            overlayView = null;
        }
    }

    private void applyBubbleColor(int min, int goal) {
        float ratio = min / (float) goal;
        int base = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor((0xE6 << 24) | (base & 0x00FFFFFF));
        bg.setCornerRadius(dp(minimized ? 48 : 22));
        bg.setStroke(dp(1), 0x66FFFFFF);
        overlayView.setBackground(bg);
    }

    private void setMinimized(boolean mini) {
        minimized = mini;
        if (overlayView == null) {
            return;
        }
        overlayLabel.setVisibility(mini ? View.GONE : View.VISIBLE);
        overlayTime.setVisibility(mini ? View.GONE : View.VISIBLE);
        overlayCount.setTextSize(mini ? 15f : 28f);
        overlayView.animate().cancel();
        overlayView.setScaleX(0.85f);
        overlayView.setScaleY(0.85f);
        overlayView.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
    }

    private void removeOverlay() {
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception ignored) {
            }
        }
        overlayView = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void buzz(long ms) {
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    private void openInstagram() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(INSTAGRAM_PKG);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        }
    }

    /** Drag + edge-snap, tap to open Instagram, long-press to minimise. */
    private class GestureListener implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(UsageMonitorService.this).getScaledTouchSlop();
        private int initialX, initialY;
        private float startRawX, startRawY;
        private boolean moved, longConsumed;
        private Runnable longPress;

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    initialX = overlayParams.x;
                    initialY = overlayParams.y;
                    startRawX = e.getRawX();
                    startRawY = e.getRawY();
                    moved = false;
                    longConsumed = false;
                    overlayView.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start();
                    longPress = () -> {
                        if (!moved) {
                            longConsumed = true;
                            setMinimized(!minimized);
                            buzz(28);
                        }
                    };
                    handler.postDelayed(longPress, 480L);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - startRawX;
                    float dy = e.getRawY() - startRawY;
                    if (!moved && Math.hypot(dx, dy) > slop) {
                        moved = true;
                        handler.removeCallbacks(longPress);
                    }
                    if (moved && !longConsumed) {
                        overlayParams.x = initialX + (int) dx;
                        overlayParams.y = Math.max(0, initialY + (int) dy);
                        safeUpdate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPress);
                    overlayView.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    if (longConsumed) {
                        return true;
                    }
                    if (moved) {
                        snapToEdge();
                    } else {
                        openInstagram();
                    }
                    return true;
                default:
                    return false;
            }
        }
    }

    private void safeUpdate() {
        try {
            windowManager.updateViewLayout(overlayView, overlayParams);
        } catch (Exception ignored) {
        }
    }

    private void snapToEdge() {
        if (overlayView == null) {
            return;
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int width = overlayView.getWidth();
        int target = (overlayParams.x + width / 2 < dm.widthPixels / 2)
                ? 0 : dm.widthPixels - width;
        android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofInt(overlayParams.x, target);
        anim.setDuration(240);
        anim.addUpdateListener(a -> {
            overlayParams.x = (int) a.getAnimatedValue();
            safeUpdate();
        });
        anim.start();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(poller);
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
