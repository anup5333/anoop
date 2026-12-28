package com.reelcounter.app;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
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
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.List;

/**
 * Watches Instagram through the accessibility API and counts reels as the user
 * swipes through them, tracking today's count, an all-time total, and the
 * approximate time spent. The live count floats in a draggable, edge-snapping
 * overlay whose colour shifts from blue to amber to red as the daily goal is
 * approached and passed.
 *
 * Overlay gestures:
 *   tap          -> open Instagram
 *   double tap   -> reset today's count
 *   long press   -> minimise to a dot / restore
 *   drag         -> move; snaps to the nearest screen edge on release
 */
public class ReelCounterService extends AccessibilityService {

    public static final String PREFS = "reel_counter";
    public static final String KEY_TOTAL = "count";
    public static final String KEY_TODAY = "today_count";
    public static final String KEY_TODAY_DATE = "today_date";
    public static final String KEY_WATCH_MS = "watch_ms_today";
    public static final String KEY_SESSION = "session_count";
    public static final String KEY_GOAL = "daily_goal";
    public static final String KEY_REELS_ONLY = "reels_only";
    public static final String KEY_SHOW_BUBBLE = "show_bubble";
    public static final int DEFAULT_GOAL = 100;

    private static final String CHANNEL_ID = "reel_counter_live";
    private static final int NOTIF_ID = 1001;

    private static final String INSTAGRAM_PKG = "com.instagram.android";
    private static final long DEBOUNCE_MS = 450L;
    private static final long ACTIVE_GAP_MS = 15_000L;
    private static final long DOUBLE_TAP_MS = 280L;
    private static final long LONG_PRESS_MS = 480L;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private WindowManager windowManager;
    private View overlayView;
    private TextView overlayLabel;
    private TextView overlayCount;
    private TextView overlayTime;
    private WindowManager.LayoutParams overlayParams;

