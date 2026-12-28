package com.reelcounter.app;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.AnimatorInflater;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;

/**
 * Control panel for Reel Counter: guides the two-step permission setup, shows
 * today's count with a goal progress bar, all-time / time / session stats, and
 * lets the user tune the daily goal or reset everything.
 */
public class MainActivity extends Activity {

    private static final int GOAL_STEP = 10;
    private static final int GOAL_MIN = 10;
    private static final int GOAL_MAX = 2000;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private SharedPreferences prefs;

    private TextView todayBig;
    private TextView goalLabel;
    private ProgressBar goalProgress;
    private TextView statTotal;
    private TextView statTime;
    private TextView statSession;
    private TextView goalValue;
    private TextView overlayStatus;
    private TextView accessibilityStatus;
    private Button overlayButton;
    private Button accessibilityButton;

    private int lastToday = -1;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> renderStats();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(ReelCounterService.PREFS, Context.MODE_PRIVATE);

        todayBig = findViewById(R.id.today_big);
        goalLabel = findViewById(R.id.goal_progress_label);
        goalProgress = findViewById(R.id.goal_progress);
        statTotal = findViewById(R.id.stat_total);
        statTime = findViewById(R.id.stat_time);
        statSession = findViewById(R.id.stat_session);
        goalValue = findViewById(R.id.goal_value);
        overlayStatus = findViewById(R.id.overlay_status);
        accessibilityStatus = findViewById(R.id.accessibility_status);
        overlayButton = findViewById(R.id.grant_overlay);
        accessibilityButton = findViewById(R.id.enable_accessibility);

        overlayButton.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));

        accessibilityButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        findViewById(R.id.open_instagram).setOnClickListener(v -> openInstagram());

        findViewById(R.id.reset).setOnClickListener(v -> {
            prefs.edit()
                    .putInt(ReelCounterService.KEY_TOTAL, 0)
                    .putInt(ReelCounterService.KEY_TODAY, 0)
                    .putInt(ReelCounterService.KEY_SESSION, 0)
                    .putLong(ReelCounterService.KEY_WATCH_MS, 0)
                    .apply();
            renderStats();
        });

        findViewById(R.id.goal_minus).setOnClickListener(v -> bumpGoal(-GOAL_STEP));
        findViewById(R.id.goal_plus).setOnClickListener(v -> bumpGoal(GOAL_STEP));

        Switch reelsOnly = findViewById(R.id.reels_only);
        reelsOnly.setChecked(prefs.getBoolean(ReelCounterService.KEY_REELS_ONLY, true));
        reelsOnly.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean(ReelCounterService.KEY_REELS_ONLY, checked).apply());

        // Springy press feedback on every button.
        int[] buttons = {R.id.grant_overlay, R.id.enable_accessibility, R.id.open_instagram,
                R.id.reset, R.id.goal_minus, R.id.goal_plus};
        for (int id : buttons) {
            applyPressAnimation(findViewById(id));
        }
    }

    private void applyPressAnimation(View v) {
        if (v != null) {
            // A fresh instance per view — a StateListAnimator cannot be shared.
            v.setStateListAnimator(
                    AnimatorInflater.loadStateListAnimator(this, R.animator.press_scale));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        lastToday = -1;
        renderStats();
        renderStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
    }

    private void bumpGoal(int delta) {
        int goal = prefs.getInt(ReelCounterService.KEY_GOAL, ReelCounterService.DEFAULT_GOAL);
        goal = Math.max(GOAL_MIN, Math.min(GOAL_MAX, goal + delta));
        prefs.edit().putInt(ReelCounterService.KEY_GOAL, goal).apply();
        renderStats();
    }

    private void renderStats() {
        int today = prefs.getInt(ReelCounterService.KEY_TODAY, 0);
        int total = prefs.getInt(ReelCounterService.KEY_TOTAL, 0);
        int session = prefs.getInt(ReelCounterService.KEY_SESSION, 0);
        long watch = prefs.getLong(ReelCounterService.KEY_WATCH_MS, 0);
        int goal = Math.max(1, prefs.getInt(ReelCounterService.KEY_GOAL, ReelCounterService.DEFAULT_GOAL));

        todayBig.setText(String.valueOf(today));
        statTotal.setText(String.valueOf(total));
        statSession.setText(String.valueOf(session));
        statTime.setText(formatDuration(watch));
        goalValue.setText(String.valueOf(goal));
        goalLabel.setText(today + " / " + goal + " goal");

        int pct = Math.min(100, Math.round(today * 100f / goal));
        goalProgress.setProgress(pct);
        float ratio = today / (float) goal;
        int color = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        goalProgress.setProgressTintList(ColorStateList.valueOf(color));

        if (lastToday >= 0 && today != lastToday) {
            todayBig.animate().cancel();
            todayBig.setScaleX(1.18f);
            todayBig.setScaleY(1.18f);
            todayBig.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
        }
        lastToday = today;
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
        return (min / 60) + "h " + (min % 60) + "m";
    }

    private void renderStatus() {
        boolean canOverlay = Settings.canDrawOverlays(this);
        overlayStatus.setText(canOverlay ? "Overlay permission: granted ✓" : "Overlay permission: needed");
        overlayButton.setEnabled(!canOverlay);
        overlayButton.setAlpha(canOverlay ? 0.5f : 1f);

        boolean accOn = isAccessibilityEnabled();
        accessibilityStatus.setText(accOn ? "Accessibility service: on ✓" : "Accessibility service: off");
        accessibilityButton.setEnabled(!accOn);
        accessibilityButton.setAlpha(accOn ? 0.5f : 1f);
    }

    private boolean isAccessibilityEnabled() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (am != null) {
            List<AccessibilityServiceInfo> enabled =
                    am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            for (AccessibilityServiceInfo info : enabled) {
                if (info.getId() != null && info.getId().contains(ReelCounterService.class.getName())) {
                    return true;
                }
            }
        }
        String setting = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return !TextUtils.isEmpty(setting)
                && setting.contains(ReelCounterService.class.getName());
    }

    private void openInstagram() {
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.instagram.android");
        if (launch != null) {
            startActivity(launch);
        } else {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com")));
        }
    }
}
