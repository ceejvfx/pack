package com.cjd.ziijhaypack;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Pure text formatting for a crash report the user can copy and
 * send themselves. Nothing is uploaded anywhere: the report sits
 * on the phone until the user chooses to copy or share it.
 * Kept Android-free so the desktop tests can prove it.
 */
public final class CrashText {

    static final int MAX_CHARS = 12000;

    private CrashText() {
    }

    static String format(String appVersion, String when, String device,
                         String threadName, Throwable error) {
        StringWriter sw = new StringWriter();
        if (error != null) {
            error.printStackTrace(new PrintWriter(sw));
        }
        StringBuilder b = new StringBuilder();
        b.append("Pack by CJVFX crash report\n");
        b.append("Version: ").append(safe(appVersion)).append('\n');
        b.append("When: ").append(safe(when)).append('\n');
        b.append("Device: ").append(safe(device)).append('\n');
        b.append("Thread: ").append(safe(threadName)).append('\n');
        b.append("Works offline — this report was saved on the phone "
                + "and only leaves it if you share it.\n\n");
        b.append(sw.toString().trim());
        String out = b.toString();
        if (out.length() > MAX_CHARS) {
            out = out.substring(0, MAX_CHARS) + "\n[report trimmed]";
        }
        return out;
    }

    private static String safe(String s) {
        return s == null || s.trim().isEmpty() ? "unknown" : s.trim();
    }
}
