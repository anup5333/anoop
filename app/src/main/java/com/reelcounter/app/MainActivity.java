package com.reelcounter.app;

import android.Manifest;
import android.animation.AnimatorInflater;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Control panel for Reel Counter. Guides the user through Usage access, starts
 * or stops the usage monitor, shows today's Instagram time against a daily
 * goal, plus opens-today and this-week totals. No accessibility, no internet.
 */
public class MainActivity extends Activity {

    private static final int GOAL_STEP = 15;
    private static final int GOAL_MIN = 5;
    private static final int GOAL_MAX = 600;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private static final String KEY_DISCLOSED = "disclosed_v2";
    private static final int REQ_NOTIFICATIONS = 42;

    private SharedPreferences prefs;

    private TextView todayBig, goalLabel, statOpens, statWeek, goalValue;
    private TextView usageStatus, monitorStatus, overlayStatus;
    private Button grantUsage, toggleMonitor, overlayButton;
    private ProgressBar goalProgress;

    private int lastMin = -1;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> renderStats();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(UsageMonitorService.PREFS, Context.MODE_PRIVATE);
        // Carry the daily goal over from the earlier reel-count edition, if present.
        if (!prefs.contains(UsageMonitorService.KEY_GOAL_MIN)) {
            prefs.edit().putInt(UsageMonitorService.KEY_GOAL_MIN,
                    UsageMonitorService.DEFAULT_GOAL_MIN).apply();
        }

        todayBig = findViewById(R.id.today_big);
        goalLabel = findViewById(R.id.goal_progress_label);
        goalProgress = findViewById(R.id.goal_progress);
        statOpens = findViewById(R.id.stat_opens);
        statWeek = findViewById(R.id.stat_week);
        goalValue = findViewById(R.id.goal_value);
        usageStatus = findViewById(R.id.usage_status);
        monitorStatus = findViewById(R.id.monitor_status);
        overlayStatus = findViewById(R.id.overlay_status);
        grantUsage = findViewById(R.id.grant_usage);
        toggleMonitor = findViewById(R.id.toggle_monitor);
        overlayButton = findViewById(R.id.grant_overlay);

