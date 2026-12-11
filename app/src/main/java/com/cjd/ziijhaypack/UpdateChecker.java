package com.cjd.ziijhaypack;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

/**
 * The in-app update prompt. Once a day at most, and only while
 * the phone is online, the app reads the shared CJVFX catalogue
 * (the same JSON the CJ Hub app reads) and compares the
 * Pack by CJVFX entry in it against the copy installed here. A
 * newer version becomes a card on the Pack tab: what is new, a
 * "Download and install" button (the APK is fetched, then handed
 * to the system installer — the user still confirms there), and
 * "Skip for now", which silences that one version for good; the
 * next version prompts again.
 *
 * When the catalogue entry carries the update APK's SHA-256
 * fingerprint, the downloaded file is checked against it before
 * anything is installed: a file that does not match is deleted
 * and never handed to the installer. An entry without the
 * fingerprint downloads exactly as before.
 *
 * Everything here is deliberately quiet: offline means no check
 * is even attempted, and any failure — no server, a broken
 * catalogue, a stopped download — is swallowed without an error
 * ever reaching the user. The catalogue lives in a public GitHub
 * repository that may not exist yet; until it does, every check
 * simply finds nothing.
 *
 * State lives in the app's shared preferences (PackJobState.PREFS):
 * when the last check ran, the newest version found (kept so the
 * card can come back without re-reading the catalogue), the
 * version the user skipped, and the version the announcement
 * popup has already been shown for — the popup appears at most
 * once per version, while the card stays until the update is
 * installed or skipped. All network and disk work happens on
 * this class's own background threads; the screens only ever read
 * the small preference values (see {@link #pendingUpdate}).
 */
public final class UpdateChecker {

    /** The shared catalogue of every CJVFX app: package name,
     *  version code, what's-new text and APK download URL per app.
     *  The one place this URL lives. */
    /** Primary catalogue home (the CJVFX account). */
    public static final String CATALOGUE_URL =
            "https://raw.githubusercontent.com/ceejvfx/ceejvfx-apps/main/catalogue.json";

    /** Fallback catalogue home (the pre-rebrand account), tried
     *  whenever the primary cannot be read. */
    public static final String CATALOGUE_URL_FALLBACK =
            "https://raw.githubusercontent.com/ziijhayvfx/ziijhay-apps/main/catalogue.json";

    /** The sister Hub app, offered when a catalogue entry names a
     *  newer version but carries no download link of its own. */
    public static final String HUB_PACKAGE = "com.cjd.ziijhayhub";

    private static final long CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_CATALOGUE_BYTES = 1024 * 1024;

    private static final String KEY_LAST_CHECK = "update_last_check_ms";
    private static final String KEY_SKIPPED_CODE = "update_skipped_code";
    private static final String KEY_POPUP_SHOWN_CODE = "update_popup_shown_code";
    private static final String KEY_FOUND_CODE = "update_found_code";
    private static final String KEY_FOUND_NAME = "update_found_name";
    private static final String KEY_FOUND_WHATS_NEW = "update_found_whats_new";
    private static final String KEY_FOUND_URL = "update_found_url";
    private static final String KEY_FOUND_SIZE = "update_found_size";
    private static final String KEY_FOUND_SHA256 = "update_found_sha256";

    /** The installed version code, learned on the check thread so
     *  the screens never ask the package manager on the UI thread.
     *  -1 until the first check has run in this process. */
    private static volatile long installedCode = -1;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UpdateChecker() {
    }

    /** One catalogue entry for this app, as the card needs it. */
    public static final class Entry {
        public long versionCode;
        public String versionName = "";
        public String whatsNew = "";
        public String downloadUrl = "";
        public long apkSizeBytes;
        /** The update APK's SHA-256 fingerprint, when the
         *  catalogue carries one; empty when it does not. */
        public String sha256 = "";
    }

    /** Download progress, always delivered on the main thread. */
    public interface Progress {
        void onProgress(long done, long total);

        void onFailed(String message);

