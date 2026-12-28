package com.reelcounter.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;

import android.accessibilityservice.AccessibilityServiceInfo;

import java.util.List;

/**
 * Control panel for Reel Counter: walks the user through the two required
 * permissions (overlay + accessibility), shows the running total, and lets
 * them reset it or jump into Instagram.
 */
public class MainActivity extends Activity {

    private TextView countView;
    private TextView overlayStatus;
    private TextView accessibilityStatus;
    private Button overlayButton;
    private Button accessibilityButton;
    private SharedPreferences prefs;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sp, key) -> {
                if (ReelCounterService.KEY_COUNT.equals(key)) {
                    renderCount();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(ReelCounterService.PREFS, Context.MODE_PRIVATE);

        countView = findViewById(R.id.count);
        overlayStatus = findViewById(R.id.overlay_status);
        accessibilityStatus = findViewById(R.id.accessibility_status);
        overlayButton = findViewById(R.id.grant_overlay);
        accessibilityButton = findViewById(R.id.enable_accessibility);

        overlayButton.setOnClickListener(v -> {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
        });

        accessibilityButton.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        findViewById(R.id.open_instagram).setOnClickListener(v -> openInstagram());

        findViewById(R.id.reset).setOnClickListener(v -> {
            prefs.edit().putInt(ReelCounterService.KEY_COUNT, 0).apply();
            renderCount();
        });

        Switch reelsOnly = findViewById(R.id.reels_only);
        reelsOnly.setChecked(prefs.getBoolean(ReelCounterService.KEY_REELS_ONLY, true));
        reelsOnly.setOnCheckedChangeListener((CompoundButton b, boolean checked) ->
                prefs.edit().putBoolean(ReelCounterService.KEY_REELS_ONLY, checked).apply());
    }

    @Override
    protected void onResume() {
        super.onResume();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        renderCount();
        renderStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
    }

    private void renderCount() {
        countView.setText(String.valueOf(prefs.getInt(ReelCounterService.KEY_COUNT, 0)));
    }

    private void renderStatus() {
        boolean canOverlay = Settings.canDrawOverlays(this);
        overlayStatus.setText(canOverlay ? "Overlay permission: granted" : "Overlay permission: needed");
        overlayButton.setEnabled(!canOverlay);

        boolean accOn = isAccessibilityEnabled();
        accessibilityStatus.setText(accOn ? "Accessibility service: on" : "Accessibility service: off");
        accessibilityButton.setEnabled(!accOn);
    }

    private boolean isAccessibilityEnabled() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (am == null) {
            return false;
        }
        List<AccessibilityServiceInfo> enabled =
                am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
        String me = getPackageName() + "/" + ReelCounterService.class.getName();
        for (AccessibilityServiceInfo info : enabled) {
            if (info.getId() != null && (info.getId().equals(me)
                    || info.getId().contains(ReelCounterService.class.getName()))) {
                return true;
            }
        }
        // Fall back to the secure setting string for robustness across OEMs.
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
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://instagram.com")));
        }
    }
}
