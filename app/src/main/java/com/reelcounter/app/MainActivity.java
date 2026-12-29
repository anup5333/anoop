package com.reelcounter.app;

import android.Manifest;
import android.animation.AnimatorInflater;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Wall-free manual reel counter: tap +1 (with a manga burst), track today's
 * count against a goal, and optionally keep a notification with a +1 button so
 * you can count from the shade while watching Instagram. No restricted
 * permissions at all.
 */
public class MainActivity extends Activity {

    private static final int GOAL_STEP = 10;
    private static final int GOAL_MIN = 10;
    private static final int GOAL_MAX = 2000;

    private static final int COLOR_OK = 0xFF2E7DF6;
    private static final int COLOR_WARN = 0xFFF5A623;
    private static final int COLOR_OVER = 0xFFE64A4A;

    private static final String KEY_DISCLOSED = "disclosed_v5";
    private static final int REQ_NOTIFICATIONS = 42;

    private SharedPreferences prefs;
    private AnimeBurstView burst;
    private TextView todayBig, goalLabel, goalValue, totalLabel;
    private ProgressBar goalProgress;

    private int lastToday = -1;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> renderStats();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = Counts.prefs(this);
        Counts.createChannel(this);

        burst = findViewById(R.id.burst);
        try {
            burst.setHero(BitmapFactory.decodeResource(getResources(), R.drawable.hero_pop));
            burst.setBoom(BitmapFactory.decodeResource(getResources(), R.drawable.boom_pop));
        } catch (Exception ignored) {
        }

        todayBig = findViewById(R.id.today_big);
        goalLabel = findViewById(R.id.goal_progress_label);
        goalValue = findViewById(R.id.goal_value);
        totalLabel = findViewById(R.id.total_label);
        goalProgress = findViewById(R.id.goal_progress);

        findViewById(R.id.plus_one).setOnClickListener(v -> {
            Counts.apply(prefs, 1);
            burstAt(todayBig);
            Counts.postNotification(this);
            renderStats();
        });
        findViewById(R.id.minus_one).setOnClickListener(v -> {
            Counts.apply(prefs, -1);
            Counts.postNotification(this);
            renderStats();
        });
        findViewById(R.id.reset).setOnClickListener(v -> {
            Counts.resetToday(prefs);
            Counts.postNotification(this);
            renderStats();
        });
        findViewById(R.id.goal_minus).setOnClickListener(v -> { burstAt(v); bumpGoal(-GOAL_STEP); });
        findViewById(R.id.goal_plus).setOnClickListener(v -> { burstAt(v); bumpGoal(GOAL_STEP); });
        todayBig.setOnClickListener(this::burstAt);
        findViewById(R.id.open_instagram).setOnClickListener(this::openInstagram);
        findViewById(R.id.privacy).setOnClickListener(v -> showAbout());

        Switch liveNotif = findViewById(R.id.live_notif);
        liveNotif.setChecked(prefs.getBoolean(Counts.KEY_NOTIF, true));
        liveNotif.setOnCheckedChangeListener((b, checked) -> {
            prefs.edit().putBoolean(Counts.KEY_NOTIF, checked).apply();
            if (checked) {
                requestNotificationsIfNeeded();
                Counts.postNotification(this);
            } else {
                Counts.clearNotification(this);
            }
        });

        int[] buttons = {R.id.plus_one, R.id.minus_one, R.id.reset, R.id.goal_minus,
                R.id.goal_plus, R.id.open_instagram, R.id.privacy};
        for (int id : buttons) {
            View v = findViewById(id);
            if (v != null) {
                v.setStateListAnimator(
                        AnimatorInflater.loadStateListAnimator(this, R.animator.press_scale));
            }
        }

        if (!prefs.getBoolean(KEY_DISCLOSED, false)) {
            showAbout();
            prefs.edit().putBoolean(KEY_DISCLOSED, true).apply();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        requestNotificationsIfNeeded();
        Counts.postNotification(this);
        lastToday = -1;
        renderStats();
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
    }

    private void bumpGoal(int delta) {
        int goal = prefs.getInt(Counts.KEY_GOAL, Counts.DEFAULT_GOAL);
        goal = Math.max(GOAL_MIN, Math.min(GOAL_MAX, goal + delta));
        prefs.edit().putInt(Counts.KEY_GOAL, goal).apply();
        Counts.postNotification(this);
        renderStats();
    }

    private void renderStats() {
        Counts.rollover(prefs);
        int today = prefs.getInt(Counts.KEY_TODAY, 0);
        int total = prefs.getInt(Counts.KEY_TOTAL, 0);
        int goal = Math.max(1, prefs.getInt(Counts.KEY_GOAL, Counts.DEFAULT_GOAL));

        todayBig.setText(String.valueOf(today));
        goalValue.setText(String.valueOf(goal));
        totalLabel.setText(total + " all-time");
        goalLabel.setText(today + " / " + goal + " goal");

        int pct = Math.min(100, Math.round(today * 100f / goal));
        goalProgress.setProgress(pct);
        float ratio = today / (float) goal;
        int color = ratio >= 1f ? COLOR_OVER : (ratio >= 0.5f ? COLOR_WARN : COLOR_OK);
        goalProgress.setProgressTintList(ColorStateList.valueOf(color));

        if (lastToday >= 0 && today != lastToday) {
            todayBig.animate().cancel();
            todayBig.setScaleX(1.3f);
            todayBig.setScaleY(1.3f);
            todayBig.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
        }
        lastToday = today;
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

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle("About Reel Counter")
                .setMessage("A manual reel counter that works with no restricted permissions "
                        + "(no accessibility, usage access, overlay or internet) — so it runs on "
                        + "any phone with no setup walls.\n\n"
                        + "Tap +1 as you watch, or use the +1 button in the notification. Your "
                        + "counts stay on this device.\n\n"
                        + "Hero/impact art: OpenMoji (openmoji.org), CC BY-SA 4.0.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATIONS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_NOTIFICATIONS) {
            Counts.postNotification(this);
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
