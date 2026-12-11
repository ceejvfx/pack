package com.cjd.ziijhaypack;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saves the last crash on the phone (app-private file) so the next
 * open can offer "Copy crash report". The previous handler still
 * runs, so Android's own crash behaviour is unchanged. No network,
 * no automatic sending — copying/sharing is the user's choice.
 */
final class CrashReport {

    private static final String FILE_NAME = "last-crash.txt";
    private static boolean installed;

    private CrashReport() {
    }

    static synchronized void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                String version = "unknown";
                try {
                    PackageInfo pi = app.getPackageManager()
                            .getPackageInfo(app.getPackageName(), 0);
                    version = pi.versionName + " (" + pi.getLongVersionCode() + ")";
                } catch (Exception ignored) {
                }
                String when = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                        .format(new Date());
                String device = Build.MANUFACTURER + " " + Build.MODEL
                        + ", Android " + Build.VERSION.RELEASE
                        + " (API " + Build.VERSION.SDK_INT + ")";
                String text = CrashText.format(version, when, device,
                        thread != null ? thread.getName() : "", error);
                File f = new File(app.getFilesDir(), FILE_NAME);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {
                // Never make a crash worse.
            }
            if (previous != null) {
                previous.uncaughtException(thread, error);
            }
        });
    }

    /** The saved report, or null when there is none. */
    static String pending(Context ctx) {
        File f = new File(ctx.getFilesDir(), FILE_NAME);
        if (!f.isFile() || f.length() == 0) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), CrashText.MAX_CHARS + 64)];
            int n = in.read(buf);
            if (n <= 0) return null;
            return new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    static void clear(Context ctx) {
        try {
            new File(ctx.getFilesDir(), FILE_NAME).delete();
        } catch (Exception ignored) {
        }
    }
}
