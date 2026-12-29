package com.reelcounter.app;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.AnimatorInflater;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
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
 * Control panel. Shows reels today (counted by the accessibility service)
 * against a daily goal, plus Instagram time / opens / week from Usage Access,
 * and fires a manga-style burst on taps and on each counted reel.
 */
public class MainActivity extends Activity {

    private static final int GOAL_STEP = 10;
    private static final int GOAL_MIN = 10;
    private static final int GOAL_MAX = 2000;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private static final String KEY_DISCLOSED = "disclosed_v3";
    private static final int REQ_NOTIFICATIONS = 42;

    private SharedPreferences prefs;
    private AnimeBurstView burst;

    private TextView todayBig, goalLabel, statTime, statOpens, statWeek, goalValue;
    private TextView accessibilityStatus, usageStatus, monitorStatus, overlayStatus;
    private Button accessibilityButton, usageButton, monitorButton, overlayButton;
    private ProgressBar goalProgress;

    private int lastReels = -1;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> renderStats();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(UsageMonitorService.PREFS, Context.MODE_PRIVATE);

        burst = findViewById(R.id.burst);
        loadOptionalHero();

        todayBig = findViewById(R.id.today_big);
        goalLabel = findViewById(R.id.goal_progress_label);
        goalProgress = findViewById(R.id.goal_progress);
        statTime = findViewById(R.id.stat_time);
        statOpens = findViewById(R.id.stat_opens);
        statWeek = findViewById(R.id.stat_week);
        goalValue = findViewById(R.id.goal_value);
        accessibilityStatus = findViewById(R.id.accessibility_status);
        usageStatus = findViewById(R.id.usage_status);
        monitorStatus = findViewById(R.id.monitor_status);
        overlayStatus = findViewById(R.id.overlay_status);
        accessibilityButton = findViewById(R.id.enable_accessibility);
        usageButton = findViewById(R.id.grant_usage);
        monitorButton = findViewById(R.id.toggle_monitor);
        overlayButton = findViewById(R.id.grant_overlay);

        accessibilityButton.setOnClickListener(v -> {
            burstAt(v);
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        });
        usageButton.setOnClickListener(v -> {
            burstAt(v);
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        });
        monitorButton.setOnClickListener(v -> {
            burstAt(v);
            toggleMonitoring();
        });
        overlayButton.setOnClickListener(v -> {
            burstAt(v);
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        });

        findViewById(R.id.open_instagram).setOnClickListener(this::openInstagram);
        findViewById(R.id.privacy).setOnClickListener(v -> showDisclosure(false));
        findViewById(R.id.goal_minus).setOnClickListener(v -> { burstAt(v); bumpGoal(-GOAL_STEP); });
        findViewById(R.id.goal_plus).setOnClickListener(v -> { burstAt(v); bumpGoal(GOAL_STEP); });
        todayBig.setOnClickListener(this::burstAt);

