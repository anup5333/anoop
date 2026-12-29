package com.reelcounter.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * Handles the notification's "+1 reel" and "Reset" actions so you can count
 * without opening the app or leaving Instagram.
 */
public class CountReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        SharedPreferences prefs = Counts.prefs(context);
        switch (intent.getAction()) {
            case Counts.ACTION_INC:
                Counts.apply(prefs, 1);
                break;
            case Counts.ACTION_RESET:
                Counts.resetToday(prefs);
                break;
            default:
                return;
        }
        Counts.postNotification(context);
    }
}
