import com.cjd.ziijhaypack.Friendly;
import com.cjd.ziijhaypack.GuideLogic;

/** Desktop proof for the 0.10 user-friendly pass: the guide
 *  decision, the remembered-access fast path, empty-state
 *  choices, consistent labels, and friendly dates. */
public class GuideTestMain {
    public static void main(String[] args) {
        // Opening card: guide once first, then what's new once.
        check(GuideLogic.openingCard(false, 0, 10)
                == GuideLogic.SHOW_GUIDE, "first open shows the guide");
        check(GuideLogic.openingCard(false, 10, 10)
                == GuideLogic.SHOW_GUIDE, "guide wins over what's new");
        check(GuideLogic.openingCard(true, 9, 10)
                == GuideLogic.SHOW_WHATS_NEW, "new version shows what's new");
        check(GuideLogic.openingCard(true, 10, 10)
                == GuideLogic.SHOW_NONE, "seen both shows nothing");
        check(GuideLogic.openingCard(true, 0, 0)
                == GuideLogic.SHOW_NONE, "unknown version shows nothing");

        // Fast path: only a ready remembered way in skips access.
        check(GuideLogic.accessReady("root", Boolean.TRUE, false,
                false, false, false), "known root is ready");
        check(!GuideLogic.accessReady("root", null, false,
                true, true, true), "unchecked root asks first");
        check(!GuideLogic.accessReady("root", Boolean.FALSE, true,
                true, true, true), "missing root asks first");
        check(GuideLogic.accessReady("shizuku", null, true,
                false, false, false), "running Shizuku is ready");
        check(!GuideLogic.accessReady("shizuku", null, false,
                true, true, true), "stopped Shizuku asks first");
        check(GuideLogic.accessReady("grant", null, false,
                true, false, false), "All Files Access is ready");
        check(GuideLogic.accessReady("grant", null, false,
                false, true, false), "one allowed folder proceeds");
        check(!GuideLogic.accessReady("grant", null, false,
                false, false, false), "fresh grant choice asks first");

        // One label per way in.
        check("Root".equals(GuideLogic.accessModeLabel("root")), "root label");
        check("Shizuku".equals(GuideLogic.accessModeLabel("shizuku")),
                "shizuku label");
        check("Folder you allow".equals(GuideLogic.accessModeLabel("grant")),
                "grant label is plain");
        check("Folder you allow".equals(GuideLogic.accessModeLabel(null)),
                "unknown mode falls back to folder label");

        // Empty states always offer a real next step.
        check(GuideLogic.gamesEmptyAction(true, true, true)
                == GuideLogic.CLEAR_SEARCH, "search empty clears search");
        check(GuideLogic.gamesEmptyAction(false, true, true)
                == GuideLogic.CHANGE_WAY_IN, "error empty changes way in");
        check(GuideLogic.gamesEmptyAction(false, false, true)
                == GuideLogic.PACK_ANY_FOLDER, "no games packs any folder");
        check(GuideLogic.gamesEmptyAction(false, false, false)
                == GuideLogic.CHOOSE_ANY_FOLDER,
                "no extract games chooses any folder");
        check("Clear search".equals(GuideLogic.emptyLabel(
                GuideLogic.CLEAR_SEARCH, false, false)), "clear label");
        check("Choose a pack file instead".equals(GuideLogic.emptyLabel(
                GuideLogic.CHOOSE_FILE, true, false)), "pack file label");
        check("Choose a ZIP file instead".equals(GuideLogic.emptyLabel(
                GuideLogic.CHOOSE_FILE, false, true)), "zip file label");
        check("Pack a game".equals(GuideLogic.emptyLabel(
                GuideLogic.PACK_GAME, false, false)), "pack game label");

        // The guide covers the promised topics in plain words.
        String help = GuideLogic.HELP_TEXT;
        String[] topics = {"Pack a game", "Restore a pack", "Shizuku",
                "Root", "Folder you allow", "SAF", "Restore safety",
                "Back up the current files first", "Replace all",
                "Skip all", "Ask me", "Google Drive", "Share a pack",
                "Works offline", "never uploads"};
        for (String topic : topics) {
            check(help.contains(topic), "guide covers: " + topic);
        }

        // Friendly dates for History.
        long now = System.currentTimeMillis();
        check(Friendly.formatWhen(now).startsWith("Today"),
                "today reads as Today");
        check(Friendly.formatWhen(now - 24L * 3600 * 1000)
                .startsWith("Yesterday"), "yesterday reads as Yesterday");
        check(Friendly.formatBytes(1536).equals("1.5 KB"),
                "sizes stay friendly");
        System.out.println("GuideTestMain: all checks passed");
    }

    private static void check(boolean ok, String label) {
        System.out.println((ok ? "  OK   " : "  FAIL ") + label);
        if (!ok) System.exit(1);
    }
}
