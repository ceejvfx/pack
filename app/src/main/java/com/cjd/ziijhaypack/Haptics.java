package com.cjd.ziijhaypack;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;

/**
 * Small, honest haptics: a light tick on taps and tab changes, a
 * confirm buzz when a job finishes well, a reject buzz when it
 * fails. Uses the view's own haptic feedback, so the phone's
 * system touch-feedback setting is respected, and the Settings
 * toggle ("Vibration feedback", on by default) turns it all off.
 * No VIBRATE permission needed for view haptics.
 */
final class Haptics {

    static final String KEY = "haptics";

    private Haptics() {
    }

    static boolean enabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PackJobState.PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY, true);
    }

    static void tick(View v) {
        if (v == null || !enabled(v.getContext())) return;
        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    static void success(View v) {
        if (v == null || !enabled(v.getContext())) return;
        int kind = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.CONFIRM
                : HapticFeedbackConstants.LONG_PRESS;
        v.performHapticFeedback(kind);
    }

    static void error(View v) {
        if (v == null || !enabled(v.getContext())) return;
        int kind = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? HapticFeedbackConstants.REJECT
                : HapticFeedbackConstants.LONG_PRESS;
        v.performHapticFeedback(kind);
    }
}
