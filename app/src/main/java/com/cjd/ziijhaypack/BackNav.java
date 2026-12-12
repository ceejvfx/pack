package com.cjd.ziijhaypack;

/**
 * The phone Back button's route through Pack, as one pure
 * decision: MainActivity snapshots what is on screen, this
 * class says what one Back press should do, and MainActivity
 * carries it out. Keeping the decision free of Android views
 * lets the desktop proofs walk the whole back matrix.
 *
 * The rule, top to bottom: a dialog or tutorial closes first;
 * the progress screen minimizes (a running pack, restore,
 * check or extract keeps going — Back never cancels it, and a
 * waiting conflict question stays waiting in the job bar);
 * then search and batch selection cancel; then the current
 * step returns to the step before it (folder up, scope to the
 * game list, confirm to where the source was chosen, extract
 * to its pick screen); a non-Pack tab goes to the Pack tab
 * first; and only the Pack tab root can exit, on a second
 * press. Back never writes, deletes or corrupts anything: it
 * only changes what is shown.
 */
final class BackNav {

    static final int DISMISS_DIALOG = 1;
    static final int HIDE_TUTORIAL = 2;
    static final int PROGRESS_MINIMIZE = 3;
    static final int PROGRESS_CLOSE_RESULT = 4;
    static final int CLEAR_SEARCH = 5;
    static final int CLEAR_BATCH_SELECTION = 6;
    static final int COLLAPSE_EXPANDED = 7;
    static final int BROWSE_UP = 8;
    static final int BROWSE_CLOSE = 9;
    static final int PERM_CLOSE = 10;
    static final int GRANT_BACK = 11;
    static final int ACCESS_BACK = 12;
    static final int GAMES_BACK = 13;
    static final int SCOPE_BACK = 14;
    static final int CONFIRM_PACK_BACK = 15;
    static final int EXTRACT_DEST_BACK = 16;
    static final int EXTRACT_BACK = 17;
    static final int EXTRACT_PICK_BACK = 18;
    static final int CONFIRM_RESTORE_BACK = 19;
    static final int CONFIRM_VERIFY_BACK = 20;
    static final int TAB_TO_PACK = 21;
    static final int EXIT_TOAST = 22;
    static final int EXIT = 23;

    // Tabs, matching MainActivity's TAB_* values.
    static final int TAB_PACK = 0;
    static final int TAB_RESTORE = 1;

    // Job status, simplified for the decision.
    static final int STATUS_IDLE = 0;
    static final int STATUS_RUNNING = 1;
    static final int STATUS_RESULT = 2;  // done or failed

    /** What is on screen right now, in plain fields. The step
     *  flags say which step card is showing; MainActivity keeps
     *  at most one pack step and one restore step up at a time,
     *  and the order below is the safety net if two ever are. */
    static final class Snapshot {
        boolean dialogOpen;
        boolean tutorialOpen;
        boolean progressOpen;
        int status = STATUS_IDLE;
        int tab = TAB_PACK;
        boolean browseVisible;
        boolean browseCanUp;
        boolean permVisible;
        boolean grantVisible;
        boolean accessVisible;
        boolean gamesVisible;
        boolean scopeVisible;
        boolean confirmPackVisible;
        boolean extractDestVisible;
        boolean extractVisible;
        boolean extractPickVisible;
        boolean confirmRestoreVisible;
        boolean confirmVerifyVisible;
        boolean searchActive;
        boolean batchSelectionActive;
        boolean expandedOpen;
        boolean exitArmed;
    }

    private BackNav() {
    }

    static int decide(Snapshot s) {
        if (s.dialogOpen) return DISMISS_DIALOG;
        if (s.tutorialOpen) return HIDE_TUTORIAL;

        if (s.progressOpen) {
            return s.status == STATUS_RESULT
                    ? PROGRESS_CLOSE_RESULT : PROGRESS_MINIMIZE;
        }

        // The folder browser and the permission card live on
        // the Pack page but serve every flow, so they come
        // before the tab rule.
        if (s.browseVisible) {
            return s.browseCanUp ? BROWSE_UP : BROWSE_CLOSE;
        }
        if (s.permVisible) return PERM_CLOSE;
        if (s.grantVisible) return GRANT_BACK;
        if (s.accessVisible) return ACCESS_BACK;

        if (s.tab == TAB_PACK) {
            if (s.confirmPackVisible) return CONFIRM_PACK_BACK;
            if (s.scopeVisible) return SCOPE_BACK;
            if (s.gamesVisible) {
                if (s.searchActive) return CLEAR_SEARCH;
                if (s.batchSelectionActive) {
                    return CLEAR_BATCH_SELECTION;
                }
                return GAMES_BACK;
            }
            return s.exitArmed ? EXIT : EXIT_TOAST;
        }

        if (s.tab == TAB_RESTORE) {
            if (s.extractDestVisible) {
                if (s.searchActive) return CLEAR_SEARCH;
                if (s.expandedOpen) return COLLAPSE_EXPANDED;
                return EXTRACT_DEST_BACK;
            }
            if (s.extractVisible) {
                if (s.searchActive) return CLEAR_SEARCH;
                if (s.expandedOpen) return COLLAPSE_EXPANDED;
                return EXTRACT_BACK;
            }
            if (s.extractPickVisible) return EXTRACT_PICK_BACK;
            if (s.confirmRestoreVisible) {
                return CONFIRM_RESTORE_BACK;
            }
            if (s.confirmVerifyVisible) return CONFIRM_VERIFY_BACK;
            return TAB_TO_PACK;
        }

        return TAB_TO_PACK;
    }
}
