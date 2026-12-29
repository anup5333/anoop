package com.reelcounter.app;

import android.accessibilityservice.AccessibilityService;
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

import java.util.List;

/**
 * The whole engine. While enabled it:
 *   - counts reel swipes in Instagram (debounced scroll),
 *   - shows the live count in an ongoing notification,
 *   - draws the optional floating bubble,
 *   - and pulls Instagram time/opens from {@link Usage} (if Usage access given).
 *
 * It is fully self-contained — no foreground service is started (that background
 * start is disallowed on Android 12+ and was the earlier failure).
 */
public class ReelCounterService extends AccessibilityService {

    private static final long DEBOUNCE_MS = 420L;
    private static final long POLL_MS = 4000L;
    private static final long DOUBLE_TAP_MS = 280L;
    private static final long LONG_PRESS_MS = 480L;
    private static final String CHANNEL_ID = "reel_counter_live";
    private static final int NOTIF_ID = 1001;
    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private SharedPreferences prefs;
    private Vibrator vibrator;
    private WindowManager windowManager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private View overlayView;
    private TextView overlayLabel, overlayCount, overlayTime;
    private WindowManager.LayoutParams overlayParams;
    private boolean minimized = false;

    private long lastCountAt = 0L;
    private boolean inReels = false;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            Usage.refresh(ReelCounterService.this, prefs);
            render(false);
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = getSharedPreferences(Usage.PREFS, Context.MODE_PRIVATE);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        rolloverIfNewDay();
        createChannel();
        ensureOverlay();
        render(false);
        handler.removeCallbacks(poller);
        handler.postDelayed(poller, POLL_MS);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null
                || !Usage.INSTAGRAM_PKG.contentEquals(event.getPackageName())) {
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
        // Default is to count every vertical swipe in Instagram; the "reels only"
        // toggle narrows it to the Reels player when detection works.
        if (prefs.getBoolean(Usage.KEY_REELS_ONLY, false) && !inReels) {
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
        rolloverIfNewDay();
        prefs.edit()
                .putInt(Usage.KEY_REELS_TOTAL, prefs.getInt(Usage.KEY_REELS_TOTAL, 0) + 1)
                .putInt(Usage.KEY_REELS_TODAY, prefs.getInt(Usage.KEY_REELS_TODAY, 0) + 1)
                .apply();
        render(true);
        buzz(14);
    }

    private void rolloverIfNewDay() {
        int today = Usage.dayStamp();
        if (prefs.getInt(Usage.KEY_REELS_DATE, 0) != today) {
            prefs.edit().putInt(Usage.KEY_REELS_DATE, today)
                    .putInt(Usage.KEY_REELS_TODAY, 0).apply();
        }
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
                        root.findAccessibilityNodeInfosByViewId(Usage.INSTAGRAM_PKG + ":id/" + marker);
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

    // ---- UI: notification + overlay ----------------------------------------

    private void render(boolean bump) {
        if (prefs == null) {
            return;
        }
        int reels = prefs.getInt(Usage.KEY_REELS_TODAY, 0);
        int goal = Math.max(1, prefs.getInt(Usage.KEY_GOAL, Usage.DEFAULT_GOAL));
        long todayMs = prefs.getLong(Usage.KEY_TODAY_MS, 0);
        int opens = prefs.getInt(Usage.KEY_OPENS, 0);
        updateNotification(reels, goal, todayMs, opens);
        updateOverlay(reels, goal, todayMs, opens, bump);
    }

    private void createChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Live reel count", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
    }

    private void updateNotification(int reels, int goal, long todayMs, int opens) {
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_reel)
                .setContentTitle("Reels today: " + reels + " / " + goal)
                .setContentText((todayMs / 60000) + "m on Instagram · " + opens + " opens")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .build();
        nm.notify(NOTIF_ID, n);
    }

    private void ensureOverlay() {
        if (overlayView != null || windowManager == null || prefs == null) {
            return;
        }
        if (!prefs.getBoolean(Usage.KEY_SHOW_BUBBLE, true) || !Settings.canDrawOverlays(this)) {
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
            overlayView.setAlpha(0f);
            overlayView.animate().alpha(1f).setDuration(200).start();
        } catch (Exception ex) {
            overlayView = null;
        }
    }

    private void updateOverlay(int reels, int goal, long todayMs, int opens, boolean bump) {
        if (!prefs.getBoolean(Usage.KEY_SHOW_BUBBLE, true)) {
            removeOverlay();
            return;
        }
        ensureOverlay();
        if (overlayView == null) {
            return;
        }
        overlayView.post(() -> {
            overlayCount.setText(String.valueOf(reels));
            overlayTime.setText((todayMs / 60000) + "m · " + opens + " opens");
            applyBubbleColor(reels, goal);
            if (bump) {
                overlayCount.animate().cancel();
                overlayCount.setScaleX(1.4f);
                overlayCount.setScaleY(1.4f);
                overlayCount.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
            }
        });
    }

    private void applyBubbleColor(int value, int goal) {
        float ratio = value / (float) goal;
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
        render(false);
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buzz(long ms) {
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    // ---- Overlay gestures --------------------------------------------------

    private class GestureListener implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(ReelCounterService.this).getScaledTouchSlop();
        private int initialX, initialY;
        private float startRawX, startRawY;
        private boolean moved, longConsumed;
        private long lastUpAt;
        private Runnable longPress, singleTap;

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
                        resetToday();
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
        android.animation.ValueAnimator anim =
                android.animation.ValueAnimator.ofInt(overlayParams.x, target);
        anim.setDuration(240);
        anim.addUpdateListener(a -> {
            overlayParams.x = (int) a.getAnimatedValue();
            safeUpdate();
        });
        anim.start();
    }

    private void resetToday() {
        prefs.edit().putInt(Usage.KEY_REELS_TODAY, 0).apply();
        render(true);
        buzz(40);
    }

    private void openInstagram() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(Usage.INSTAGRAM_PKG);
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
        handler.removeCallbacksAndMessages(null);
        removeOverlay();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
        return super.onUnbind(intent);
    }
}