    private SharedPreferences prefs;
    private Vibrator vibrator;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private long lastCountAt = 0L;
    private long lastReelAt = 0L;
    private boolean inReels = false;
    private boolean minimized = false;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> {
                if (KEY_TODAY.equals(key) || KEY_WATCH_MS.equals(key) || KEY_GOAL.equals(key)) {
                    refreshUi(false);
                } else if (KEY_SHOW_BUBBLE.equals(key)) {
                    if (prefs.getBoolean(KEY_SHOW_BUBBLE, true)) {
                        ensureOverlay();
                    } else {
                        removeOverlay();
                    }
                }
            };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        prefs.edit().putInt(KEY_SESSION, 0).apply();
        rolloverIfNewDay();
        createChannel();
        ensureOverlay();
        updateNotification();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) {
            return;
        }
        if (!INSTAGRAM_PKG.contentEquals(event.getPackageName())) {
            return;
        }
        ensureOverlay();

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            inReels = looksLikeReels();
        } else if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            handleScroll();
        }
    }

    private void handleScroll() {
        boolean reelsOnly = prefs.getBoolean(KEY_REELS_ONLY, true);
        if (reelsOnly && !inReels) {
            inReels = looksLikeReels();
            if (!inReels) {
                return;
            }
        }
        long now = System.currentTimeMillis();
        if (now - lastCountAt < DEBOUNCE_MS) {
            return;
        }
        lastCountAt = now;
        countOneReel(now);
    }

    private void countOneReel(long now) {
        rolloverIfNewDay();
        SharedPreferences.Editor e = prefs.edit();
        e.putInt(KEY_TOTAL, prefs.getInt(KEY_TOTAL, 0) + 1);
        e.putInt(KEY_TODAY, prefs.getInt(KEY_TODAY, 0) + 1);
        e.putInt(KEY_SESSION, prefs.getInt(KEY_SESSION, 0) + 1);
        if (lastReelAt > 0 && now - lastReelAt < ACTIVE_GAP_MS) {
            e.putLong(KEY_WATCH_MS, prefs.getLong(KEY_WATCH_MS, 0) + (now - lastReelAt));
        }
        e.apply();
        lastReelAt = now;
        refreshUi(true);
        tick();
    }

    private void refreshUi(boolean bump) {
        renderOverlay(bump);
        updateNotification();
    }

    private void rolloverIfNewDay() {
        int today = dayStamp();
        if (prefs.getInt(KEY_TODAY_DATE, 0) != today) {
            prefs.edit()
                    .putInt(KEY_TODAY_DATE, today)
                    .putInt(KEY_TODAY, 0)
                    .putLong(KEY_WATCH_MS, 0)
                    .apply();
        }
    }

    private int dayStamp() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    // ---- Reels detection ---------------------------------------------------

    private boolean looksLikeReels() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            String[] markers = {"clips_viewer", "reel", "clips", "audio_page"};
            for (String marker : markers) {
                List<AccessibilityNodeInfo> byId =
                        root.findAccessibilityNodeInfosByViewId(INSTAGRAM_PKG + ":id/" + marker);
                if (byId != null && !byId.isEmpty()) {
                    recycle(byId);
                    return true;
                }
            }
            return scanForReelText(root, 0);
        } finally {
            root.recycle();
        }
    }

    private boolean scanForReelText(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 12) {
            return false;
        }
        CharSequence desc = node.getContentDescription();
        if (desc != null) {
            String d = desc.toString().toLowerCase();
            if (d.contains("reel") || d.contains("audio page") || d.contains("original audio")) {
                return true;
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                boolean found = scanForReelText(child, depth + 1);
                child.recycle();
                if (found) {
                    return true;
                }
            }
        }
        return false;
    }

    private void recycle(List<AccessibilityNodeInfo> nodes) {
        for (AccessibilityNodeInfo n : nodes) {
            if (n != null) {
                n.recycle();
            }
        }
    }

    // ---- Overlay -----------------------------------------------------------

    private void ensureOverlay() {
        if (overlayView != null || windowManager == null || prefs == null) {
            return;
        }
        // The bubble is optional. If the user disabled it, or the OS won't grant
        // the overlay permission, we skip it — the count still shows in the
        // notification.
        if (!prefs.getBoolean(KEY_SHOW_BUBBLE, true) || !Settings.canDrawOverlays(this)) {
            return;
        }
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_counter, null);
        overlayLabel = overlayView.findViewById(R.id.overlay_label);
        overlayCount = overlayView.findViewById(R.id.overlay_count);
        overlayTime = overlayView.findViewById(R.id.overlay_time);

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
            overlayView.setAlpha(0f);
            overlayView.animate().alpha(1f).setDuration(220).start();
            renderOverlay(false);
        } catch (Exception e) {
            overlayView = null;
        }
    }

    private void renderOverlay(boolean bump) {
        if (overlayView == null || prefs == null) {
            return;
        }
        final int today = prefs.getInt(KEY_TODAY, 0);
        final int goal = Math.max(1, prefs.getInt(KEY_GOAL, DEFAULT_GOAL));
        final long watchMs = prefs.getLong(KEY_WATCH_MS, 0);

        overlayView.post(() -> {
            overlayCount.setText(String.valueOf(today));
            overlayTime.setText(formatDuration(watchMs));
            applyBubbleColor(today, goal);
            if (bump) {
                overlayCount.animate().cancel();
                overlayCount.setScaleX(1.35f);
                overlayCount.setScaleY(1.35f);
                overlayCount.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
            }
        });
    }

    private void applyBubbleColor(int today, int goal) {
        float ratio = today / (float) goal;
        int base = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        int fill = (0xE6 << 24) | (base & 0x00FFFFFF);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(minimized ? 48 : 22));
        bg.setStroke(dp(1), 0x66FFFFFF);
        overlayView.setBackground(bg);
    }

    private String formatDuration(long ms) {
        long sec = ms / 1000;
        if (sec < 60) {
            return sec + "s";
        }
        long min = sec / 60;
        if (min < 60) {
            return min + "m";
        }
        return (min / 60) + "h" + (min % 60) + "m";
    }

    private void setMinimized(boolean mini) {
        minimized = mini;
        if (overlayView == null) {
            return;
        }
        overlayLabel.setVisibility(mini ? View.GONE : View.VISIBLE);
        overlayTime.setVisibility(mini ? View.GONE : View.VISIBLE);
        overlayCount.setTextSize(mini ? 15f : 28f);
        renderOverlay(false);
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
        overlayCount = null;
        overlayLabel = null;
        overlayTime = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---- Notification (overlay-free live counter) --------------------------

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "Live reel count", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shows today's reel count while you browse Instagram.");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private void updateNotification() {
        if (prefs == null) {
            return;
        }
        // POST_NOTIFICATIONS is a runtime permission on Android 13+.
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        int today = prefs.getInt(KEY_TODAY, 0);
        int goal = Math.max(1, prefs.getInt(KEY_GOAL, DEFAULT_GOAL));
        long watch = prefs.getLong(KEY_WATCH_MS, 0);

        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_reel)
                .setContentTitle("Reels today: " + today + " / " + goal)
                .setContentText(formatDuration(watch) + " watched · tap to open Reel Counter")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .build();
        nm.notify(NOTIF_ID, n);
    }

    private void clearNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
    }

    private void tick() {
        buzz(16);
    }

    private void buzz(long ms) {
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    // ---- Gestures ----------------------------------------------------------

    private class GestureListener implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(ReelCounterService.this).getScaledTouchSlop();
        private int initialX, initialY;
        private float startRawX, startRawY;
        private boolean moved;
        private boolean longConsumed;
        private long lastUpAt;
        private Runnable longPress;
        private Runnable singleTap;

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
                    handler.postDelayed(longPress, LONG_PRESS_MS);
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
                        return true;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastUpAt < DOUBLE_TAP_MS) {
                        if (singleTap != null) {
                            handler.removeCallbacks(singleTap);
                        }
                        lastUpAt = 0;
                        onDoubleTap();
                    } else {
                        lastUpAt = now;
                        singleTap = ReelCounterService.this::openInstagram;
                        handler.postDelayed(singleTap, DOUBLE_TAP_MS);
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
        int maxY = Math.max(0, dm.heightPixels - overlayView.getHeight());
        overlayParams.y = Math.min(overlayParams.y, maxY);
        ValueAnimator anim = ValueAnimator.ofInt(overlayParams.x, target);
        anim.setDuration(240);
        anim.addUpdateListener(a -> {
            overlayParams.x = (int) a.getAnimatedValue();
            safeUpdate();
        });
        anim.start();
    }

    private void onDoubleTap() {
        prefs.edit()
                .putInt(KEY_TODAY, 0)
                .putInt(KEY_SESSION, 0)
                .putLong(KEY_WATCH_MS, 0)
                .apply();
        lastReelAt = 0;
        refreshUi(true);
        buzz(40);
        Toast.makeText(this, "Today's reels reset", Toast.LENGTH_SHORT).show();
    }

    private void openInstagram() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(INSTAGRAM_PKG);
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        teardown();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        teardown();
        super.onDestroy();
    }

    private void teardown() {
        handler.removeCallbacksAndMessages(null);
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        removeOverlay();
        clearNotification();
    }
}
