import com.cjd.ziijhaypack.CrashText;

import java.lang.reflect.Method;

/** Desktop proof for the 0.9 wave's pure logic (crash report text). */
public class WaveTestMain {
    public static void main(String[] args) throws Exception {
        Method format = CrashText.class.getDeclaredMethod("format",
                String.class, String.class, String.class, String.class,
                Throwable.class);
        format.setAccessible(true);
        String report = (String) format.invoke(null, "0.9 (9)",
                "2026-12-12 07:40:00", "Test Phone, Android 14 (API 34)",
                "main", new IllegalStateException("boom for the test"));
        check(report.contains("Pack by CJVFX crash report"), "title present");
        check(report.contains("Version: 0.9 (9)"), "version present");
        check(report.contains("boom for the test"), "stack present");
        check(report.contains("Works offline"), "offline honesty line present");
        String empty = (String) format.invoke(null, null, "", null, null, null);
        check(empty.contains("unknown"), "missing fields become unknown");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2000; i++) big.append("0123456789");
        String trimmed = (String) format.invoke(null, big.toString(),
                "now", "phone", "main", new RuntimeException("x"));
        check(trimmed.length() <= 12000 + 20, "report is trimmed to a sane size");
        System.out.println("WaveTestMain: all checks passed");
    }

    private static void check(boolean ok, String label) {
        System.out.println((ok ? "  OK   " : "  FAIL ") + label);
        if (!ok) System.exit(1);
    }
}
