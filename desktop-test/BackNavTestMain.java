package com.cjd.ziijhaypack;

/** Desktop proof of the Back-button matrix (BackNav). */
public class BackNavTestMain {

    private static int checks;

    private static void expect(String what, BackNav.Snapshot s, int want) {
        int got = BackNav.decide(s);
        checks++;
        if (got != want) {
            throw new AssertionError(what + ": want action " + want
                    + " but got " + got);
        }
        System.out.println("ok - " + what);
    }

    private static BackNav.Snapshot base() {
        return new BackNav.Snapshot();
    }

    public static void main(String[] args) {
        // Dialogs and tutorials always close first.
        BackNav.Snapshot s = base();
        s.dialogOpen = true;
        s.progressOpen = true;
        s.status = BackNav.STATUS_RUNNING;
        expect("dialog over progress dismisses", s,
                BackNav.DISMISS_DIALOG);
        s = base();
        s.tutorialOpen = true;
        s.tab = 3;
        expect("tutorial hides before tab change", s,
                BackNav.HIDE_TUTORIAL);

        // Progress: running minimizes, result closes.
        s = base();
        s.progressOpen = true;
        s.status = BackNav.STATUS_RUNNING;
        expect("running job minimizes, never cancels", s,
                BackNav.PROGRESS_MINIMIZE);
        s.status = BackNav.STATUS_RESULT;
        expect("result closes like the Close button", s,
                BackNav.PROGRESS_CLOSE_RESULT);
        s.status = BackNav.STATUS_IDLE;
        expect("idle progress minimizes", s,
                BackNav.PROGRESS_MINIMIZE);

        // Browser and shared step cards, from any tab.
        s = base();
        s.tab = BackNav.TAB_RESTORE;
        s.browseVisible = true;
        s.browseCanUp = true;
        expect("browser folder goes up", s, BackNav.BROWSE_UP);
        s.browseCanUp = false;
        expect("browser root closes to its flow", s,
                BackNav.BROWSE_CLOSE);
        s.browseVisible = false;
        s.permVisible = true;
        expect("permission card closes", s, BackNav.PERM_CLOSE);
        s.permVisible = false;
        s.grantVisible = true;
        expect("grant step goes back", s, BackNav.GRANT_BACK);
        s.grantVisible = false;
        s.accessVisible = true;
        expect("access step goes back", s, BackNav.ACCESS_BACK);

        // Pack tab steps.
        s = base();
        s.gamesVisible = true;
        s.searchActive = true;
        s.batchSelectionActive = true;
        expect("game search cancels first", s, BackNav.CLEAR_SEARCH);
        s.searchActive = false;
        expect("batch selection cancels next", s,
                BackNav.CLEAR_BATCH_SELECTION);
        s.batchSelectionActive = false;
        expect("game list returns to pack root", s,
                BackNav.GAMES_BACK);
        s.gamesVisible = false;
        s.scopeVisible = true;
        expect("scope returns to game list", s, BackNav.SCOPE_BACK);
        s.scopeVisible = false;
        s.confirmPackVisible = true;
        expect("confirm returns to source choice", s,
                BackNav.CONFIRM_PACK_BACK);

        // Restore tab steps.
        s = base();
        s.tab = BackNav.TAB_RESTORE;
        s.extractDestVisible = true;
        s.extractVisible = true;
        s.searchActive = true;
        expect("extract game search cancels first", s,
                BackNav.CLEAR_SEARCH);
        s.searchActive = false;
        s.expandedOpen = true;
        expect("expanded extract game collapses", s,
                BackNav.COLLAPSE_EXPANDED);
        s.expandedOpen = false;
        expect("extract destination returns to extract card", s,
                BackNav.EXTRACT_DEST_BACK);
        s.extractDestVisible = false;
        s.searchActive = true;
        expect("inside search cancels first", s,
                BackNav.CLEAR_SEARCH);
        s.searchActive = false;
        s.expandedOpen = true;
        expect("inside folders collapse", s,
                BackNav.COLLAPSE_EXPANDED);
        s.expandedOpen = false;
        expect("extract returns to its pick screen", s,
                BackNav.EXTRACT_BACK);
        s.extractVisible = false;
        s.extractPickVisible = true;
        expect("extract pick returns to restore root", s,
                BackNav.EXTRACT_PICK_BACK);
        s.extractPickVisible = false;
        s.confirmRestoreVisible = true;
        expect("restore confirm returns to restore root", s,
                BackNav.CONFIRM_RESTORE_BACK);
        s.confirmRestoreVisible = false;
        s.confirmVerifyVisible = true;
        expect("verify confirm returns to restore root", s,
                BackNav.CONFIRM_VERIFY_BACK);
        s.confirmVerifyVisible = false;
        expect("restore root goes to pack tab", s,
                BackNav.TAB_TO_PACK);

        // History and Settings go to the Pack tab first.
        s = base();
        s.tab = 2;
        expect("history tab goes to pack tab", s,
                BackNav.TAB_TO_PACK);
        s.tab = 3;
        expect("settings tab goes to pack tab", s,
                BackNav.TAB_TO_PACK);

        // Pack root: double-back to exit.
        s = base();
        expect("root first back only warns", s, BackNav.EXIT_TOAST);
        s.exitArmed = true;
        expect("root second back exits", s, BackNav.EXIT);

        System.out.println("BackNav: " + checks + " checks passed");
    }
}
