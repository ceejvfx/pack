package com.cjd.ziijhaypack;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

import rikka.shizuku.Shizuku;

/**
 * Keeps track of HOW Pack by CJVFX reaches game folders, and hands
 * out the matching {@link PrivBackend}.
 *
 * The user picks one mode on the access screen; it is remembered:
 *
 *   - MODE_GRANT   — the guided folder grants (SAF). Works on
 *     older Android; newer Android refuses the data/obb folders,
 *     which is exactly why the other two modes exist.
 *   - MODE_ROOT    — the root helper (RootBackend).
 *   - MODE_SHIZUKU — the Shizuku helper (ShizukuBackend).
 *
 * Backends hold live helpers (a root process, a service binding),
 * so they are cached here and shared between the screens and the
 * job service, and dropped whenever one breaks.
 *
 * Android-only.
 */
public final class PrivAccess {

    public static final String MODE_GRANT = "grant";
    public static final String MODE_ROOT = "root";
    public static final String MODE_SHIZUKU = "shizuku";

    private static final String KEY_MODE = "access_mode";
    private static final String KEY_ROOT_OK = "root_available";
    private static final String KEY_ROOT_AT = "root_checked_at";

    /** Shizuku states, in the words the access screen uses. */
    public enum ShizukuStatus { NOT_INSTALLED, NOT_RUNNING, NEEDS_PERMISSION, READY }

    private static PrivBackend cached;
    private static String cachedMode;

    private PrivAccess() {
    }

    // ------------------------------------------------------------------
    // The remembered choice
    // ------------------------------------------------------------------

    public static String mode(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        return p.getString(KEY_MODE, MODE_GRANT);
    }

    public static void setMode(Context ctx, String mode) {
        SharedPreferences p = ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        p.edit().putString(KEY_MODE, mode).apply();
        if (!mode.equals(cachedMode)) invalidate();
    }

    public static boolean isPrivileged(String kind) {
        return MODE_ROOT.equals(kind) || MODE_SHIZUKU.equals(kind);
    }

    // ------------------------------------------------------------------
    // Backends
    // ------------------------------------------------------------------

    /**
     * The connected backend for a privileged mode ("root" or
     * "shizuku"), connecting on first use. Blocking — call off the
     * main thread. Throws with a plain-English message when the
     * helper cannot be reached.
     */
    public static synchronized PrivBackend backendFor(Context ctx, String mode)
            throws java.io.IOException {
        if (cached != null && mode.equals(cachedMode)) return cached;
        invalidate();
        PrivBackend backend;
        if (MODE_ROOT.equals(mode)) {
            backend = new RootBackend(ctx.getApplicationInfo().sourceDir);
        } else if (MODE_SHIZUKU.equals(mode)) {
            backend = new ShizukuBackend(ctx);
        } else {
            throw new java.io.IOException("That way of reaching game folders is not available.");
        }
        // Prove the helper is alive before anyone depends on it.
        backend.list("/");
        cached = backend;
        cachedMode = mode;
        return backend;
    }

    /** The plain backend for ordinary folders. Stateless, uncached. */
    public static PrivBackend fileBackend() {
        return new FileBackend();
    }

    /** Drops the cached backend and its helper, if any. */
    public static synchronized void invalidate() {
        if (cached != null) {
            try { cached.close(); } catch (Exception ignored) { }
            cached = null;
            cachedMode = null;
        }
    }

    // ------------------------------------------------------------------
    // Root status
    // ------------------------------------------------------------------

    /** The last detection result, or null when never checked. */
    public static Boolean rootKnown(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        if (!p.contains(KEY_ROOT_OK)) return null;
        return p.getBoolean(KEY_ROOT_OK, false);
    }

    /**
     * Runs the real root check (may pop the root app's Allow
     * prompt) and remembers the answer. Blocking — call off the
     * main thread.
     */
    public static boolean detectRoot(Context ctx) {
        boolean ok = RootBackend.detectRoot();
        SharedPreferences p = ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        p.edit().putBoolean(KEY_ROOT_OK, ok)
                .putLong(KEY_ROOT_AT, System.currentTimeMillis()).apply();
        if (!ok && MODE_ROOT.equals(mode(ctx))) {
            // A root that went away must not keep a dead backend.
            invalidate();
        }
        return ok;
    }

    // ------------------------------------------------------------------
    // Shizuku status
    // ------------------------------------------------------------------

    public static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    public static boolean shizukuInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(SHIZUKU_PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // The last computed status. shizukuStatus() talks to the
    // package manager and to Shizuku's process over the binder —
    // far too heavy for the UI thread on every resume — so the
    // screens show this memory copy at once and re-check behind
    // the scenes.
    private static volatile ShizukuStatus cachedStatus;

    /** The last known Shizuku status, or null when never checked.
     *  Never touches the binder — safe on the UI thread. */
    public static ShizukuStatus shizukuStatusCached() {
        return cachedStatus;
    }

    /** The live status. Blocking — call off the main thread. */
    public static ShizukuStatus shizukuStatus(Context ctx) {
        ShizukuStatus s = computeShizukuStatus(ctx);
        cachedStatus = s;
        return s;
    }

    private static ShizukuStatus computeShizukuStatus(Context ctx) {
        if (!shizukuInstalled(ctx)) return ShizukuStatus.NOT_INSTALLED;
        try {
            if (!Shizuku.pingBinder()) return ShizukuStatus.NOT_RUNNING;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return ShizukuStatus.NEEDS_PERMISSION;
            }
            return ShizukuStatus.READY;
        } catch (Exception e) {
            return ShizukuStatus.NOT_RUNNING;
        }
    }
}
