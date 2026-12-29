package com.reelcounter.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Calendar;
import java.util.List;

/**
 * Counts individual reel swipes inside Instagram via the accessibility API and
 * writes them to shared preferences. It does not own any UI; the foreground
 * {@link UsageMonitorService} (started here) renders the overlay + notification
 * and reacts to the reel count changing.
 *
 * Counting is a debounced vertical-scroll heuristic — one settled swipe in the
 * Reels player ~= one reel.
 */
public class ReelCounterService extends AccessibilityService {

    private static final String INSTAGRAM_PKG = "com.instagram.android";
    private static final long DEBOUNCE_MS = 450L;

    private SharedPreferences prefs;
    private Vibrator vibrator;
    private long lastCountAt = 0L;
    private boolean inReels = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = getSharedPreferences(UsageMonitorService.PREFS, Context.MODE_PRIVATE);
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        rolloverIfNewDay();
        // Make sure the overlay + notification are live while counting.
        Intent i = new Intent(this, UsageMonitorService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getPackageName() == null
                || !INSTAGRAM_PKG.contentEquals(event.getPackageName())) {
            return;
        }
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            inReels = looksLikeReels();
        } else if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            handleScroll();
        }
    }

    private void handleScroll() {
        boolean reelsOnly = prefs.getBoolean(UsageMonitorService.KEY_REELS_ONLY, true);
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
        countOneReel();
    }

    private void countOneReel() {
        rolloverIfNewDay();
        prefs.edit()
                .putInt(UsageMonitorService.KEY_REELS_TOTAL,
                        prefs.getInt(UsageMonitorService.KEY_REELS_TOTAL, 0) + 1)
                .putInt(UsageMonitorService.KEY_REELS_TODAY,
                        prefs.getInt(UsageMonitorService.KEY_REELS_TODAY, 0) + 1)
                .apply();
        buzz();
    }

    private void rolloverIfNewDay() {
        int today = dayStamp();
        if (prefs.getInt(UsageMonitorService.KEY_REELS_DATE, 0) != today) {
            prefs.edit()
                    .putInt(UsageMonitorService.KEY_REELS_DATE, today)
                    .putInt(UsageMonitorService.KEY_REELS_TODAY, 0)
                    .apply();
        }
    }

    private int dayStamp() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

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

    private void buzz() {
        if (vibrator != null && vibrator.hasVibrator()) {
            vibrator.vibrate(VibrationEffect.createOneShot(16, VibrationEffect.DEFAULT_AMPLITUDE));
        }
    }

    @Override
    public void onInterrupt() {
    }
}