        grantUsage.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));

        toggleMonitor.setOnClickListener(v -> toggleMonitoring());

        overlayButton.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));

        findViewById(R.id.open_instagram).setOnClickListener(v -> openInstagram());
        findViewById(R.id.privacy).setOnClickListener(v -> showDisclosure(false));

        findViewById(R.id.goal_minus).setOnClickListener(v -> bumpGoal(-GOAL_STEP));
        findViewById(R.id.goal_plus).setOnClickListener(v -> bumpGoal(GOAL_STEP));

        Switch showBubble = findViewById(R.id.show_bubble);
        showBubble.setChecked(prefs.getBoolean(UsageMonitorService.KEY_SHOW_BUBBLE, true));
        showBubble.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(UsageMonitorService.KEY_SHOW_BUBBLE, checked).apply();
            if (checked && !Settings.canDrawOverlays(this)) {
                overlayButton.performClick();
            }
        });

        int[] buttons = {R.id.grant_usage, R.id.toggle_monitor, R.id.grant_overlay,
                R.id.open_instagram, R.id.privacy, R.id.goal_minus, R.id.goal_plus};
        for (int id : buttons) {
            View v = findViewById(id);
            if (v != null) {
                v.setStateListAnimator(
                        AnimatorInflater.loadStateListAnimator(this, R.animator.press_scale));
            }
        }

        if (!prefs.getBoolean(KEY_DISCLOSED, false)) {
            showDisclosure(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        requestNotificationsIfNeeded();
        lastMin = -1;
        renderStats();
        renderStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
    }

    private void toggleMonitoring() {
        boolean running = prefs.getBoolean(UsageMonitorService.KEY_MONITORING, false);
        if (running) {
            startService(new Intent(this, UsageMonitorService.class)
                    .setAction(UsageMonitorService.ACTION_STOP));
        } else {
            if (!UsageMonitorService.hasUsageAccess(this)) {
                new AlertDialog.Builder(this)
                        .setTitle("Usage access needed")
                        .setMessage("Grant Usage access first so the app can read your "
                                + "Instagram usage time.")
                        .setPositiveButton("Open settings", (d, w) ->
                                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)))
                        .setNegativeButton("Cancel", null)
                        .show();
                return;
            }
            startMonitorService();
        }
        renderStatus();
    }

    private void startMonitorService() {
        // minSdk is 26, so startForegroundService is always available.
        startForegroundService(new Intent(this, UsageMonitorService.class));
    }

    private void bumpGoal(int delta) {
        int goal = prefs.getInt(UsageMonitorService.KEY_GOAL_MIN, UsageMonitorService.DEFAULT_GOAL_MIN);
        goal = Math.max(GOAL_MIN, Math.min(GOAL_MAX, goal + delta));
        prefs.edit().putInt(UsageMonitorService.KEY_GOAL_MIN, goal).apply();
        renderStats();
    }

    private void renderStats() {
        long todayMs = prefs.getLong(UsageMonitorService.KEY_TODAY_MS, 0);
        int opens = prefs.getInt(UsageMonitorService.KEY_OPENS, 0);
        long weekMs = prefs.getLong(UsageMonitorService.KEY_WEEK_MS, 0);
        int goal = Math.max(1, prefs.getInt(UsageMonitorService.KEY_GOAL_MIN,
                UsageMonitorService.DEFAULT_GOAL_MIN));
        int todayMin = (int) (todayMs / 60000);

        todayBig.setText(todayMin + "m");
        statOpens.setText(String.valueOf(opens));
        statWeek.setText(formatMinutes(weekMs));
        goalValue.setText(String.valueOf(goal));
        goalLabel.setText(todayMin + " / " + goal + "m goal");

        int pct = Math.min(100, Math.round(todayMin * 100f / goal));
        goalProgress.setProgress(pct);
        float ratio = todayMin / (float) goal;
        int color = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        goalProgress.setProgressTintList(ColorStateList.valueOf(color));

        if (lastMin >= 0 && todayMin != lastMin) {
            todayBig.animate().cancel();
            todayBig.setScaleX(1.12f);
            todayBig.setScaleY(1.12f);
            todayBig.animate().scaleX(1f).scaleY(1f).setDuration(200).start();
        }
        lastMin = todayMin;
    }

    private String formatMinutes(long ms) {
        long min = ms / 60000;
        if (min < 60) {
            return min + "m";
        }
        return (min / 60) + "h " + (min % 60) + "m";
    }

    private void renderStatus() {
        boolean usage = UsageMonitorService.hasUsageAccess(this);
        usageStatus.setText(usage ? "Usage access: granted ✓" : "Usage access: needed");
        grantUsage.setEnabled(!usage);
        grantUsage.setAlpha(usage ? 0.5f : 1f);

        boolean running = prefs.getBoolean(UsageMonitorService.KEY_MONITORING, false);
        monitorStatus.setText(running ? "Monitoring: on ✓" : "Monitoring: off");
        toggleMonitor.setText(running ? "Stop monitoring" : "2. Start monitoring");

        boolean canOverlay = Settings.canDrawOverlays(this);
        overlayStatus.setText(canOverlay
                ? "Floating bubble: available ✓"
                : "Floating bubble: blocked — using notification instead");
        overlayButton.setEnabled(!canOverlay);
        overlayButton.setAlpha(canOverlay ? 0.5f : 1f);
    }

    private void showDisclosure(boolean firstRun) {
        String msg = "Reel Counter measures how long you spend on Instagram and how often you "
                + "open it, using Android's official Usage Access API.\n\n"
                + "• It does NOT use the accessibility service and does NOT read what you view.\n"
                + "• It has NO internet permission — everything stays on this device.\n"
                + "• The floating bubble is optional; the live time also shows in a notification.\n\n"
                + "Note: usage stats can't see individual reels, so this tracks Instagram time, "
                + "not a per-reel count. Turn monitoring off anytime.";
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("How Reel Counter works")
                .setMessage(msg);
        if (firstRun) {
            b.setPositiveButton("I understand",
                    (d, w) -> prefs.edit().putBoolean(KEY_DISCLOSED, true).apply());
            b.setCancelable(false);
        } else {
            b.setPositiveButton("OK", null);
        }
        b.show();
    }

    private void requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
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