        Switch showBubble = findViewById(R.id.show_bubble);
        showBubble.setChecked(prefs.getBoolean(UsageMonitorService.KEY_SHOW_BUBBLE, true));
        showBubble.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(UsageMonitorService.KEY_SHOW_BUBBLE, checked).apply();
            if (checked && !Settings.canDrawOverlays(this)) {
                overlayButton.performClick();
            }
        });

        Switch reelsOnly = findViewById(R.id.reels_only);
        reelsOnly.setChecked(prefs.getBoolean(UsageMonitorService.KEY_REELS_ONLY, true));
        reelsOnly.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean(UsageMonitorService.KEY_REELS_ONLY, checked).apply());

        int[] buttons = {R.id.enable_accessibility, R.id.grant_usage, R.id.toggle_monitor,
                R.id.grant_overlay, R.id.open_instagram, R.id.privacy, R.id.goal_minus, R.id.goal_plus};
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

    private void loadOptionalHero() {
        // Hero art shown on each burst. Bundled asset is the OpenMoji "superhero"
        // (CC BY-SA 4.0). Referenced directly so release resource-optimization
        // can't rename it out of reach. Swap the file to use your own art.
        try {
            burst.setHero(BitmapFactory.decodeResource(getResources(), R.drawable.hero_pop));
            burst.setBoom(BitmapFactory.decodeResource(getResources(), R.drawable.boom_pop));
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        requestNotificationsIfNeeded();
        lastReels = -1;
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
            startForegroundService(new Intent(this, UsageMonitorService.class));
        }
        renderStatus();
    }

    private void bumpGoal(int delta) {
        int goal = prefs.getInt(UsageMonitorService.KEY_GOAL, UsageMonitorService.DEFAULT_GOAL);
        goal = Math.max(GOAL_MIN, Math.min(GOAL_MAX, goal + delta));
        prefs.edit().putInt(UsageMonitorService.KEY_GOAL, goal).apply();
        renderStats();
    }

    private void renderStats() {
        int reels = prefs.getInt(UsageMonitorService.KEY_REELS_TODAY, 0);
        long todayMs = prefs.getLong(UsageMonitorService.KEY_TODAY_MS, 0);
        int opens = prefs.getInt(UsageMonitorService.KEY_OPENS, 0);
        long weekMs = prefs.getLong(UsageMonitorService.KEY_WEEK_MS, 0);
        int goal = Math.max(1, prefs.getInt(UsageMonitorService.KEY_GOAL,
                UsageMonitorService.DEFAULT_GOAL));

        todayBig.setText(String.valueOf(reels));
        statTime.setText(formatMinutes(todayMs));
        statOpens.setText(String.valueOf(opens));
        statWeek.setText(formatMinutes(weekMs));
        goalValue.setText(String.valueOf(goal));
        goalLabel.setText(reels + " / " + goal + " goal");

        int pct = Math.min(100, Math.round(reels * 100f / goal));
        goalProgress.setProgress(pct);
        float ratio = reels / (float) goal;
        int color = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        goalProgress.setProgressTintList(ColorStateList.valueOf(color));

        if (lastReels >= 0 && reels != lastReels) {
            todayBig.animate().cancel();
            todayBig.setScaleX(1.3f);
            todayBig.setScaleY(1.3f);
            todayBig.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
            burstAt(todayBig);  // power-up burst on each new reel
        }
        lastReels = reels;
    }

    private String formatMinutes(long ms) {
        long min = ms / 60000;
        if (min < 60) {
            return min + "m";
        }
        return (min / 60) + "h " + (min % 60) + "m";
    }

    private void renderStatus() {
        boolean acc = isAccessibilityEnabled();
        accessibilityStatus.setText(acc ? "Reel counting: on ✓" : "Reel counting: off");
        accessibilityButton.setEnabled(!acc);
        accessibilityButton.setAlpha(acc ? 0.5f : 1f);

        boolean usage = UsageMonitorService.hasUsageAccess(this);
        usageStatus.setText(usage ? "Usage access: granted ✓" : "Usage access: needed (for time)");
        usageButton.setEnabled(!usage);
        usageButton.setAlpha(usage ? 0.5f : 1f);

        boolean running = prefs.getBoolean(UsageMonitorService.KEY_MONITORING, false);
        monitorStatus.setText(running ? "Live counter: on ✓" : "Live counter: off");
        monitorButton.setText(running ? "Stop live counter" : "3. Start live counter");

        boolean canOverlay = Settings.canDrawOverlays(this);
        overlayStatus.setText(canOverlay
                ? "Floating bubble: available ✓"
                : "Floating bubble: blocked — using notification instead");
        overlayButton.setEnabled(!canOverlay);
        overlayButton.setAlpha(canOverlay ? 0.5f : 1f);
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

    private void burstAt(View v) {
        if (burst == null || v == null) {
            return;
        }
        int[] b = new int[2];
        int[] t = new int[2];
        burst.getLocationOnScreen(b);
        v.getLocationOnScreen(t);
        burst.burst(t[0] - b[0] + v.getWidth() / 2f, t[1] - b[1] + v.getHeight() / 2f);
    }

    private void showDisclosure(boolean firstRun) {
        String msg = "Reel Counter has two parts:\n\n"
                + "• REELS — counted by the accessibility service, which watches only Instagram "
                + "to detect swipes. It never reads or sends what you view.\n"
                + "• TIME & OPENS — from Android's Usage Access API.\n\n"
                + "No internet permission: everything stays on this device. The accessibility "
                + "part is why your phone shows an extra warning — you can turn it off anytime.\n\n"
                + "Hero art: OpenMoji (openmoji.org), CC BY-SA 4.0.";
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

    private void openInstagram(View v) {
        burstAt(v);
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.instagram.android");
        if (launch != null) {
            startActivity(launch);
        } else {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://instagram.com")));
        }
    }
}
