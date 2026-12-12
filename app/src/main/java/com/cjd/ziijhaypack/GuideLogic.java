package com.cjd.ziijhaypack;

/** Plain-language guidance (v0.10): the simple guide text, the
 *  first-run decision, the remembered-access fast path, and the
 *  empty-state choices. Pure logic, desktop-tested: every empty
 *  screen offers a real next action, never a dead end. */
public final class GuideLogic {
    public static final int CLEAR_SEARCH = 0;
    public static final int CHANGE_WAY_IN = 1;
    public static final int PACK_ANY_FOLDER = 2;
    public static final int CHOOSE_ANY_FOLDER = 3;
    public static final int PACK_GAME = 4;
    public static final int RESTORE_PACK = 5;
    public static final int GO_UP = 6;
    public static final int CHOOSE_FILE = 7;

    public static final int SHOW_NONE = 0;
    public static final int SHOW_GUIDE = 1;
    public static final int SHOW_WHATS_NEW = 2;

    private GuideLogic() {}

    /** First open ever: the welcome guide. A later version the
     *  user has not seen: what's new. Otherwise: nothing. The
     *  guide wins over what's new so a new user is never shown
     *  two popups in a row; both stay readable in Settings. */
    public static int openingCard(boolean guideSeen, int whatsNewSeenCode,
                                  int versionCode) {
        if (!guideSeen) return SHOW_GUIDE;
        if (versionCode > 0 && whatsNewSeenCode < versionCode) {
            return SHOW_WHATS_NEW;
        }
        return SHOW_NONE;
    }

    /** Is the remembered way in ready to go straight to the game
     *  list, with no access screen in between? Root needs a known
     *  yes, Shizuku needs to be running and allowed, and the
     *  folder-you-allow way needs All Files Access or at least
     *  one folder already allowed (the guided steps take it from
     *  there). Anything else shows the access choices once. */
    public static boolean accessReady(String mode, Boolean rootKnown,
                                      boolean shizukuReady,
                                      boolean allFilesAccess,
                                      boolean obbAllowed,
                                      boolean dataAllowed) {
        if ("root".equals(mode)) return Boolean.TRUE.equals(rootKnown);
        if ("shizuku".equals(mode)) return shizukuReady;
        return allFilesAccess || obbAllowed || dataAllowed;
    }

    /** One name for each way in, used everywhere. */
    public static String accessModeLabel(String mode) {
        if ("root".equals(mode)) return "Root";
        if ("shizuku".equals(mode)) return "Shizuku";
        return "Folder you allow";
    }

    /** Games list empty state: a search with no match clears the
     *  search, a failed look offers a different way in, and an
     *  empty list still lets the user pack (or extract into) any
     *  folder instead of stopping. */
    public static int gamesEmptyAction(boolean searching, boolean hasError,
                                       boolean forPack) {
        if (searching) return CLEAR_SEARCH;
        if (hasError) return CHANGE_WAY_IN;
        return forPack ? PACK_ANY_FOLDER : CHOOSE_ANY_FOLDER;
    }

    public static String emptyLabel(int action, boolean wantPacks,
                                    boolean wantZips) {
        switch (action) {
            case CLEAR_SEARCH: return "Clear search";
            case CHANGE_WAY_IN: return "Choose a different way in";
            case PACK_ANY_FOLDER: return "Pack any folder instead";
            case CHOOSE_ANY_FOLDER: return "Choose any folder instead";
            case PACK_GAME: return "Pack a game";
            case RESTORE_PACK: return "Restore a pack";
            case CHOOSE_FILE:
                return wantPacks ? "Choose a pack file instead"
                        : wantZips ? "Choose a ZIP file instead"
                        : "Go up one folder";
            default: return "Go up one folder";
        }
    }

    public static final String HELP_TEXT =
            "Pack saves a game's big files into one checked file, "
            + "so you can keep it, share it, or put the files back "
            + "later without downloading gigabytes again.\n\n"
            + "Pack a game\n"
            + "1  Tap Pack a game.\n"
            + "2  Choose a way in (below). You only do this once; "
            + "Pack remembers it.\n"
            + "3  Pick the game, check the name, then tap Start "
            + "packing. Every file is checked before the pack is "
            + "called ready.\n\n"
            + "Restore a pack\n"
            + "1  On the Restore tab, tap Restore a pack and pick "
            + "the pack file. You can also share a pack to Pack "
            + "from Files, Drive or a chat app.\n"
            + "2  Read where the files will go, then tap Put the "
            + "files back. Each file is checked while it is put "
            + "back, so a damaged pack cannot sneak bad files "
            + "into your game.\n"
            + "Check a pack only checks — nothing is written. "
            + "Extract a ZIP puts any ZIP's files into a folder "
            + "you choose.\n\n"
            + "Which way in should I pick?\n"
            + "Newer Android keeps apps out of the folders games "
            + "use (Android/data and Android/obb), so Pack needs "
            + "one way in:\n"
            + "Shizuku — best for most phones without root. Uses "
            + "the free Shizuku helper app; start it again after "
            + "the phone restarts.\n"
            + "Root — only if your phone is already rooted (for "
            + "example Magisk). The strongest way in.\n"
            + "Folder you allow — no root and no helper app. You "
            + "allow folders yourself in Android's own picker "
            + "(called SAF). It works on older Android, but "
            + "newer Android may refuse the game folders — that "
            + "is an Android rule, not a bug. Packing any normal "
            + "folder always works this way.\n\n"
            + "Restore safety\n"
            + "Restoring can replace files that are already there. "
            + "Keep \"Back up the current files first\" on and Pack "
            + "saves the current files into a safety pack before "
            + "anything is replaced; if that backup cannot be "
            + "made, the restore does not start. When a file is "
            + "already there you choose Replace all, Skip all, or "
            + "Ask me. If the pack was made for a different "
            + "version of the game, Pack warns you before you "
            + "restore.\n\n"
            + "Keep a copy in your Drive\n"
            + "In Settings, \"Save a copy to Drive or another "
            + "app\" or \"Share a pack to another app\" hands the "
            + "pack to your own Google Drive (or any app you "
            + "pick). Pack has no cloud and no account, and never "
            + "uploads anything by itself — the app you pick does "
            + "any uploading, when you are online.\n\n"
            + "Packing style and split\n"
            + "On the check screen, More options holds the packing "
            + "style (Smallest squeezes every file that squeezing "
            + "helps; Fast does no squeezing, so the pack is "
            + "bigger) and split for sharing (cut the pack into "
            + "parts of 500 MB, 1 GB or 2 GB for places one big "
            + "file cannot go; all the parts are needed to put the "
            + "files back).\n\n"
            + "Works offline — online just makes it better. "
            + "Packing, restoring and checking never need "
            + "internet; only update checks and uploads in your "
            + "own apps do.";
}
