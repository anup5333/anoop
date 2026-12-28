package com.reelcounter.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.provider.Settings;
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
 * Watches Instagram through the accessibility API and counts reels as the user
 * swipes through them. A debounced vertical-scroll inside the Instagram reels
 * player counts as one reel. The live count is shown in a draggable floating
 * overlay that sits on top of Instagram; tapping it opens Instagram.
 */
public class ReelCounterService extends AccessibilityService {

    public static final String PREFS = "reel_counter";
    public static final String KEY_COUNT = "count";
    public static final String KEY_REELS_ONLY = "reels_only";

    private static final String INSTAGRAM_PKG = "com.instagram.android";
    /** Minimum gap between two counted swipes; collapses a swipe's event burst. */
    private static final long DEBOUNCE_MS = 450L;

    private WindowManager windowManager;
    private View overlayView;
    private TextView overlayCount;
    private WindowManager.LayoutParams overlayParams;

    private SharedPreferences prefs;
    private long lastCountAt = 0L;
    private boolean inReels = false;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> {
                if (KEY_COUNT.equals(key)) {
                    renderCount();
                }
            };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        ensureOverlay();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null) {
            return;
        }
        if (!INSTAGRAM_PKG.contentEquals(event.getPackageName())) {
            return;
        }
        // The overlay may not exist yet if the permission was granted after the
        // service connected — create it lazily once we see Instagram.
        ensureOverlay();

        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            inReels = looksLikeReels();
        } else if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            handleScroll(event);
        }
    }

    private void handleScroll(AccessibilityEvent event) {
        boolean reelsOnly = prefs.getBoolean(KEY_REELS_ONLY, true);
        if (reelsOnly && !inReels) {
            // Re-check cheaply in case a window event was missed.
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
        int next = prefs.getInt(KEY_COUNT, 0) + 1;
        prefs.edit().putInt(KEY_COUNT, next).apply();
        renderCount();
    }

    /**
     * Best-effort check that the current Instagram screen is the reels player.
     * Instagram obfuscates its view ids, so this scans a bounded number of
     * visible nodes for reel-specific markers (resource ids / content
     * descriptions). When nothing matches it returns false and the user can
     * switch to the "count every swipe" mode instead.
     */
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
        if (overlayView != null || windowManager == null) {
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            return; // user hasn't granted the overlay permission yet
        }
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_counter, null);
        overlayCount = overlayView.findViewById(R.id.overlay_count);

        int type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        overlayParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.START;
        overlayParams.x = dp(12);
        overlayParams.y = dp(120);

        overlayView.setOnTouchListener(new DragTapListener());
        try {
            windowManager.addView(overlayView, overlayParams);
            renderCount();
        } catch (Exception e) {
            overlayView = null;
        }
    }

    private void renderCount() {
        if (overlayCount != null && prefs != null) {
            overlayCount.post(() ->
                    overlayCount.setText(String.valueOf(prefs.getInt(KEY_COUNT, 0))));
        }
    }

    private void removeOverlay() {
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception ignored) {
            }
            overlayView = null;
            overlayCount = null;
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    /** Drag the bubble around; a tap (no drag) opens Instagram. */
    private class DragTapListener implements View.OnTouchListener {
        private int startX, startY;
        private float touchX, touchY;
        private long downAt;
        private final int slop = ViewConfiguration.get(ReelCounterService.this).getScaledTouchSlop();

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    startX = overlayParams.x;
                    startY = overlayParams.y;
                    touchX = e.getRawX();
                    touchY = e.getRawY();
                    downAt = System.currentTimeMillis();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    overlayParams.x = startX + (int) (e.getRawX() - touchX);
                    overlayParams.y = startY + (int) (e.getRawY() - touchY);
                    windowManager.updateViewLayout(overlayView, overlayParams);
                    return true;
                case MotionEvent.ACTION_UP:
                    float moved = Math.abs(e.getRawX() - touchX) + Math.abs(e.getRawY() - touchY);
                    if (moved < slop && System.currentTimeMillis() - downAt < 400) {
                        openInstagram();
                    }
                    return true;
                default:
                    return false;
            }
        }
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
        // Required override; nothing to do.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        removeOverlay();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (prefs != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        }
        removeOverlay();
        super.onDestroy();
    }
}