        void onInstallLaunched();
    }

    /** The outcome of one check, for the manual "Check for
     *  updates" in Settings — the automatic check ignores it. */
    public static final int RESULT_FOUND = 0;
    public static final int RESULT_UP_TO_DATE = 1;
    public static final int RESULT_FAILED = 2;

    /** A manual check's outcome, delivered on the main thread. */
    public interface CheckCallback {
        void onResult(int result);
    }

    // ------------------------------------------------------------------
    // The once-a-day check
    // ------------------------------------------------------------------

    /**
     * Runs the check on a background thread if the last one is at
     * least a day old and the phone is online; otherwise does
     * nothing at all. {@code onDone} (may be null) is posted to the
     * main thread afterwards so the screen can show the card.
     */
    public static void maybeCheck(final Context ctx, final Runnable onDone) {
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                checkOnce(app, false);
            } catch (Exception ignored) {
                // A failed check is indistinguishable from "no
                // update" to the user, on purpose.
            }
            if (onDone != null) MAIN.post(onDone);
        }, "pack-update-check");
        t.setDaemon(true);
        t.start();
    }

    /**
     * A check right now, the once-a-day limit aside — Settings'
     * "Check for updates". Unlike the automatic check, this one
     * reports its outcome (see the RESULT_ constants) on the main
     * thread: an update found, already up to date, or the check
     * could not be made (offline, or the catalogue unreadable).
     */
    public static void checkNow(final Context ctx, final CheckCallback callback) {
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            int result;
            try {
                result = checkOnce(app, true);
            } catch (Exception ignored) {
                result = RESULT_FAILED;
            }
            final int outcome = result;
            if (callback != null) MAIN.post(() -> callback.onResult(outcome));
        }, "pack-update-check-now");
        t.setDaemon(true);
        t.start();
    }

    /**
     * One catalogue read and comparison. {@code force} skips the
     * once-a-day limit (the manual check). Returns what the check
     * established; the automatic caller ignores it, so a failure
     * there stays silent exactly as before. The day's stamp is
     * set only when a read was actually attempted (online).
     */
    private static int checkOnce(Context ctx, boolean force) {
        SharedPreferences prefs =
                ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        installedCode = installedVersionCode(ctx);
        if (!force && now - prefs.getLong(KEY_LAST_CHECK, 0) < CHECK_INTERVAL_MS) {
            return RESULT_UP_TO_DATE; // too soon; nothing new learned
        }
        if (!online(ctx)) return RESULT_FAILED; // offline: no attempt, no stamp
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply();

        String body = fetch(CATALOGUE_URL);
        if (body == null) body = fetch(CATALOGUE_URL_FALLBACK);
        if (body == null) return RESULT_FAILED;
        Entry found = entryFor(body, ctx.getPackageName());
        if (found == null) return RESULT_FAILED;
        SharedPreferences.Editor e = prefs.edit();
        if (found.versionCode > installedCode) {
            e.putLong(KEY_FOUND_CODE, found.versionCode);
            e.putString(KEY_FOUND_NAME, found.versionName);
            e.putString(KEY_FOUND_WHATS_NEW, found.whatsNew);
            e.putString(KEY_FOUND_URL, found.downloadUrl);
            e.putLong(KEY_FOUND_SIZE, found.apkSizeBytes);
            e.putString(KEY_FOUND_SHA256, found.sha256);
        } else {
            // The catalogue no longer offers anything newer (the
            // update was installed, most likely): forget the find.
            e.remove(KEY_FOUND_CODE);
            e.remove(KEY_FOUND_NAME);
            e.remove(KEY_FOUND_WHATS_NEW);
            e.remove(KEY_FOUND_URL);
            e.remove(KEY_FOUND_SIZE);
            e.remove(KEY_FOUND_SHA256);
        }
        e.apply();
        // A version the user skipped counts as "nothing to
        // announce": pendingUpdate applies the skip, so a skipped
        // find reports as up to date.
        return pendingUpdate(ctx) != null ? RESULT_FOUND : RESULT_UP_TO_DATE;
    }

    /**
     * The update the card should show right now, or null. Reads
     * only preferences and the cached installed version — safe on
     * the UI thread, and null until a check has actually run.
     */
    public static Entry pendingUpdate(Context ctx) {
        long installed = installedCode;
        if (installed < 0) return null;
        SharedPreferences prefs =
                ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        long code = prefs.getLong(KEY_FOUND_CODE, 0);
        if (code <= installed) return null;
        if (code <= prefs.getLong(KEY_SKIPPED_CODE, 0)) return null;
        Entry e = new Entry();
        e.versionCode = code;
        e.versionName = prefs.getString(KEY_FOUND_NAME, "");
        e.whatsNew = prefs.getString(KEY_FOUND_WHATS_NEW, "");
        e.downloadUrl = prefs.getString(KEY_FOUND_URL, "");
        e.apkSizeBytes = prefs.getLong(KEY_FOUND_SIZE, 0);
        e.sha256 = prefs.getString(KEY_FOUND_SHA256, "");
        return e;
    }

    /** "Skip for now": this version never prompts again. */
    public static void skip(Context ctx, long versionCode) {
        ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_SKIPPED_CODE, versionCode).apply();
    }

    /**
     * Whether the announcement popup has already had its one
     * showing for a version: it pops up at most once per version
     * code (the card remains as the quiet reminder afterwards).
     * Preference reads only — safe on the UI thread.
     */
    public static boolean popupShown(Context ctx, long versionCode) {
        return ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_POPUP_SHOWN_CODE, 0) >= versionCode;
    }

    /** Remembers that the popup was shown for a version. */
    public static void markPopupShown(Context ctx, long versionCode) {
        SharedPreferences prefs =
                ctx.getSharedPreferences(PackJobState.PREFS, Context.MODE_PRIVATE);
        if (versionCode > prefs.getLong(KEY_POPUP_SHOWN_CODE, 0)) {
            prefs.edit().putLong(KEY_POPUP_SHOWN_CODE, versionCode).apply();
        }
    }

    // ------------------------------------------------------------------
    // Download + install
    // ------------------------------------------------------------------

    /**
     * Downloads the entry's APK into the app cache (progress on
     * the card), then hands it to the system installer, exactly
     * like the Hub does. Runs on its own thread; every callback
     * arrives on the main thread.
     */
    public static void downloadAndInstall(final Activity act, final Entry entry,
                                          final Progress progress) {
        Thread t = new Thread(() -> {
            File dir = ApkProvider.downloadDir(act);
            File target = new File(dir, "cjpack-update.apk");
            File part = new File(dir, "cjpack-update.apk.part");
            HttpURLConnection conn = null;
            boolean ok = false;
            String fail = "The download did not finish. Check your connection and try again.";
            try {
                URL url = new URL(entry.downloadUrl);
                if (!"https".equalsIgnoreCase(url.getProtocol())) {
                    throw new java.io.IOException("Update link is not secure");
                }
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    fail = "The download link answered with an error (" + code + ").";
                } else {
                    long total = conn.getContentLengthLong();
                    if (total <= 0) total = entry.apkSizeBytes;
                    long done = 0;
                    try (InputStream in = conn.getInputStream();
                         FileOutputStream out = new FileOutputStream(part)) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            done += n;
                            if ((entry.apkSizeBytes > 0 && done > entry.apkSizeBytes)
                                    || done > 256L * 1024 * 1024) {
                                throw new java.io.IOException(
                                        "Update file is larger than promised");
                            }
                            out.write(buf, 0, n);
                            final long doneNow = done;
                            final long totalNow = total;
                            MAIN.post(() -> progress.onProgress(doneNow, totalNow));
                        }
                    }
                    if (part.isFile() && part.length() > 0) {
                        String wanted = entry.sha256 == null ? "" : entry.sha256.trim();
                        if (!wanted.isEmpty() && !wanted.equalsIgnoreCase(sha256Of(part))) {
                            // The file that arrived is not the file
                            // the catalogue promised: delete it and
                            // never let it near the installer.
                            part.delete();
                            fail = "The downloaded file did not pass its safety check, "
                                    + "so it was not installed. Please try again.";
                        } else {
                            if (target.exists()) target.delete();
                            ok = part.renameTo(target);
                            if (!ok) fail = "The downloaded file could not be saved.";
                        }
                    }
                }
            } catch (Exception e) {
                if (part.exists()) part.delete();
            } finally {
                if (conn != null) conn.disconnect();
            }
            final boolean success = ok;
            final String reason = fail;
            MAIN.post(() -> {
                if (success) {
                    if (launchInstaller(act, target)) {
                        progress.onInstallLaunched();
                    } else {
                        progress.onFailed("Allow Pack by CJVFX to install apps, "
                                + "then tap Download and install again.");
                    }
                } else {
                    progress.onFailed(reason);
                }
            });
        }, "pack-update-download");
        t.setDaemon(true);
        t.start();
    }

    /** Hands an app file to the system installer (the Hub's way). */
    private static boolean launchInstaller(Activity act, File file) {
        if (!act.getPackageManager().canRequestPackageInstalls()) {
            Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            try {
                act.startActivity(settings);
            } catch (Exception ignored) {
            }
            return false;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(ApkProvider.uriFor(act, file),
                "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            act.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // The Hub fallback (an entry with no download link of its own)
    // ------------------------------------------------------------------

    /** Opens the CJ Hub app if it is on this phone. */
    public static boolean openHub(Context ctx) {
        Intent intent = ctx.getPackageManager().getLaunchIntentForPackage(HUB_PACKAGE);
        if (intent == null) return false;
        try {
            ctx.startActivity(intent);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Small pieces
    // ------------------------------------------------------------------

    private static boolean online(Context ctx) {
        ConnectivityManager cm =
                (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network network = cm.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private static long installedVersionCode(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return info.getLongVersionCode();
            @SuppressWarnings("deprecation")
            long code = info.versionCode;
            return code;
        } catch (Exception e) {
            return 0;
        }
    }

    /** The SHA-256 fingerprint of a file, as lower-case hex;
     *  empty when the file cannot be read — which, when the
     *  catalogue promised a fingerprint, simply means the
     *  download fails its safety check and is not installed. */
    private static String sha256Of(File file) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(file)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) digest.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest.digest()) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** GETs a small text file; null on any failure at all. */
    private static String fetch(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_CATALOGUE_BYTES) return null;
                }
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Finds one app's entry in a catalogue body (the Hub's JSON
     *  shape: an "apps" array whose items carry "package",
     *  "versionCode", "versionName", "whatsNew", "downloadUrl"
     *  and "apkSizeBytes", plus an optional "sha256" — the update
     *  APK's fingerprint). Null when the app is not listed or
     *  the body is not a catalogue. */
    private static Entry entryFor(String body, String packageName) {
        Object root = MiniJson.parse(body);
        Map<String, Object> map = MiniJson.asObject(root);
        if (map == null) return null;
        List<Object> apps = MiniJson.asArray(map.get("apps"));
        if (apps == null) return null;
        for (Object item : apps) {
            Map<String, Object> app = MiniJson.asObject(item);
            if (app == null) continue;
            if (!packageName.equals(MiniJson.asString(app.get("package"), ""))) continue;
            Entry e = new Entry();
            e.versionCode = MiniJson.asLong(app.get("versionCode"), 0);
            e.versionName = MiniJson.asString(app.get("versionName"), "");
            e.whatsNew = MiniJson.asString(app.get("whatsNew"), "");
            e.downloadUrl = MiniJson.asString(app.get("downloadUrl"), "");
            e.apkSizeBytes = MiniJson.asLong(app.get("apkSizeBytes"), 0);
            e.sha256 = MiniJson.asString(app.get("sha256"), "");
            return e;
        }
        return null;
    }
}
