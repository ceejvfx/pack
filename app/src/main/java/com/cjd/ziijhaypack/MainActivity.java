package com.cjd.ziijhaypack;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.SeekableByteChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

/**
 * Pack by CJVFX's one screen: four tabs (Pack, Restore, History,
 * Settings) under a floating frosted tab bar, a floating job bar
 * while work runs, and a full progress screen on top.
 *
 * Pack sources are direct paths (needs All Files Access), folders
 * the user allowed in the system picker, or — on newer Android,
 * where the picker refuses Android/data and Android/obb — game
 * folders reached through the root or Shizuku helper (see
 * PrivAccess; the user picks the way in on the access screen).
 */
public class MainActivity extends Activity {

    private static final String KEY_APPEARANCE = "appearance";
    private static final String KEY_ACCENT = "accent";
    private static final String KEY_ANIMATIONS = "animations";
    private static final String KEY_WHATS_NEW_SEEN = "whats_new_seen";
    private static final String KEY_GUIDE_SEEN = "guide_seen";
    private static final String KEY_GRANT_OBB = "grant_obb";
    private static final String KEY_GRANT_DATA = "grant_data";
    private static final String KEY_DEST_KIND = "dest_kind";
    private static final String KEY_DEST_REF = "dest_ref";
    private static final String KEY_DEST_LABEL = "dest_label";

    private static final int REQ_GRANT = 41;
    private static final int REQ_TREE = 43;
    private static final int REQ_PICK_PACK = 44;
    private static final int REQ_PICK_ZIP = 45;
    private static final int REQ_SHIZUKU_PERM = 913;
    private static final int REQ_CLOUD_PICK = 46;
    private static final int REQ_CLOUD_CREATE = 47;
    private static final int REQ_CLOUD_SHARE_PICK = 48;

    // What the access screen is choosing a way in for.
    private static final int ACCESS_FOR_PACK = 0;
    private static final int ACCESS_FOR_RESTORE = 1;
    private static final int ACCESS_FOR_EXTRACT = 2;

    private static final int TAB_PACK = 0;
    private static final int TAB_RESTORE = 1;
    private static final int TAB_HISTORY = 2;
    private static final int TAB_SETTINGS = 3;

    // What a grant picker is for.
    private static final int GRANT_FOR_PACK_OBB = 0;
    private static final int GRANT_FOR_PACK_DATA = 1;
    private static final int GRANT_FOR_RESTORE = 2;
    private static final int GRANT_FOR_SETTINGS = 3;
    private static final int GRANT_FOR_EXTRACT_OBB = 4;
    private static final int GRANT_FOR_EXTRACT_DATA = 5;

    // What a tree picker is for.
    private static final int TREE_FOR_SOURCE = 0;
    private static final int TREE_FOR_DEST = 1;
    private static final int TREE_FOR_DEST_START = 2;
    private static final int TREE_FOR_RESTORE_DEST = 3;
    private static final int TREE_FOR_RESTORE_START = 4;
    private static final int TREE_FOR_EXTRACT_DEST = 5;
    private static final int TREE_FOR_BATCH_START = 6;

    // What the folder browser is choosing.
    private static final int BROWSE_FOR_SOURCE = 0;
    private static final int BROWSE_FOR_RESTORE = 1;
    private static final int BROWSE_FOR_ZIP = 2;
    private static final int BROWSE_FOR_EXTRACT_DEST = 3;
    private static final int BROWSE_FOR_PACK = 4;

    // What the Restore tab's pack picker is for, this time.
    private static final int FLOW_RESTORE = 0;
    private static final int FLOW_VERIFY = 1;

    private SharedPreferences prefs;
    private ExecutorService executor;
    private int countToken = 0;
    private int resultToken = 0;

    /** Result lists stop after this many rows (a summary row
     *  stands in for the rest): one row per file for a huge game
     *  froze the return to the app. */
    private static final int RESULT_ROW_CAP = 200;

    private int currentTab = TAB_PACK;
    private boolean progressOpen = false;
    // Dialogs currently up, oldest first, so Back dismisses the
    // top one instead of leaving the app.
    private final List<AlertDialog> openDialogs = new ArrayList<>();
    // Double-back-to-exit at the Pack tab root.
    private long exitArmedAt = 0;
    // Where Back returns from the game list / pack confirm:
    // 0 = Pack tab root, 1 = access choice, 2 = game list,
    // 3 = scope choice (confirm only).
    private int gamesReturn = 0;
    private int confirmPackReturn = 0;
    // The folder the browser was opened at, and for what: Back
    // walks up to it, then returns to that flow's screen.
    private File browseRoot;
    private int browseRootPurpose = -1;
    // Which flow the permission card was opened for (as a
    // BROWSE_FOR_* value), so Back returns to that flow even
    // when it was a tree-picker fallback that opened it.
    private int permPurpose = BROWSE_FOR_SOURCE;
    private boolean jobBarShown = false;

    // The mascot holds still while the user scrolls, so scrolling stays smooth.
    private final Handler scrollHandler = new Handler(Looper.getMainLooper());
    private final Runnable mascotResume = () -> setMascotsScrollPaused(false);

    // Pack flow.
    private String selSourceKind;   // "path" or "saf-tree"
    private String selSourceRef;
    private String selSourceRef2 = "";  // a game packed from obb AND data
    private String selKind = PackManifest.KIND_FOLDER;
    private String selPackage = "";
    private String selTitle = "";
    private String selScopeNote = "";  // scope wording shown on the confirm card
    // The picked game's installed version, recorded in the pack
    // so a later restore can warn when the game has moved on.
    private String selGameVersionName = "";
    private long selGameVersionCode = -1;
    // Pack confirm card choices: "Fast" style, and split parts
    // (0 = one file). Both reset for every new confirm card.
    private boolean packStyleFast = false;
    private long packSplitBytes = 0;

    // Batch pack: tick several games, pack them one after another.
    private boolean batchMode = false;
    private final java.util.Set<String> batchSelected = new java.util.LinkedHashSet<>();
    private String batchScopePick = PackManifest.KIND_BOTH;
    private boolean pendingBatchStart = false;

    // Scope choice: a picked game that has both folders waits here
    // while the user says what goes into the pack.
    private GameChoice scopeChoice;
    private String scopePick = PackManifest.KIND_BOTH;

    // Game choices (Pack tab + extract destination share the list).
    private GameChoices packChoices;
    private GameChoices extractChoices;
    private final Map<String, Drawable> iconCache = new HashMap<>();
    private final Map<String, Bitmap> tileCache = new HashMap<>();

    // Grant flow.
    private int grantPurpose = GRANT_FOR_PACK_OBB;
    private String grantKindWanted = PackManifest.KIND_OBB; // or KIND_DATA

    // Access setup flow (root / Shizuku / folder grant).
    private int accessPurpose = ACCESS_FOR_PACK;
    private boolean accessForRestoreStart = false;

    // Tree picker flow.
    private int treePurpose = TREE_FOR_SOURCE;

    // Browser flow.
    private int browsePurpose = BROWSE_FOR_SOURCE;
    private File browseDir;

    // Restore flow.
    private Uri restorePackUri;
    private String restorePackName = "";
    private PackManifest restoreManifest;
    private String restoreDestKind;
    private String restoreDestRef;
    private String restoreDestRef2 = ""; // "both" packs: the data root
    private String restoreDestLabel;
    private String restoreDestInner = "";
    // Whether the pack picker is feeding a restore or a check.
    private int restoreFlow = FLOW_RESTORE;
    // A whole pack picked as a plain file (the in-app browser):
    // its path, when the pick did not come as a URI.
    private String restorePackPath;
    // The picked file's own name, shown small under the pack's
    // friendly name ("" when they are the same thing).
    private String restoreFileLabel = "";
    // Split packs: the parts of the pack being restored/checked,
    // in order (paths, or document URIs when restoreSplitUris).
    private List<String> restoreSplitRefs;
    private List<Long> restoreSplitSizes;
    private List<String> restoreSplitSha256;
    private boolean restoreSplitUris = false;
    // Version guard, worked out when the pack was picked.
    private boolean restoreVersionMismatch = false;
    private String restoreVersionNote = "";

    // What to do when a restored/extracted file is already at the
    // destination (Packer.CONFLICT_*), picked on each confirm
    // card. Both start at "Replace all" — someone restoring a
    // pack usually wants the pack's files in place.
    private int restoreConflictPick = Packer.CONFLICT_REPLACE;
    private int extractConflictPick = Packer.CONFLICT_REPLACE;

    // The conflict question currently shown on the progress
    // screen, so the file name is only set when it changes.
    private String conflictShownFor = null;

    // Extract flow (a foreign ZIP, see ForeignZip).
    private String exZipKind = "";      // "zip-uri" or "zip-path"
    private String exZipRef = "";
    private String exZipName = "";
    private List<ForeignZip.Entry> exCatalog;
    private ZipGroups.Model exGroups;
    private final Set<String> exExpanded = new HashSet<>();
    private String exDestKind = "";
    private String exDestRef = "";
    private String exDestLabel = "";
    private String exDestInner = "";

    private final PackState.Listener stateListener = () -> runOnUiThread(this::refreshFromState);

    // In-app update prompt (see UpdateChecker): the entry the
    // card is showing, and whether its APK is mid-download.
    private UpdateChecker.Entry updateEntry;
    private boolean updateDownloading = false;

    // The announcement popup for a found update: it pops up at
    // most once per version (the card stays as the reminder), and
    // never over a running job — updatePopupDeferred remembers
    // that it is waiting for the job to finish, or the next open.
    private AlertDialog updateDialog;
    private boolean updatePopupDeferred = false;

    // True between onStart and onStop: the popup only ever goes
    // up while the app is actually on screen.
    private boolean activityStarted = false;

    // A pack/ZIP shared in from another app, or the QS tile, chose
    // the opening tab: the saved-job warm-up must not override it.
    private boolean openingIntentHandled = false;
    private boolean refreshingSettings = false;
    // Cloud backup through the user's own apps (SAF/share only).
    private Uri cloudSourceUri;
    private String cloudSourceName = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences(PackJobState.PREFS, MODE_PRIVATE);
        CrashReport.install(this);
        UiAnim.setUserEnabled(prefs.getBoolean(KEY_ANIMATIONS, true));
        applyThemeChoice();
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        registerPredictiveBack();
        executor = Executors.newSingleThreadExecutor();

        wireTabs();
        wirePackTab();
        wireAccess();
        wireRestoreTab();
        wireSettingsTab();
        wireProgress();
        wireUpdateCard();
        UiAnim.attachPressables(findViewById(android.R.id.content));

        // Shizuku's binder can arrive (the user started Shizuku)
        // or die (Shizuku stopped) while we are open; keep the
        // access screen's statuses honest either way.
        Shizuku.addBinderReceivedListenerSticky(
                () -> runOnUiThread(this::refreshAccessStatuses));
        Shizuku.addBinderDeadListener(() -> {
            PrivAccess.invalidate();
            runOnUiThread(this::refreshAccessStatuses);
        });
        Shizuku.addRequestPermissionResultListener((requestCode, grantResult) -> {
            if (requestCode == REQ_SHIZUKU_PERM) {
                runOnUiThread(() -> onShizukuPermissionResult(grantResult));
            }
        });
        wireScrollPause();

        selectTab(TAB_PACK);
        if (savedInstanceState == null) {
            handleOpeningIntent(getIntent());
        }
        refreshResumeCards();
        refreshSettings();
        warmSavedJob();
        // The once-a-day update check: background thread, online
        // only, silent either way (see UpdateChecker). The card
        // refreshes from what the check stored, and a fresh find
        // also gets its one popup.
        setupLessScrolling(new int[]{R.id.btnStartPack,
                R.id.btnStartRestore, R.id.btnStartExtract,
                R.id.btnStartVerify, R.id.btnScopeContinue,
                R.id.btnStartBatch, R.id.btnPackGameMain,
                R.id.btnBrowseUse});
        wireToggle(R.id.btnTogglePackOptions, R.id.boxPackOptions,
                "More options \u2014 style and split",
                "Hide options");
        wireToggle(R.id.btnToggleExtract, R.id.boxExtract,
                "Show files inside", "Hide files inside");
        UpdateChecker.maybeCheck(this, () -> runOnUiThread(() -> {
            refreshUpdateCard();
            maybeShowUpdatePopup();
        }));
        if (savedInstanceState == null && !openingIntentHandled) {
            // One quiet moment on first open of a new version, and
            // a saved crash report if there is one. Neither blocks
            // anything; both can be reopened from Settings.
            findViewById(android.R.id.content).post(() -> {
                if (!maybeShowCrashReport()) maybeShowOpeningCard();
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpeningIntent(intent);
    }

    /** QS tile tab choice, or a pack/ZIP shared/opened into the app. */
    private void handleOpeningIntent(Intent intent) {
        if (intent == null) return;
        int tab = intent.getIntExtra(PackTileService.EXTRA_OPEN_TAB, -1);
        if (tab == TAB_RESTORE) {
            openingIntentHandled = true;
            selectTab(TAB_RESTORE);
            setIntent(new Intent());
            return;
        }
        Uri uri = null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        } else if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            uri = intent.getData();
        }
        if (uri == null) return;
        openingIntentHandled = true;
        setIntent(new Intent());
        selectTab(TAB_RESTORE);
        final Uri shared = uri;
        String name = displayNameOf(shared);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(name)
                .setMessage("What should Pack by CJVFX do with this file? "
                        + "Works offline — nothing is uploaded.")
                .setItems(new CharSequence[]{"Restore this pack", "Check this pack",
                        "Extract this ZIP"}, (d, which) -> {
                    Haptics.tick(findViewById(android.R.id.content));
                    if (which == 2) {
                        onZipPicked(shared);
                    } else {
                        restoreFlow = which == 1 ? FLOW_VERIFY : FLOW_RESTORE;
                        onPackPicked(shared);
                    }
                })
                .setNegativeButton("Cancel", null)
                .create();
        makeDismissible(dialog);
        blurBehind(dialog);
        trackDialog(dialog);
        dialog.show();
    }

    // ------------------------------------------------------------------
    // What's new + crash report (both on-device, both optional)
    // ------------------------------------------------------------------

    private static final String WHATS_NEW_TEXT =
            "Report a problem, right inside Pack: Settings "
            + "\u2192 About \u2192 Report a problem. Write "
            + "what happened, attach a screenshot if you like, "
            + "and your own email app opens with the app and "
            + "device details filled in \u2014 you review it "
            + "and only you press Send. No account, no server. "
            + "Offline is fine: drafts are saved on your "
            + "phone.\n\n"
            + "Works offline \u2014 online just makes it better.";

    private int currentVersionCode() {
        try {
            return (int) getPackageManager()
                    .getPackageInfo(getPackageName(), 0).getLongVersionCode();
        } catch (Exception e) {
            return 0;
        }
    }

    /** First open ever: the welcome guide, once. Later versions:
     *  what's new, once. Never both in a row (GuideLogic), and
     *  both can be reopened from Settings. */
    private void maybeShowOpeningCard() {
        int code = currentVersionCode();
        int card = GuideLogic.openingCard(
                prefs.getBoolean(KEY_GUIDE_SEEN, false),
                prefs.getInt(KEY_WHATS_NEW_SEEN, 0), code);
        if (card == GuideLogic.SHOW_GUIDE) {
            // The guide is this version's introduction too, so
            // what's new does not pop up on the next open.
            if (code > 0) {
                prefs.edit().putInt(KEY_WHATS_NEW_SEEN, code).apply();
            }
            showGuide(true);
        } else if (card == GuideLogic.SHOW_WHATS_NEW) {
            prefs.edit().putInt(KEY_WHATS_NEW_SEEN, code).apply();
            showWhatsNew();
        }
    }

    /** The simple guide: shown once on first open, dismissible,
     *  and reopenable from Settings and the Pack tab. */
    private void showGuide(boolean firstRun) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(firstRun ? "Welcome to Pack by CJVFX"
                        : "Help")
                .setView(scrollableDialogBody(GuideLogic.HELP_TEXT))
                .setPositiveButton("Pack a game", (d, w) -> {
                    selectTab(TAB_PACK);
                    chooseGameSource();
                })
                .setNegativeButton(firstRun ? "Later" : "Got it", null)
                .create();
        dialog.setOnDismissListener(d ->
                prefs.edit().putBoolean(KEY_GUIDE_SEEN, true).apply());
        makeDismissible(dialog);
        blurBehind(dialog);
        trackDialog(dialog);
        dialog.show();
    }

    private void showWhatsNew() {
        String version = "";
        try {
            version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("What's new in " + version)
                .setView(scrollableDialogBody(WHATS_NEW_TEXT))
                .setPositiveButton("Nice", null)
                .create();
        makeDismissible(dialog);
        blurBehind(dialog);
        trackDialog(dialog);
        dialog.show();
    }

    private boolean maybeShowCrashReport() {
        String report = CrashReport.pending(this);
        if (report == null) return false;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Pack crashed last time")
                .setView(scrollableDialogBody("Sorry about that. A crash report was saved on "
                        + "this phone only. Copy it and send it to the "
                        + "developer if you like — nothing is sent by itself."))
                .setPositiveButton("Copy report", (d, w) -> copyCrashReport())
                .setNeutralButton("Delete report", (d, w) -> {
                    CrashReport.clear(this);
                    refreshSettings();
                })
                .setNegativeButton("Later", null)
                .create();
        makeDismissible(dialog);
        blurBehind(dialog);
        trackDialog(dialog);
        dialog.show();
        return true;
    }

    private void copyCrashReport() {
        String report = CrashReport.pending(this);
        if (report == null) {
            toast("There is no crash report saved.");
            refreshSettings();
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Pack crash report", report));
            Haptics.success(findViewById(android.R.id.content));
            toast("Crash report copied. Paste it wherever you like.");
        }
    }

    /** Reads the saved job off the UI thread (its JSON can be
     *  big), then shows the right tab and the resume cards once
     *  it is known. Until then the cards simply stay hidden. */
    private void warmSavedJob() {
        if (PackJobState.isWarm()) {
            applySavedJobTab();
            refreshResumeCards();
            return;
        }
        executor.execute(() -> {
            PackJobState.load(this);
            runOnUiThread(() -> {
                applySavedJobTab();
                refreshResumeCards();
            });
        });
    }

    private void applySavedJobTab() {
        if (openingIntentHandled) return;
        PackJobState saved = PackJobState.peek();
        if (saved != null) {
            selectTab(saved.mode == PackJobState.MODE_PACK ? TAB_PACK : TAB_RESTORE);
        }
    }

    // ------------------------------------------------------------------
    // The update card (Pack tab; see UpdateChecker)
    // ------------------------------------------------------------------

    private void wireUpdateCard() {
        findViewById(R.id.btnUpdateSkip).setOnClickListener(v -> {
            if (updateEntry != null) {
                UpdateChecker.skip(this, updateEntry.versionCode);
            }
            updateEntry = null;
            refreshUpdateCard();
        });
        findViewById(R.id.btnUpdateInstall).setOnClickListener(v -> onUpdateInstallTapped());
    }

    /** Shows or hides the card from what the last check stored.
     *  Reads preferences only — safe on the resume paths. While a
     *  download is running the card simply stays as it is. */
    private void refreshUpdateCard() {
        View card = findViewById(R.id.sectionUpdate);
        if (updateDownloading) {
            card.setVisibility(View.VISIBLE);
            return;
        }
        UpdateChecker.Entry e = UpdateChecker.pendingUpdate(this);
        updateEntry = e;
        if (e == null) {
            card.setVisibility(View.GONE);
            return;
        }
        ((TextView) findViewById(R.id.tvUpdateTitle)).setText(updateCardTitle(e));
        boolean hasNews = e.whatsNew != null && !e.whatsNew.trim().isEmpty();
        findViewById(R.id.tvUpdateWhatsNewLabel).setVisibility(
                hasNews ? View.VISIBLE : View.GONE);
        TextView whats = findViewById(R.id.tvUpdateWhatsNew);
        whats.setVisibility(hasNews ? View.VISIBLE : View.GONE);
        if (hasNews) whats.setText(e.whatsNew);
        card.setVisibility(View.VISIBLE);
    }

    private void onUpdateInstallTapped() {
        final UpdateChecker.Entry e = updateEntry;
        if (e == null || updateDownloading) return;
        if (e.downloadUrl == null || e.downloadUrl.trim().isEmpty()) {
            // No link of its own: the Hub is where updates live.
            if (!UpdateChecker.openHub(this)) {
                toast("Get the update from CJ Hub");
            }
            return;
        }
        updateDownloading = true;
        Button btn = findViewById(R.id.btnUpdateInstall);
        btn.setEnabled(false);
        btn.setText("Downloading…");
        findViewById(R.id.btnUpdateSkip).setVisibility(View.GONE);
        ProgressBar bar = findViewById(R.id.pbUpdateDownload);
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        TextView status = findViewById(R.id.tvUpdateStatus);
        status.setVisibility(View.VISIBLE);
        status.setText("Downloading…");
        UpdateChecker.downloadAndInstall(this, e, new UpdateChecker.Progress() {
            @Override
            public void onProgress(long done, long total) {
                ProgressBar bar = findViewById(R.id.pbUpdateDownload);
                TextView status = findViewById(R.id.tvUpdateStatus);
                if (total > 0) {
                    int pct = (int) Math.min(100, done * 100 / total);
                    bar.setIndeterminate(false);
                    bar.setProgress(pct, true);
                    status.setText("Downloading… " + pct + "%  (" + Friendly.formatBytes(done)
                            + " of " + Friendly.formatBytes(total) + ")");
                } else {
                    bar.setIndeterminate(true);
                    status.setText("Downloading… " + Friendly.formatBytes(done));
                }
            }

            @Override
            public void onFailed(String message) {
                finishUpdateDownload();
                toast(message);
            }

            @Override
            public void onInstallLaunched() {
                finishUpdateDownload();
            }
        });
    }

    /** The card's heading for a found update. */
    private String updateCardTitle(UpdateChecker.Entry e) {
        if (e.versionName != null && !e.versionName.trim().isEmpty()) {
            return "Update found — Pack by CJVFX v" + e.versionName;
        }
        return "Update found — a newer Pack by CJVFX";
    }

    // ------------------------------------------------------------------
    // The update popup (announces a find once; see UpdateChecker)
    // ------------------------------------------------------------------

    /**
     * Pops the announcement up if a found update is waiting and
     * nothing is in the way; returns true when the popup is on
     * screen afterwards. The popup shows at most once per version
     * (UpdateChecker remembers), and never over a running job —
     * then it is deferred, and comes up when the job finishes or
     * the next time the app opens. Off-screen moments are left
     * for the next onStart, which tries again.
     */
    private boolean maybeShowUpdatePopup() {
        if (updateDialog != null && updateDialog.isShowing()) return true;
        UpdateChecker.Entry e = UpdateChecker.pendingUpdate(this);
        if (e == null) {
            updatePopupDeferred = false;
            return false;
        }
        if (UpdateChecker.popupShown(this, e.versionCode)) {
            updatePopupDeferred = false;
            return false;
        }
        if (!activityStarted || isFinishing()) return false;
        if (PackState.get().status == PackState.Status.RUNNING) {
            updatePopupDeferred = true;
            return false;
        }
        showUpdatePopup(e);
        return true;
    }

    /** Builds and shows the announcement popup for one find. */
    private void showUpdatePopup(final UpdateChecker.Entry e) {
        // Marked before it goes up, so nothing can show it twice.
        UpdateChecker.markPopupShown(this, e.versionCode);
        updatePopupDeferred = false;
        updateEntry = e;

        View content = getLayoutInflater().inflate(R.layout.dialog_update, null);
        boolean hasNews = e.whatsNew != null && !e.whatsNew.trim().isEmpty();
        content.findViewById(R.id.tvPopupWhatsNewLabel).setVisibility(
                hasNews ? View.VISIBLE : View.GONE);
        TextView whats = content.findViewById(R.id.tvPopupWhatsNew);
        whats.setVisibility(hasNews ? View.VISIBLE : View.GONE);
        if (hasNews) whats.setText(e.whatsNew);
        scrollPopupWhatsNew(content, whats);

        String title = e.versionName != null && !e.versionName.trim().isEmpty()
                ? "Pack by CJVFX v" + e.versionName
                : "Pack by CJVFX update";
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(content)
                .setPositiveButton("Update now", null)
                .setNegativeButton("Later", null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (updateDialog == dialog) updateDialog = null;
        });
        makeDismissible(dialog);
        blurBehind(dialog);
        updateDialog = dialog;
        trackDialog(dialog);
        dialog.show();
        // The positive button is wired by hand so "Update now"
        // can keep the popup open while the download runs inside
        // it; "Later" keeps the dialog's own dismiss.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                v -> onPopupUpdateNow(e, dialog, content));
    }

    /**
     * The popup's "Update now": the same download → safety check
     * → installer flow as the card's button, with the progress
     * shown inside the popup. A failure (including the safety
     * check's wording, exactly as UpdateChecker reports it) is
     * shown in the popup and both buttons come back, so the user
     * can try again or tap Later; the card underneath keeps its
     * own copy of the progress, as before.
     */
    private void onPopupUpdateNow(final UpdateChecker.Entry e, final AlertDialog dialog,
                                  final View content) {
        if (updateDownloading) return;
        if (e.downloadUrl == null || e.downloadUrl.trim().isEmpty()) {
            // No link of its own: the Hub is where updates live.
            dialog.dismiss();
            if (!UpdateChecker.openHub(this)) {
                toast("Get the update from CJ Hub");
            }
            return;
        }
        updateDownloading = true;
        final Button nowBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        final Button laterBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        nowBtn.setEnabled(false);
        nowBtn.setText("Downloading…");
        laterBtn.setEnabled(false);
        dialog.setCancelable(false);
        final ProgressBar bar = content.findViewById(R.id.pbPopupDownload);
        final TextView status = content.findViewById(R.id.tvPopupStatus);
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        status.setVisibility(View.VISIBLE);
        status.setText("Downloading…");
        refreshUpdateCard(); // the card notes a download is running
        UpdateChecker.downloadAndInstall(this, e, new UpdateChecker.Progress() {
            @Override
            public void onProgress(long done, long total) {
                if (total > 0) {
                    int pct = (int) Math.min(100, done * 100 / total);
                    bar.setIndeterminate(false);
                    bar.setProgress(pct, true);
                    status.setText("Downloading… " + pct + "%  (" + Friendly.formatBytes(done)
                            + " of " + Friendly.formatBytes(total) + ")");
                } else {
                    bar.setIndeterminate(true);
                    status.setText("Downloading… " + Friendly.formatBytes(done));
                }
            }

            @Override
            public void onFailed(String message) {
                finishUpdateDownload();
                bar.setVisibility(View.GONE);
                status.setVisibility(View.VISIBLE);
                status.setText(message);
                nowBtn.setEnabled(true);
                nowBtn.setText("Update now");
                laterBtn.setEnabled(true);
                makeDismissible(dialog);
            }

            @Override
            public void onInstallLaunched() {
                dialog.dismiss();
                finishUpdateDownload();
            }
        });
    }

    /**
     * Settings → "Check for updates": a check right now, the
     * daily limit aside. An update found gets the popup (or, when
     * the popup already had its one showing or a job is running,
     * a plain note — the card holds the update either way);
     * anything else is answered in plain words too.
     */
    private void onCheckUpdatesTapped() {
        final Button btn = findViewById(R.id.btnCheckUpdates);
        btn.setEnabled(false);
        btn.setText("Checking…");
        UpdateChecker.checkNow(this, result -> {
            btn.setEnabled(true);
            btn.setText("Check for updates");
            if (result == UpdateChecker.RESULT_FOUND) {
                refreshUpdateCard();
                if (!maybeShowUpdatePopup()) {
                    UpdateChecker.Entry e = UpdateChecker.pendingUpdate(this);
                    if (e != null) toast(updateCardTitle(e));
                }
            } else if (result == UpdateChecker.RESULT_UP_TO_DATE) {
                refreshUpdateCard();
                toast("You have the latest version.");
            } else {
                toast("Could not check for updates. Check your connection and try again.");
            }
        });
    }

    /** Puts the update card back to its resting state after a
     *  download ends, one way or the other. */
    private void finishUpdateDownload() {
        updateDownloading = false;
        Button btn = findViewById(R.id.btnUpdateInstall);
        btn.setEnabled(true);
        btn.setText("Download and install");
        findViewById(R.id.btnUpdateSkip).setVisibility(View.VISIBLE);
        findViewById(R.id.pbUpdateDownload).setVisibility(View.GONE);
        findViewById(R.id.tvUpdateStatus).setVisibility(View.GONE);
        refreshUpdateCard();
    }

    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        setMascotsLifecyclePaused(false);
        PackState.get().addListener(stateListener);
        refreshFromState();
        refreshUpdateCard();
        // A job that finished while the app was away still has
        // something to say: show its result once.
        PackState.Status s = PackState.get().status;
        if ((s == PackState.Status.DONE || s == PackState.Status.FAILED) && !progressOpen) {
            showProgress();
        }
        // An update found earlier (and not yet announced) gets
        // its popup on open — unless a job is running, which
        // defers it to the job's end.
        maybeShowUpdatePopup();
    }

    @Override
    protected void onStop() {
        activityStarted = false;
        PackState.get().removeListener(stateListener);
        setMascotsLifecyclePaused(true);
        super.onStop();
    }

    /** Bo's animation loop only runs while the app is on screen. */
    private void setMascotsLifecyclePaused(boolean paused) {
        ((PackMascotView) findViewById(R.id.mascotMain)).setLifecyclePaused(paused);
        ((PackMascotView) findViewById(R.id.mascotProgress)).setLifecyclePaused(paused);
        ((PackMascotView) findViewById(R.id.mascotJob)).setLifecyclePaused(paused);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshResumeCards();
        refreshSettings();
        if (findViewById(R.id.sectionAccess).getVisibility() == View.VISIBLE) {
            refreshAccessStatuses();
        }
        // Coming back from the All Files Access settings screen?
        if (findViewById(R.id.sectionPerm).getVisibility() == View.VISIBLE
                && hasAllFilesAccess()) {
            findViewById(R.id.sectionPerm).setVisibility(View.GONE);
            if (browsePurpose == BROWSE_FOR_RESTORE) {
                openBrowser(new File(Environment.getExternalStorageDirectory(), "Download"));
            } else if (browsePurpose == BROWSE_FOR_ZIP
                    || browsePurpose == BROWSE_FOR_EXTRACT_DEST) {
                openBrowser(Environment.getExternalStorageDirectory());
            } else {
                showGameChoices();
            }
        }
    }

    // ------------------------------------------------------------------
    // Theme
    // ------------------------------------------------------------------

    private void applyThemeChoice() {
        int appearance = prefs.getInt(KEY_APPEARANCE, 0);
        boolean dark;
        if (appearance == 1) {
            dark = false;
        } else if (appearance == 2) {
            dark = true;
        } else {
            int night = getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            dark = night == Configuration.UI_MODE_NIGHT_YES;
        }
        setTheme(dark ? R.style.Theme_ZiiJhayPack_Dark : R.style.Theme_ZiiJhayPack_Light);
        int accent = prefs.getInt(KEY_ACCENT, 0);
        int overlay = accent == 1 ? R.style.PackAccent_Violet
                : accent == 2 ? R.style.PackAccent_Teal
                : accent == 3 ? R.style.PackAccent_Orange
                : accent == 4 ? R.style.PackAccent_Rose : 0;
        if (overlay != 0) getTheme().applyStyle(overlay, true);
    }

    private void setAccent(int accent) {
        Haptics.tick(findViewById(android.R.id.content));
        prefs.edit().putInt(KEY_ACCENT, accent).apply();
        recreate();
    }

    private void refreshAccentSeg() {
        int accent = prefs.getInt(KEY_ACCENT, 0);
        TextView[] segs = {findViewById(R.id.segAccentBlue),
                findViewById(R.id.segAccentViolet), findViewById(R.id.segAccentTeal),
                findViewById(R.id.segAccentOrange), findViewById(R.id.segAccentRose)};
        for (int i = 0; i < segs.length; i++) {
            boolean selected = i == accent;
            segs[i].setBackgroundResource(selected ? R.drawable.seg_selected : 0);
            segs[i].setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private int colorAttr(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    // ------------------------------------------------------------------
    // Tabs
    // ------------------------------------------------------------------

    private void wireTabs() {
        findViewById(R.id.tabPack).setOnClickListener(v -> { Haptics.tick(v); selectTab(TAB_PACK); });
        findViewById(R.id.tabRestore).setOnClickListener(v -> { Haptics.tick(v); selectTab(TAB_RESTORE); });
        findViewById(R.id.tabHistory).setOnClickListener(v -> { Haptics.tick(v); selectTab(TAB_HISTORY); });
        findViewById(R.id.tabSettings).setOnClickListener(v -> { Haptics.tick(v); selectTab(TAB_SETTINGS); });
    }

    private void wireScrollPause() {
        View.OnScrollChangeListener pause = (v, x, y, oldX, oldY) -> {
            if (x == oldX && y == oldY) return;
            setMascotsScrollPaused(true);
            scrollHandler.removeCallbacks(mascotResume);
            scrollHandler.postDelayed(mascotResume, 160);
        };
        ((ScrollView) findViewById(R.id.scrollMain)).setOnScrollChangeListener(pause);
        ((ScrollView) findViewById(R.id.scrollProgress)).setOnScrollChangeListener(pause);
    }

    private void setMascotsScrollPaused(boolean paused) {
        ((PackMascotView) findViewById(R.id.mascotMain)).setScrollPaused(paused);
        ((PackMascotView) findViewById(R.id.mascotProgress)).setScrollPaused(paused);
    }

    private void selectTab(int tab) {
        int prev = currentTab;
        currentTab = tab;
        findViewById(R.id.pagePack).setVisibility(tab == TAB_PACK ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageRestore).setVisibility(tab == TAB_RESTORE ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageHistory).setVisibility(tab == TAB_HISTORY ? View.VISIBLE : View.GONE);
        findViewById(R.id.pageSettings).setVisibility(tab == TAB_SETTINGS ? View.VISIBLE : View.GONE);

        if (tab != prev) {
            View page = tab == TAB_PACK ? findViewById(R.id.pagePack)
                    : tab == TAB_RESTORE ? findViewById(R.id.pageRestore)
                    : tab == TAB_HISTORY ? findViewById(R.id.pageHistory)
                    : findViewById(R.id.pageSettings);
            UiAnim.slideInPage(page, tab > prev);
        }

        int accent = colorAttr(R.attr.appAccent);
        int soft = colorAttr(R.attr.appInkSoft);
        View[] pills = {findViewById(R.id.pillPack), findViewById(R.id.pillRestore),
                findViewById(R.id.pillHistory), findViewById(R.id.pillSettings)};
        ImageView[] icons = {findViewById(R.id.imgTabPack), findViewById(R.id.imgTabRestore),
                findViewById(R.id.imgTabHistory), findViewById(R.id.imgTabSettings)};
        for (int i = 0; i < 4; i++) {
            pills[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            if (i == tab && tab != prev) UiAnim.popIn(pills[i]);
            icons[i].setImageTintList(ColorStateList.valueOf(i == tab ? accent : soft));
        }
        if (tab == TAB_HISTORY) refreshHistory();
        if (tab == TAB_SETTINGS) refreshSettings();
    }

    // ------------------------------------------------------------------
    /** A full-width next-step button for empty states, in the
     *  same style as the layout buttons. */
    private Button emptyCta(String label, boolean primary,
                            View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(colorAttr(primary
                ? R.attr.appAccentInk : R.attr.appInk));
        b.setBackgroundResource(primary
                ? R.drawable.btn_primary : R.drawable.btn_soft);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> {
            Haptics.tick(v);
            listener.onClick(v);
        });
        UiAnim.pressable(b);
        return b;
    }

    // Pack tab wiring
    // ------------------------------------------------------------------

    private void wirePackTab() {
        findViewById(R.id.btnPackGameMain).setOnClickListener(v -> {
            Haptics.tick(v);
            chooseGameSource();
        });
        findViewById(R.id.btnGuidePack).setOnClickListener(v -> showGuide(false));
        findViewById(R.id.rowSourceGame).setOnClickListener(v -> chooseGameSource());
        findViewById(R.id.rowSourceFolder).setOnClickListener(v -> chooseFolderSource());
        findViewById(R.id.rowSourceBatch).setOnClickListener(v -> chooseBatchSource());
        findViewById(R.id.rowStyleSmallest).setOnClickListener(v -> {
            packStyleFast = false;
            updateStyleRows();
        });
        findViewById(R.id.rowStyleFast).setOnClickListener(v -> {
            packStyleFast = true;
            updateStyleRows();
        });
        findViewById(R.id.rowSplitNone).setOnClickListener(v -> {
            packSplitBytes = 0;
            updateSplitRows();
        });
        findViewById(R.id.rowSplit500).setOnClickListener(v -> {
            packSplitBytes = 500L * 1024 * 1024;
            updateSplitRows();
        });
        findViewById(R.id.rowSplit1g).setOnClickListener(v -> {
            packSplitBytes = 1024L * 1024 * 1024;
            updateSplitRows();
        });
        findViewById(R.id.rowSplit2g).setOnClickListener(v -> {
            packSplitBytes = 2L * 1024 * 1024 * 1024;
            updateSplitRows();
        });
        ((EditText) findViewById(R.id.etPackName)).addTextChangedListener(
                new SimpleWatcher() {
                    @Override
                    public void afterTextChanged(Editable s) {
                        updatePackDestLine();
                    }
                });
        findViewById(R.id.rowBatchScopeObb).setOnClickListener(v -> {
            batchScopePick = PackManifest.KIND_OBB;
            updateBatchScopeRows();
        });
        findViewById(R.id.rowBatchScopeData).setOnClickListener(v -> {
            batchScopePick = PackManifest.KIND_DATA;
            updateBatchScopeRows();
        });
        findViewById(R.id.rowBatchScopeBoth).setOnClickListener(v -> {
            batchScopePick = PackManifest.KIND_BOTH;
            updateBatchScopeRows();
        });
        findViewById(R.id.btnStartBatch).setOnClickListener(v -> startBatch());
        findViewById(R.id.btnGrant).setOnClickListener(v -> launchGrantPicker());
        findViewById(R.id.btnGrantSkip).setOnClickListener(v -> skipGrant());
        findViewById(R.id.btnPerm).setOnClickListener(v -> openAllFilesSettings());
        findViewById(R.id.btnBrowseUse).setOnClickListener(v -> useBrowsedFolder());
        findViewById(R.id.btnBrowseUp).setOnClickListener(v -> {
            if (browseDir != null && browseDir.getParentFile() != null) {
                openBrowser(browseDir.getParentFile());
            }
        });
        findViewById(R.id.btnDestChange).setOnClickListener(v -> {
            treePurpose = TREE_FOR_DEST;
            launchTreePicker(null);
        });
        findViewById(R.id.rowScopeObb).setOnClickListener(
                v -> pickScope(PackManifest.KIND_OBB));
        findViewById(R.id.rowScopeData).setOnClickListener(
                v -> pickScope(PackManifest.KIND_DATA));
        findViewById(R.id.rowScopeBoth).setOnClickListener(
                v -> pickScope(PackManifest.KIND_BOTH));
        findViewById(R.id.btnScopeContinue).setOnClickListener(v -> applyScopeChoice());
        findViewById(R.id.btnStartPack).setOnClickListener(v -> startPack());
        findViewById(R.id.btnResumePack).setOnClickListener(v -> resumeSavedJob());
        findViewById(R.id.btnDropPack).setOnClickListener(v -> confirmDropJob());
        packChoices = new GameChoices(
                findViewById(R.id.listGames), true);
        ((EditText) findViewById(R.id.etGamesSearch)).addTextChangedListener(
                new SimpleWatcher() {
                    @Override
                    public void afterTextChanged(Editable s) {
                        packChoices.setQuery(s.toString());
                    }
                });
    }

    /** Minimal TextWatcher: most pages only care about the end. */
    private abstract static class SimpleWatcher implements TextWatcher {
        @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
        @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
    }

    /** One tap on "Pack a game": when the remembered way in is
     *  ready, go straight to the game list; only ask for a way
     *  in when there is no working one yet. */
    private void chooseGameSource() {
        batchMode = false;
        startPackFlow();
    }

    private void startPackFlow() {
        hidePackSteps();
        accessPurpose = ACCESS_FOR_PACK;
        String mode = PrivAccess.mode(this);
        boolean ready = GuideLogic.accessReady(mode,
                PrivAccess.rootKnown(this),
                PrivAccess.MODE_SHIZUKU.equals(mode)
                        && PrivAccess.shizukuStatus(this)
                        == PrivAccess.ShizukuStatus.READY,
                hasAllFilesAccess(),
                grantUri(PackManifest.KIND_OBB) != null,
                grantUri(PackManifest.KIND_DATA) != null);
        if (!ready) {
            showAccessStep();
        } else if (PrivAccess.MODE_GRANT.equals(mode)) {
            startGrantFlow();
        } else {
            showGameChoices();
        }
    }

    /** "Pack several games": the same way in as one game, but
     *  the list that follows ticks games into a batch instead of
     *  picking one. */
    private void chooseBatchSource() {
        batchMode = true;
        batchSelected.clear();
        batchScopePick = PackManifest.KIND_BOTH;
        startPackFlow();
    }

    /** The folder-grant way in: direct paths when All Files Access
     *  is on, otherwise the guided grants (obb first, then data). */
    private void startGrantFlow() {
        hidePackSteps();
        if (hasAllFilesAccess()) {
            showGameChoices();
            return;
        }
        // Guided grants: obb first, then data.
        if (grantUri(PackManifest.KIND_OBB) == null) {
            showGrantStep(PackManifest.KIND_OBB, GRANT_FOR_PACK_OBB, false);
        } else if (grantUri(PackManifest.KIND_DATA) == null) {
            showGrantStep(PackManifest.KIND_DATA, GRANT_FOR_PACK_DATA, true);
        } else {
            showGameChoices();
        }
    }

    /** Shows the game choices on the Pack tab and (re)builds them
     *  from whichever way in is active right now. */
    private void showGameChoices() {
        gamesReturn = findViewById(R.id.sectionAccess).getVisibility()
                == View.VISIBLE ? 1 : 0;
        hidePackSteps();
        ((TextView) findViewById(R.id.tvGamesTitle)).setText(
                batchMode ? "Choose the games" : "Choose the game");
        findViewById(R.id.sectionBatchBar).setVisibility(
                batchMode ? View.VISIBLE : View.GONE);
        if (batchMode) {
            updateBatchScopeRows();
            updateBatchBar();
        }
        UiAnim.reveal(findViewById(R.id.sectionGames));
        scrollTo(R.id.sectionGames);
        packChoices.reload();
    }

    private void chooseFolderSource() {
        batchMode = false;
        selGameVersionName = "";
        selGameVersionCode = -1;
        hidePackSteps();
        if (hasAllFilesAccess()) {
            browsePurpose = BROWSE_FOR_SOURCE;
            openBrowser(Environment.getExternalStorageDirectory());
        } else {
            treePurpose = TREE_FOR_SOURCE;
            launchTreePicker(null);
        }
    }

    private void hidePackSteps() {
        findViewById(R.id.sectionAccess).setVisibility(View.GONE);
        findViewById(R.id.sectionGrant).setVisibility(View.GONE);
        findViewById(R.id.sectionPerm).setVisibility(View.GONE);
        findViewById(R.id.sectionBrowse).setVisibility(View.GONE);
        findViewById(R.id.sectionGames).setVisibility(View.GONE);
        findViewById(R.id.sectionScope).setVisibility(View.GONE);
        findViewById(R.id.sectionConfirmPack).setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------
    // Access setup (root / Shizuku / folder grant)
    // ------------------------------------------------------------------

    private void wireAccess() {
        findViewById(R.id.rowAccessRoot).setOnClickListener(v -> onPickRoot());
        findViewById(R.id.rowAccessShizuku).setOnClickListener(v -> onPickShizuku());
        findViewById(R.id.rowAccessGrant).setOnClickListener(v -> onPickGrant());
        findViewById(R.id.btnShizukuGuide).setOnClickListener(v -> showTutorial(true, null));
        findViewById(R.id.btnRootGuide).setOnClickListener(v -> showTutorial(false, null));
        findViewById(R.id.btnOpenShizuku).setOnClickListener(v -> openShizukuApp());
        findViewById(R.id.btnTutorialShizukuBack).setOnClickListener(v -> hideTutorials());
        findViewById(R.id.btnTutorialRootBack).setOnClickListener(v -> hideTutorials());
        findViewById(R.id.btnRootTry).setOnClickListener(v -> {
            hideTutorials();
            onPickRoot();
        });
        findViewById(R.id.btnRootShizukuGuide).setOnClickListener(v -> showTutorial(true, null));
    }

    private void showAccessStep() {
        UiAnim.reveal(findViewById(R.id.sectionAccess));
        scrollTo(R.id.sectionAccess);
        refreshAccessStatuses();
    }

    /**
     * Status line under each way in. The root line comes from the
     * remembered check and the Shizuku line from the last known
     * status — both are memory reads, so this is instant even on
     * resume. The live Shizuku check (package manager + binder)
     * then re-runs on the executor and only corrects the line if
     * the truth changed while the app was away.
     */
    private void refreshAccessStatuses() {
        String mode = PrivAccess.mode(this);

        Boolean root = PrivAccess.rootKnown(this);
        String rootStatus = root == null ? "Not checked yet — tap to check"
                : root ? "Available" : "Not found on this phone";
        if (PrivAccess.MODE_ROOT.equals(mode)) rootStatus += " · In use";
        ((TextView) findViewById(R.id.tvAccessRootStatus)).setText(rootStatus);

        setShizukuStatusText(PrivAccess.shizukuStatusCached(), mode);

        String grantStatus = "Tap to use the folder picker";
        if (PrivAccess.MODE_GRANT.equals(mode)) grantStatus = "In use — tap to pick folders";
        ((TextView) findViewById(R.id.tvAccessGrantStatus)).setText(grantStatus);

        if (executor != null) {
            executor.execute(() -> {
                PrivAccess.shizukuStatus(this);
                runOnUiThread(() -> {
                    if (findViewById(R.id.sectionAccess).getVisibility() == View.VISIBLE) {
                        setShizukuStatusText(PrivAccess.shizukuStatusCached(),
                                PrivAccess.mode(this));
                    }
                });
            });
        }
    }

    private void setShizukuStatusText(PrivAccess.ShizukuStatus status, String mode) {
        String text;
        if (status == null) {
            text = "Checking…";
        } else {
            switch (status) {
                case READY: text = "Ready"; break;
                case NEEDS_PERMISSION: text = "Tap, then Allow, to use it"; break;
                case NOT_RUNNING: text = "Needs setup — installed but not started"; break;
                default: text = "Not installed"; break;
            }
            if (PrivAccess.MODE_SHIZUKU.equals(mode)) text += " · In use";
        }
        ((TextView) findViewById(R.id.tvAccessShizukuStatus)).setText(text);
    }

    private void onPickGrant() {
        PrivAccess.setMode(this, PrivAccess.MODE_GRANT);
        refreshAccessStatuses();
        if (accessPurpose == ACCESS_FOR_EXTRACT) {
            accessPurpose = ACCESS_FOR_PACK;
            findViewById(R.id.sectionAccess).setVisibility(View.GONE);
            selectTab(TAB_RESTORE);
            startExtractGrantFlow();
            return;
        }
        if (accessPurpose == ACCESS_FOR_RESTORE) {
            accessPurpose = ACCESS_FOR_PACK;
            findViewById(R.id.sectionAccess).setVisibility(View.GONE);
            selectTab(TAB_RESTORE);
            // Back to the restore flow's own grant handling.
            grantKindWanted = restoreManifest != null ? restoreManifest.kind : "";
            if (PackManifest.KIND_BOTH.equals(grantKindWanted)) {
                grantKindWanted = grantUri(PackManifest.KIND_OBB) == null
                        ? PackManifest.KIND_OBB : PackManifest.KIND_DATA;
            }
            grantPurpose = GRANT_FOR_RESTORE;
            pendingRestoreStart = accessForRestoreStart;
            accessForRestoreStart = false;
            launchGrantPicker();
            return;
        }
        startGrantFlow();
    }

    private void onPickRoot() {
        toast("Checking root… if your root app asks, tap Allow.");
        executor.execute(() -> {
            boolean ok = PrivAccess.detectRoot(this);
            runOnUiThread(() -> {
                refreshAccessStatuses();
                if (ok) {
                    PrivAccess.setMode(this, PrivAccess.MODE_ROOT);
                    refreshAccessStatuses();
                    afterAccessChosen(PrivAccess.MODE_ROOT);
                } else {
                    showTutorial(false, "Root was not found on this phone. If it is "
                            + "rooted, open your root app and make sure Pack by CJVFX "
                            + "is not blocked, then try again. Or use Shizuku — it "
                            + "needs no root.");
                }
            });
        });
    }

    private void onPickShizuku() {
        switch (PrivAccess.shizukuStatus(this)) {
            case READY:
                PrivAccess.setMode(this, PrivAccess.MODE_SHIZUKU);
                refreshAccessStatuses();
                afterAccessChosen(PrivAccess.MODE_SHIZUKU);
                break;
            case NEEDS_PERMISSION:
                try {
                    Shizuku.requestPermission(REQ_SHIZUKU_PERM);
                } catch (Exception e) {
                    showTutorial(true, "Shizuku did not answer. Open the Shizuku app, "
                            + "check it is running, then try again.");
                }
                break;
            case NOT_RUNNING:
                showTutorial(true, "Shizuku is installed, but it is not started yet. "
                        + "Follow these steps to start it.");
                break;
            default:
                showTutorial(true, "Shizuku is not installed yet. Step 1 shows how "
                        + "to get it — it is free.");
                break;
        }
    }

    private void onShizukuPermissionResult(int grantResult) {
        refreshAccessStatuses();
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            PrivAccess.setMode(this, PrivAccess.MODE_SHIZUKU);
            refreshAccessStatuses();
            afterAccessChosen(PrivAccess.MODE_SHIZUKU);
        } else {
            toast("Shizuku permission was not given, so that way in stays closed.");
        }
    }

    /** A privileged way in was chosen and is ready: carry on with
     *  whatever the access screen was opened for. */
    private void afterAccessChosen(String mode) {
        if (accessPurpose == ACCESS_FOR_EXTRACT) {
            accessPurpose = ACCESS_FOR_PACK;
            findViewById(R.id.sectionAccess).setVisibility(View.GONE);
            selectTab(TAB_RESTORE);
            showExtractGames();
            return;
        }
        if (accessPurpose == ACCESS_FOR_RESTORE) {
            accessPurpose = ACCESS_FOR_PACK;
            findViewById(R.id.sectionAccess).setVisibility(View.GONE);
            selectTab(TAB_RESTORE);
            String kind = restoreManifest != null ? restoreManifest.kind : "";
            if (tryPrivRestoreDest(kind)) {
                showConfirmRestore();
                if (accessForRestoreStart) {
                    accessForRestoreStart = false;
                    startRestore();
                }
            }
            return;
        }
        showGameChoices();
    }

    /** Fills the restore destination from the chosen privileged
     *  mode when that mode is ready. Returns false when it is not,
     *  so the caller can fall back to grants and paths. */
    private boolean tryPrivRestoreDest(String kind) {
        if (restoreManifest == null) return false;
        if (!PackManifest.KIND_OBB.equals(kind) && !PackManifest.KIND_DATA.equals(kind)
                && !PackManifest.KIND_BOTH.equals(kind)) {
            return false;
        }
        String mode = PrivAccess.mode(this);
        boolean ready;
        if (PrivAccess.MODE_ROOT.equals(mode)) {
            ready = Boolean.TRUE.equals(PrivAccess.rootKnown(this));
        } else if (PrivAccess.MODE_SHIZUKU.equals(mode)) {
            ready = PrivAccess.shizukuStatus(this) == PrivAccess.ShizukuStatus.READY;
        } else {
            return false;
        }
        if (!ready) return false;
        File storage = Environment.getExternalStorageDirectory();
        restoreDestKind = mode;
        if (PackManifest.KIND_BOTH.equals(kind)) {
            restoreDestRef = new File(storage, "Android/obb").getAbsolutePath();
            restoreDestRef2 = new File(storage, "Android/data").getAbsolutePath();
            restoreDestLabel = "Android/obb/" + restoreManifest.packageName
                    + " and Android/data/" + restoreManifest.packageName;
            restoreDestInner = "";
        } else {
            restoreDestRef = new File(storage, "Android/" + kind).getAbsolutePath();
            restoreDestRef2 = "";
            restoreDestLabel = "Android/" + kind;
            restoreDestInner = restoreManifest.packageName;
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Tutorials
    // ------------------------------------------------------------------

    private void showTutorial(boolean shizuku, String note) {
        View view = findViewById(shizuku
                ? R.id.sectionTutorialShizuku : R.id.sectionTutorialRoot);
        TextView noteView = findViewById(shizuku
                ? R.id.tvShizukuTutorialNote : R.id.tvRootTutorialNote);
        if (note != null && !note.isEmpty()) {
            noteView.setText(note);
            noteView.setVisibility(View.VISIBLE);
        } else {
            noteView.setVisibility(View.GONE);
        }
        view.setVisibility(View.VISIBLE);
        UiAnim.fadeIn(view);
    }

    private void hideTutorials() {
        findViewById(R.id.sectionTutorialShizuku).setVisibility(View.GONE);
        findViewById(R.id.sectionTutorialRoot).setVisibility(View.GONE);
        refreshAccessStatuses();
    }

    private void openShizukuApp() {
        Intent launch = getPackageManager()
                .getLaunchIntentForPackage(PrivAccess.SHIZUKU_PACKAGE);
        if (launch != null) {
            startActivity(launch);
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("market://details?id=" + PrivAccess.SHIZUKU_PACKAGE)));
            return;
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://play.google.com/store/apps/details?id="
                            + PrivAccess.SHIZUKU_PACKAGE)));
        } catch (Exception ignored) {
            toast("Search the Play Store for “Shizuku” to install it.");
        }
    }

    // ------------------------------------------------------------------
    // Grants (SAF document trees over Android/obb and Android/data)
    // ------------------------------------------------------------------

    private String grantPrefKey(String kind) {
        return PackManifest.KIND_OBB.equals(kind) ? KEY_GRANT_OBB : KEY_GRANT_DATA;
    }

    private Uri grantUri(String kind) {
        String s = prefs.getString(grantPrefKey(kind), null);
        if (s == null) return null;
        Uri uri = Uri.parse(s);
        // The grant may have been revoked in system settings.
        for (UriPermissionShim p : persistedGrants()) {
            if (p.uri.equals(uri)) return uri;
        }
        return null;
    }

    private static final class UriPermissionShim {
        final Uri uri;

        UriPermissionShim(Uri uri) {
            this.uri = uri;
        }
    }

    private List<UriPermissionShim> persistedGrants() {
        List<UriPermissionShim> out = new ArrayList<>();
        for (android.content.UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            out.add(new UriPermissionShim(p.getUri()));
        }
        return out;
    }

    private void showGrantStep(String kind, int purpose, boolean skippable) {
        grantKindWanted = kind;
        grantPurpose = purpose;
        TextView title = findViewById(R.id.tvGrantTitle);
        TextView body = findViewById(R.id.tvGrantBody);
        if (PackManifest.KIND_OBB.equals(kind)) {
            title.setText("Allow the obb folder");
            body.setText("Games keep their biggest files in Android/obb. Android asks you to "
                    + "allow that folder yourself. The picker opens right at it — just tap "
                    + "\"Use this folder\", then \"Allow\".");
        } else {
            title.setText("Allow the data folder");
            body.setText("Some games keep files in Android/data instead. Allow that folder "
                    + "too, or skip this step if your games only use obb.");
        }
        findViewById(R.id.btnGrantSkip).setVisibility(skippable ? View.VISIBLE : View.GONE);
        UiAnim.reveal(findViewById(R.id.sectionGrant));
        scrollTo(R.id.sectionGrant);
    }

    private void skipGrant() {
        findViewById(R.id.sectionGrant).setVisibility(View.GONE);
        if (grantPurpose == GRANT_FOR_PACK_DATA) {
            showGameChoices();
        } else if (grantPurpose == GRANT_FOR_EXTRACT_DATA) {
            showExtractGames();
        }
    }

    private void launchGrantPicker() {
        String docId = "primary:Android/"
                + (PackManifest.KIND_OBB.equals(grantKindWanted) ? "obb" : "data");
        launchTreePicker(docId);
    }

    /** Opens the system folder picker. When docId is given, the
     *  picker starts at that folder and the result must be it. */
    private void launchTreePicker(String startDocId) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        if (startDocId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Uri tree = DocumentsContract.buildTreeDocumentUri(
                    "com.android.externalstorage.documents", startDocId);
            Uri initial = DocumentsContract.buildDocumentUriUsingTree(tree, startDocId);
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initial);
        }
        if (intent.resolveActivity(getPackageManager()) == null) {
            // No picker on this phone: fall back to asking for All
            // Files Access and using direct paths.
            findViewById(R.id.sectionGrant).setVisibility(View.GONE);
            permPurpose = treePurpose == TREE_FOR_RESTORE_DEST
                    || treePurpose == TREE_FOR_RESTORE_START
                    ? BROWSE_FOR_RESTORE
                    : treePurpose == TREE_FOR_EXTRACT_DEST
                            ? BROWSE_FOR_EXTRACT_DEST
                            : BROWSE_FOR_SOURCE;
            selectTab(TAB_PACK);
            UiAnim.reveal(findViewById(R.id.sectionPerm));
            scrollTo(R.id.sectionPerm);
            return;
        }
        startActivityForResult(intent, startDocId != null ? REQ_GRANT : REQ_TREE);
    }

    private void openAllFilesSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent intent = new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        } catch (Exception ignored) {
            toast("Open Settings and allow All Files Access for Pack by CJVFX.");
        }
    }

    private boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------------
    // Game choices: installed apps that really have data files
    // ------------------------------------------------------------------

    /**
     * One game the user can pick: an installed app (name + icon
     * from the system) that also has a folder under Android/obb
     * and/or Android/data, found through whichever way in is
     * active. Folder sizes are filled in afterwards, one game at a
     * time, so the list never waits on counting.
     */
    private static final class GameChoice {
        String pkg;
        String label = "";
        ApplicationInfo appInfo;
        String accessKind = "";     // "path", "root", "shizuku" or "saf-tree"
        boolean hasObb;
        boolean hasData;
        String obbRef = "";
        String dataRef = "";
        long obbSize = -1;
        long dataSize = -1;
        boolean expanded;           // extract list: show both folders
        // The installed version, read with the label in gather():
        // recorded in game packs, and shown in the pack's name.
        String versionName = "";
        long versionCode = -1;

        long totalSize() {
            long t = 0;
            if (obbSize > 0) t += obbSize;
            if (dataSize > 0) t += dataSize;
            return t;
        }

        boolean sizesKnown() {
            return (!hasObb || obbSize >= 0) && (!hasData || dataSize >= 0);
        }
    }

    /**
     * The choices list itself, used twice: picking what to pack,
     * and picking the game folder a ZIP is extracted into. Rows
     * show the app's icon and name, its package name small, OBB /
     * Data badges, and the folders' total size once counted.
     * Biggest first; the search field filters by app name.
     */
    private final class GameChoices {
        private final LinearLayout container;
        private final boolean forPack;
        private List<GameChoice> choices;
        private String loadError;
        private String query = "";
        private int token;
        private String lastSignature;

        GameChoices(LinearLayout container, boolean forPack) {
            this.container = container;
            this.forPack = forPack;
        }

        void setQuery(String q) {
            query = q != null ? q.trim().toLowerCase(Locale.US) : "";
            render();
        }

        /**
         * What the list was gathered through: the access mode,
         * the two folder grants, and All Files Access. When none
         * of that changed, the last list (with its counted sizes)
         * is still the truth and is shown at once.
         */
        private String signature() {
            return PrivAccess.mode(MainActivity.this)
                    + "|" + prefs.getString(grantPrefKey(PackManifest.KIND_OBB), "")
                    + "|" + prefs.getString(grantPrefKey(PackManifest.KIND_DATA), "")
                    + "|" + hasAllFilesAccess();
        }

        void reload() {
            String sig = signature();
            if (choices != null && sig.equals(lastSignature)) {
                // Coming back to the list: show what is already
                // known, instantly, and re-check quietly behind
                // the scenes — never a blocking rebuild, never a
                // flash of "Looking for games…" on return.
                render();
                silentRefresh(sig);
                return;
            }
            lastSignature = sig;
            final int t = ++token;
            choices = null;
            loadError = null;
            render();
            executor.execute(() -> {
                StringBuilder err = new StringBuilder();
                List<GameChoice> found = gather(err);
                runOnUiThread(() -> {
                    if (t != token) return;
                    choices = found;
                    if (found.isEmpty() && err.length() > 0) loadError = err.toString();
                    render();
                    loadSizes(t, found);
                });
            });
        }

        /** Re-gathers in the background and swaps the list in
         *  only if something really changed; sizes already
         *  counted are carried over, so nothing is recounted
         *  without a reason and nothing flickers. */
        private void silentRefresh(String sig) {
            final int t = ++token;
            final List<GameChoice> old = choices;
            executor.execute(() -> {
                StringBuilder err = new StringBuilder();
                List<GameChoice> found = gather(err);
                runOnUiThread(() -> {
                    if (t != token || choices != old) return;
                    if (!sig.equals(signature())) return;
                    if (found.isEmpty() && err.length() > 0 && !old.isEmpty()) {
                        return;   // a failed re-check never blanks a good list
                    }
                    if (sameGames(old, found)) {
                        loadSizes(t, choices);   // finish any pending counts
                        return;
                    }
                    carrySizes(old, found);
                    choices = found;
                    render();
                    loadSizes(t, found);
                });
            });
        }

        private boolean sameGames(List<GameChoice> a, List<GameChoice> b) {
            if (a == null || b == null || a.size() != b.size()) return false;
            for (GameChoice x : a) {
                GameChoice y = null;
                for (GameChoice c : b) {
                    if (c.pkg.equals(x.pkg)) { y = c; break; }
                }
                if (y == null || y.hasObb != x.hasObb || y.hasData != x.hasData
                        || !y.accessKind.equals(x.accessKind)
                        || !y.obbRef.equals(x.obbRef)
                        || !y.dataRef.equals(x.dataRef)) {
                    return false;
                }
            }
            return true;
        }

        private void carrySizes(List<GameChoice> old, List<GameChoice> fresh) {
            for (GameChoice c : fresh) {
                for (GameChoice o : old) {
                    if (!o.pkg.equals(c.pkg)) continue;
                    if (c.hasObb && o.hasObb && o.obbRef.equals(c.obbRef)) {
                        c.obbSize = o.obbSize;
                    }
                    if (c.hasData && o.hasData && o.dataRef.equals(c.dataRef)) {
                        c.dataSize = o.dataSize;
                    }
                }
            }
        }

        /** Folders first (through the active way in), then keep
         *  only the ones that are still installed apps. */
        private List<GameChoice> gather(StringBuilder err) {
            Map<String, GameChoice> byPkg = new LinkedHashMap<>();
            String mode = PrivAccess.mode(MainActivity.this);
            File storage = Environment.getExternalStorageDirectory();
            try {
                if (PrivAccess.isPrivileged(mode)) {
                    PrivBackend backend = PrivAccess.backendFor(MainActivity.this, mode);
                    gatherPriv(backend, new File(storage, "Android/obb").getAbsolutePath(),
                            true, mode, byPkg);
                    gatherPriv(backend, new File(storage, "Android/data").getAbsolutePath(),
                            false, mode, byPkg);
                } else if (hasAllFilesAccess()) {
                    gatherPath(new File(storage, "Android/obb"), true, byPkg);
                    gatherPath(new File(storage, "Android/data"), false, byPkg);
                } else {
                    Uri obb = grantUri(PackManifest.KIND_OBB);
                    if (obb != null) gatherTree(obb, true, byPkg);
                    Uri data = grantUri(PackManifest.KIND_DATA);
                    if (data != null) gatherTree(data, false, byPkg);
                }
            } catch (Exception e) {
                err.append(e.getMessage() != null ? e.getMessage()
                        : "The game folders could not be read.");
            }
            PackageManager pm = getPackageManager();
            Map<String, ApplicationInfo> installed = new HashMap<>();
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                installed.put(ai.packageName, ai);
            }
            List<GameChoice> out = new ArrayList<>();
            for (GameChoice c : byPkg.values()) {
                ApplicationInfo ai = installed.get(c.pkg);
                if (ai == null) continue;   // a leftover folder, not a game
                if ((ai.flags & (ApplicationInfo.FLAG_SYSTEM
                        | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) {
                    continue;   // a system app, not a game the user installed
                }
                c.appInfo = ai;
                c.label = pm.getApplicationLabel(ai).toString();
                try {
                    android.content.pm.PackageInfo pi = pm.getPackageInfo(c.pkg, 0);
                    c.versionName = pi.versionName != null ? pi.versionName : "";
                    c.versionCode = pi.getLongVersionCode();
                } catch (Exception ignored) {
                }
                out.add(c);
            }
            return out;
        }

        private GameChoice choiceFor(Map<String, GameChoice> byPkg, String pkg,
                                     String accessKind) {
            GameChoice c = byPkg.get(pkg);
            if (c == null) {
                c = new GameChoice();
                c.pkg = pkg;
                c.accessKind = accessKind;
                byPkg.put(pkg, c);
            }
            return c;
        }

        private void gatherPath(File root, boolean obb, Map<String, GameChoice> byPkg) {
            File[] children = root.listFiles();
            if (children == null) return;
            for (File child : children) {
                if (!child.isDirectory() || child.getName().startsWith(".")) continue;
                GameChoice c = choiceFor(byPkg, child.getName(), "path");
                if (obb) { c.hasObb = true; c.obbRef = child.getAbsolutePath(); }
                else { c.hasData = true; c.dataRef = child.getAbsolutePath(); }
            }
        }

        private void gatherPriv(PrivBackend backend, String dir, boolean obb,
                                String mode, Map<String, GameChoice> byPkg) {
            try {
                for (PrivProtocol.Node node : backend.list(dir)) {
                    if (!node.directory || node.name.startsWith(".")) continue;
                    GameChoice c = choiceFor(byPkg, node.name, mode);
                    String ref = dir + "/" + node.name;
                    if (obb) { c.hasObb = true; c.obbRef = ref; }
                    else { c.hasData = true; c.dataRef = ref; }
                }
            } catch (Exception ignored) {
                // A missing or unreadable root folder just means
                // no games of this kind; the other kind may answer.
            }
        }

        private void gatherTree(Uri treeUri, boolean obb, Map<String, GameChoice> byPkg) {
            String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, rootDocId);
            try (Cursor c = getContentResolver().query(childrenUri,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE},
                    null, null, null)) {
                if (c == null) return;
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (name == null || name.startsWith(".")
                            || !DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        continue;
                    }
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    GameChoice choice = choiceFor(byPkg, name, "saf-tree");
                    if (obb) { choice.hasObb = true; choice.obbRef = docUri.toString(); }
                    else { choice.hasData = true; choice.dataRef = docUri.toString(); }
                }
            } catch (Exception ignored) {
            }
        }

        /** Counts each game's folders on the executor and fills
         *  the sizes in as they land; the list re-sorts itself. */
        private void loadSizes(int t, List<GameChoice> list) {
            executor.execute(() -> {
                for (GameChoice c : list) {
                    if (t != token) return;
                    if (c.hasObb && c.obbSize < 0) c.obbSize = sizeOf(c.accessKind, c.obbRef);
                    if (c.hasData && c.dataSize < 0) c.dataSize = sizeOf(c.accessKind, c.dataRef);
                    runOnUiThread(() -> {
                        if (t == token && choices == list) render();
                    });
                }
            });
        }

        private long sizeOf(String kind, String ref) {
            try {
                long total = 0;
                for (Packer.SourceFile f : buildSourceFor(kind, ref).list()) {
                    if (!f.directory) total += f.size;
                }
                return total;
            } catch (Exception e) {
                return 0;
            }
        }

        void render() {
            container.removeAllViews();
            if (choices == null) {
                message("Looking for games with data files…");
                return;
            }
            List<GameChoice> show = new ArrayList<>();
            for (GameChoice c : choices) {
                if (query.isEmpty()
                        || c.label.toLowerCase(Locale.US).contains(query)
                        || c.pkg.toLowerCase(Locale.US).contains(query)) {
                    show.add(c);
                }
            }
            show.sort((a, b) -> {
                int bySize = Long.compare(sortSize(b), sortSize(a));
                return bySize != 0 ? bySize : a.label.compareToIgnoreCase(b.label);
            });
            if (show.isEmpty()) {
                int action = GuideLogic.gamesEmptyAction(
                        !query.isEmpty(), loadError != null, forPack);
                if (!query.isEmpty()) {
                    message("No games match your search. "
                            + "Check the spelling, or clear the search "
                            + "to see every game again.");
                } else if (loadError != null) {
                    message(loadError);
                } else {
                    message(forPack
                            ? "No games with data files were found here. "
                                    + "The game may keep its files "
                                    + "somewhere else, or it has not "
                                    + "downloaded them yet."
                            : "No games with data files were found here. "
                                    + "You can still put the files into "
                                    + "any folder you choose.");
                }
                container.addView(emptyCta(
                        GuideLogic.emptyLabel(action, false, false), true,
                        v -> onGamesEmptyAction(action)));
                return;
            }
            boolean first = true;
            for (GameChoice c : show) {
                if (!first) container.addView(hairline());
                first = false;
                container.addView(choiceRow(c));
                if (!forPack && c.expanded && c.hasObb && c.hasData) {
                    container.addView(extractSubRow(c, true));
                    container.addView(extractSubRow(c, false));
                }
            }
        }

        private long sortSize(GameChoice c) {
            return c.sizesKnown() ? c.totalSize() : -1;
        }

        boolean hasExpanded() {
            if (choices == null) return false;
            for (GameChoice c : choices) {
                if (c.expanded) return true;
            }
            return false;
        }

        void collapseExpanded() {
            if (choices != null) {
                for (GameChoice c : choices) c.expanded = false;
            }
            render();
        }

        private void onGamesEmptyAction(int action) {
            if (action == GuideLogic.CLEAR_SEARCH) {
                ((EditText) findViewById(forPack
                        ? R.id.etGamesSearch
                        : R.id.etExtractGamesSearch)).setText("");
            } else if (action == GuideLogic.CHANGE_WAY_IN) {
                accessPurpose = forPack
                        ? ACCESS_FOR_PACK : ACCESS_FOR_EXTRACT;
                selectTab(TAB_PACK);
                hidePackSteps();
                showAccessStep();
            } else if (forPack) {
                chooseFolderSource();
            } else if (hasAllFilesAccess()) {
                browsePurpose = BROWSE_FOR_EXTRACT_DEST;
                openBrowser(Environment.getExternalStorageDirectory());
            } else {
                treePurpose = TREE_FOR_EXTRACT_DEST;
                launchTreePicker(null);
            }
        }

        private void message(String text) {
            TextView tv = new TextView(MainActivity.this);
            tv.setText(text);
            tv.setTextColor(colorAttr(R.attr.appInkSoft));
            tv.setTextSize(14);
            tv.setPadding(0, dp(10), 0, dp(6));
            container.addView(tv);
        }

        private View hairline() {
            View line = new View(MainActivity.this);
            line.setBackgroundColor(colorAttr(R.attr.appLine));
            line.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1));
            return line;
        }

        private View choiceRow(GameChoice c) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClickable(true);
            row.setFocusable(true);
            row.setPadding(0, dp(10), 0, dp(10));

            ImageView icon = new ImageView(MainActivity.this);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(40), dp(40));
            iconLp.setMarginEnd(dp(12));
            icon.setLayoutParams(iconLp);
            bindIcon(icon, c);
            row.addView(icon);

            LinearLayout col = new LinearLayout(MainActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView name = new TextView(MainActivity.this);
            name.setText(c.label);
            name.setTextColor(colorAttr(R.attr.appInk));
            name.setTextSize(16);
            col.addView(name);
            TextView pkg = new TextView(MainActivity.this);
            pkg.setText(c.pkg);
            pkg.setTextColor(colorAttr(R.attr.appInkSoft));
            pkg.setTextSize(12);
            col.addView(pkg);

            LinearLayout chips = new LinearLayout(MainActivity.this);
            chips.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            chipsLp.topMargin = dp(5);
            chips.setLayoutParams(chipsLp);
            if (c.hasObb) chips.addView(chip("OBB"));
            if (c.hasData) chips.addView(chip("Data"));
            View spacer = new View(MainActivity.this);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            chips.addView(spacer);
            TextView size = new TextView(MainActivity.this);
            size.setText(c.sizesKnown()
                    ? Friendly.formatBytes(c.totalSize()) : "Counting…");
            size.setTextColor(colorAttr(R.attr.appInkSoft));
            size.setTextSize(13);
            chips.addView(size);
            col.addView(chips);
            row.addView(col);

            if (forPack && batchMode) {
                // Batch picking: a tick box at the end of the row.
                // The row itself takes the tap; the box only shows
                // the state, so the whole row stays one big target.
                android.widget.CheckBox box = new android.widget.CheckBox(MainActivity.this);
                box.setChecked(batchSelected.contains(c.pkg));
                box.setClickable(false);
                box.setFocusable(false);
                LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                boxLp.gravity = android.view.Gravity.CENTER_VERTICAL;
                box.setLayoutParams(boxLp);
                row.addView(box);
            }

            row.setOnClickListener(v -> onChoicePicked(c));
            UiAnim.pressable(row);
            return row;
        }

        /** A destination row under a game that has both folders
         *  (extract list only): the user says which folder the
         *  ZIP's files belong in. */
        private View extractSubRow(GameChoice c, boolean obb) {
            LinearLayout row = new LinearLayout(MainActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClickable(true);
            row.setFocusable(true);
            row.setPadding(dp(52), dp(9), 0, dp(9));
            TextView label = new TextView(MainActivity.this);
            label.setText(obb ? "Into its OBB folder" : "Into its Data folder");
            label.setTextColor(colorAttr(R.attr.appAccent));
            label.setTextSize(15);
            label.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(label);
            long size = obb ? c.obbSize : c.dataSize;
            if (size >= 0) {
                TextView sizeView = new TextView(MainActivity.this);
                sizeView.setText(Friendly.formatBytes(size));
                sizeView.setTextColor(colorAttr(R.attr.appInkSoft));
                sizeView.setTextSize(13);
                row.addView(sizeView);
            }
            row.setOnClickListener(v -> setExtractDest(c.accessKind,
                    obb ? c.obbRef : c.dataRef,
                    "Android/" + (obb ? "obb" : "data") + "/" + c.pkg, ""));
            UiAnim.pressable(row);
            return row;
        }

        private void onChoicePicked(GameChoice c) {
            if (forPack) {
                if (batchMode) {
                    // Ticking, not picking: the row joins or
                    // leaves the batch, and the bar counts it.
                    if (batchSelected.contains(c.pkg)) {
                        batchSelected.remove(c.pkg);
                    } else {
                        batchSelected.add(c.pkg);
                    }
                    render();
                    updateBatchBar();
                    return;
                }
                selGameVersionName = c.versionName;
                selGameVersionCode = c.versionCode;
                if (c.hasObb && c.hasData) {
                    showScopeChoice(c);
                } else if (c.hasObb) {
                    selScopeNote = "This game only has an OBB folder.";
                    selectSource(c.accessKind, c.obbRef,
                            PackManifest.KIND_OBB, c.pkg, c.label);
                } else {
                    selScopeNote = "This game only has a Data folder.";
                    selectSource(c.accessKind, c.dataRef,
                            PackManifest.KIND_DATA, c.pkg, c.label);
                }
                return;
            }
            if (c.hasObb && c.hasData) {
                c.expanded = !c.expanded;
                render();
            } else if (c.hasObb) {
                setExtractDest(c.accessKind, c.obbRef, "Android/obb/" + c.pkg, "");
            } else {
                setExtractDest(c.accessKind, c.dataRef, "Android/data/" + c.pkg, "");
            }
        }
    }

    private TextView chip(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTextColor(colorAttr(R.attr.appInk));
        t.setBackgroundResource(R.drawable.seg_track);
        t.setPadding(dp(8), dp(2), dp(8), dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(6));
        t.setLayoutParams(lp);
        return t;
    }

    /** The app's own icon, loaded off the UI thread and cached;
     *  a letter tile stands in until (or unless) it arrives. */
    private void bindIcon(ImageView view, GameChoice c) {
        view.setTag(c.pkg);
        Drawable cached = iconCache.get(c.pkg);
        if (cached != null) {
            view.setImageDrawable(cached);
            return;
        }
        view.setImageBitmap(letterTile(c.label));
        executor.execute(() -> {
            try {
                Drawable d = getPackageManager().getApplicationIcon(c.appInfo);
                iconCache.put(c.pkg, d);
                runOnUiThread(() -> {
                    if (c.pkg.equals(view.getTag())) view.setImageDrawable(d);
                });
            } catch (Exception ignored) {
            }
        });
    }

    private Bitmap letterTile(String label) {
        String letter = label == null || label.isEmpty()
                ? "?" : label.substring(0, 1).toUpperCase(Locale.US);
        Bitmap cached = tileCache.get(letter);
        if (cached != null) return cached;
        int s = dp(40);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(colorAttr(R.attr.appAccent));
        canvas.drawRoundRect(0, 0, s, s, dp(10), dp(10), p);
        p.setColor(0xFFFFFFFF);
        p.setTextSize(dp(20));
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        canvas.drawText(letter, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p);
        tileCache.put(letter, b);
        return b;
    }

    // ------------------------------------------------------------------
    // Folder browser (direct paths)
    // ------------------------------------------------------------------

    private void openBrowser(File dir) {
        if (findViewById(R.id.sectionBrowse).getVisibility() != View.VISIBLE
                || browsePurpose != browseRootPurpose) {
            browseRoot = dir;
            browseRootPurpose = browsePurpose;
        }
        // The browser card lives on the Pack page (like the
        // access and grant cards), whichever flow opened it.
        if (currentTab != TAB_PACK) selectTab(TAB_PACK);
        browseDir = dir;
        ((TextView) findViewById(R.id.tvBrowsePath)).setText(dir.getAbsolutePath());
        LinearLayout list = findViewById(R.id.listBrowse);
        list.removeAllViews();
        boolean wantZips = browsePurpose == BROWSE_FOR_ZIP;
        boolean wantPacks = browsePurpose == BROWSE_FOR_PACK;
        File[] children = dir.listFiles();
        List<File> dirs = new ArrayList<>();
        List<File> zips = new ArrayList<>();
        if (children != null) {
            for (File f : children) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory()) {
                    dirs.add(f);
                } else if (wantZips && f.getName().toLowerCase(Locale.US).endsWith(".zip")) {
                    zips.add(f);
                } else if (wantPacks && (f.getName().endsWith(".ziijhaypack.zip")
                        || SplitPack.isPartFileName(f.getName())
                        || SplitPack.isIndexFileName(f.getName()))) {
                    zips.add(f);
                }
            }
        }
        dirs.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        zips.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File d : dirs) {
            TextView row = new TextView(this);
            row.setText(d.getName());
            row.setTextColor(colorAttr(R.attr.appInk));
            row.setTextSize(16);
            row.setClickable(true);
            row.setFocusable(true);
            row.setPadding(0, dp(8), 0, dp(8));
            row.setOnClickListener(v -> openBrowser(d));
            UiAnim.pressable(row);
            list.addView(row);
            View line = new View(this);
            line.setBackgroundColor(colorAttr(R.attr.appLine));
            list.addView(line, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        for (File z : zips) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClickable(true);
            row.setFocusable(true);
            row.setPadding(0, dp(8), 0, dp(8));
            TextView name = new TextView(this);
            name.setText(z.getName());
            name.setTextColor(colorAttr(R.attr.appInk));
            name.setTextSize(16);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(name);
            TextView size = new TextView(this);
            size.setText(Friendly.formatBytes(z.length()));
            size.setTextColor(colorAttr(R.attr.appInkSoft));
            size.setTextSize(13);
            row.addView(size);
            row.setOnClickListener(v -> {
                if (wantPacks) chooseBrowsedPack(z);
                else chooseZipFile(z);
            });
            UiAnim.pressable(row);
            list.addView(row);
            View line = new View(this);
            line.setBackgroundColor(colorAttr(R.attr.appLine));
            list.addView(line, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        if (dirs.isEmpty() && zips.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(wantPacks
                    ? "No packs in this folder yet. Packs you make "
                            + "are saved where you chose on the pack "
                            + "screen — or pick a pack file directly."
                    : wantZips ? "No folders or ZIP files inside "
                            + "this one. Go up, or pick a ZIP file "
                            + "directly."
                    : "No folders inside this one.");
            empty.setTextColor(colorAttr(R.attr.appInkSoft));
            empty.setTextSize(14);
            empty.setPadding(0, dp(10), 0, dp(6));
            list.addView(empty);
            if (wantPacks || wantZips) {
                list.addView(emptyCta(GuideLogic.emptyLabel(
                        GuideLogic.CHOOSE_FILE, wantPacks, wantZips),
                        true, v -> {
                            if (wantPacks) {
                                restoreFlow = FLOW_RESTORE;
                                launchPackPicker(REQ_PICK_PACK);
                            } else {
                                Intent intent = new Intent(
                                        Intent.ACTION_OPEN_DOCUMENT);
                                intent.addCategory(
                                        Intent.CATEGORY_OPENABLE);
                                intent.setType("*/*");
                                startActivityForResult(intent,
                                        REQ_PICK_ZIP);
                            }
                        }));
            }
            if (dir.getParentFile() != null) {
                list.addView(emptyCta(GuideLogic.emptyLabel(
                        GuideLogic.GO_UP, wantPacks, wantZips),
                        !(wantPacks || wantZips),
                        v -> openBrowser(dir.getParentFile())));
            }
        }
        Button use = findViewById(R.id.btnBrowseUse);
        use.setVisibility(wantZips || wantPacks ? View.GONE : View.VISIBLE);
        use.setText(browsePurpose == BROWSE_FOR_RESTORE ? "Put files back here"
                : browsePurpose == BROWSE_FOR_EXTRACT_DEST ? "Extract the files here"
                : "Use this folder");
        UiAnim.reveal(findViewById(R.id.sectionBrowse));
        scrollTo(R.id.sectionBrowse);
    }

    private void useBrowsedFolder() {
        if (browseDir == null) return;
        findViewById(R.id.sectionBrowse).setVisibility(View.GONE);
        if (browsePurpose == BROWSE_FOR_RESTORE) {
            restoreDestKind = "path";
            restoreDestRef = browseDir.getAbsolutePath();
            restoreDestRef2 = "";
            restoreDestLabel = browseDir.getAbsolutePath();
            restoreDestInner = "";
            showConfirmRestore();
        } else if (browsePurpose == BROWSE_FOR_EXTRACT_DEST) {
            setExtractDest("path", browseDir.getAbsolutePath(),
                    browseDir.getAbsolutePath(), "");
        } else {
            selScopeNote = "";
            selGameVersionName = "";
            selGameVersionCode = -1;
            selectSource("path", browseDir.getAbsolutePath(),
                    PackManifest.KIND_FOLDER, "", browseDir.getName());
        }
    }

    // ------------------------------------------------------------------
    // Source selection + confirm pack
    // ------------------------------------------------------------------

    private void selectSource(String sourceKind, String sourceRef, String kind,
                              String packageName, String title) {
        showConfirmPack(sourceKind, sourceRef, "", kind, packageName, title);
    }

    /** A game with files in obb AND data: both folders go into
     *  the one pack (see CombinedSource). */
    private void selectCombinedSource(GameChoice c) {
        showConfirmPack(c.accessKind, c.obbRef, c.dataRef,
                PackManifest.KIND_BOTH, c.pkg, c.label);
    }

    /** A game with files in obb AND data: before packing, the
     *  user says what goes into the pack — the OBB folder only,
     *  the Data folder only, or both folders (preselected). Each
     *  option shows its total size. */
    private void showScopeChoice(GameChoice c) {
        scopeChoice = c;
        scopePick = PackManifest.KIND_BOTH;
        hidePackSteps();
        ((TextView) findViewById(R.id.tvScopeTitle)).setText(c.label);
        updateScopeRows();
        UiAnim.reveal(findViewById(R.id.sectionScope));
        scrollTo(R.id.sectionScope);
        if (c.obbSize < 0 || c.dataSize < 0) {
            executor.execute(() -> {
                if (c.hasObb && c.obbSize < 0) {
                    c.obbSize = sourceBytes(c.accessKind, c.obbRef);
                }
                if (c.hasData && c.dataSize < 0) {
                    c.dataSize = sourceBytes(c.accessKind, c.dataRef);
                }
                runOnUiThread(() -> {
                    if (scopeChoice == c) updateScopeRows();
                });
            });
        }
    }

    private void pickScope(String kind) {
        scopePick = kind;
        updateScopeRows();
    }

    private void updateScopeRows() {
        GameChoice c = scopeChoice;
        if (c == null) return;
        setScopeRow(R.id.rowScopeObb, R.id.tvScopeObbName, R.id.tvScopeObbSize,
                c.obbSize, PackManifest.KIND_OBB.equals(scopePick));
        setScopeRow(R.id.rowScopeData, R.id.tvScopeDataName, R.id.tvScopeDataSize,
                c.dataSize, PackManifest.KIND_DATA.equals(scopePick));
        long both = c.obbSize >= 0 && c.dataSize >= 0
                ? c.obbSize + c.dataSize : -1;
        setScopeRow(R.id.rowScopeBoth, R.id.tvScopeBothName, R.id.tvScopeBothSize,
                both, PackManifest.KIND_BOTH.equals(scopePick));
    }

    private void setScopeRow(int rowId, int nameId, int sizeId,
                             long bytes, boolean selected) {
        findViewById(rowId).setBackgroundResource(selected
                ? R.drawable.seg_selected : R.drawable.seg_track);
        ((TextView) findViewById(nameId)).setTypeface(
                selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        ((TextView) findViewById(sizeId)).setText(bytes >= 0
                ? Friendly.formatBytes(bytes) : "Counting…");
    }

    /** Continue from the scope choice: pack only what was picked. */
    private void applyScopeChoice() {
        GameChoice c = scopeChoice;
        if (c == null) return;
        if (PackManifest.KIND_OBB.equals(scopePick)) {
            selScopeNote = "Packing: OBB only";
            selectSource(c.accessKind, c.obbRef,
                    PackManifest.KIND_OBB, c.pkg, c.label);
        } else if (PackManifest.KIND_DATA.equals(scopePick)) {
            selScopeNote = "Packing: Data only";
            selectSource(c.accessKind, c.dataRef,
                    PackManifest.KIND_DATA, c.pkg, c.label);
        } else {
            selScopeNote = "Packing: both folders (OBB and Data)";
            selectCombinedSource(c);
        }
    }

    /** Total bytes of the files in one folder, counted off the
     *  UI thread; 0 when the folder cannot be read. */
    private long sourceBytes(String sourceKind, String sourceRef) {
        try {
            long total = 0;
            for (Packer.SourceFile f : buildSourceFor(sourceKind, sourceRef).list()) {
                if (!f.directory) total += f.size;
            }
            return total;
        } catch (Exception e) {
            return 0;
        }
    }

    private void showConfirmPack(String sourceKind, String sourceRef, String sourceRef2,
                                 String kind, String packageName, String title) {
        confirmPackReturn = findViewById(R.id.sectionScope).getVisibility()
                == View.VISIBLE ? 3
                : findViewById(R.id.sectionGames).getVisibility()
                        == View.VISIBLE ? 2 : 0;
        selSourceKind = sourceKind;
        selSourceRef = sourceRef;
        selSourceRef2 = sourceRef2 != null ? sourceRef2 : "";
        selKind = kind;
        selPackage = packageName != null ? packageName : "";
        selTitle = title != null ? title : "folder";
        findViewById(R.id.sectionGames).setVisibility(View.GONE);
        findViewById(R.id.sectionGrant).setVisibility(View.GONE);
        findViewById(R.id.sectionScope).setVisibility(View.GONE);

        TextView titleView = findViewById(R.id.tvConfirmPackTitle);
        TextView bodyView = findViewById(R.id.tvConfirmPackBody);
        titleView.setText(selTitle);
        TextView scopeView = findViewById(R.id.tvConfirmPackScope);
        if (selScopeNote != null && !selScopeNote.isEmpty()) {
            scopeView.setText(selScopeNote);
            scopeView.setVisibility(View.VISIBLE);
        } else {
            scopeView.setVisibility(View.GONE);
        }
        bodyView.setText("Counting the files…");
        // The pack's name: the game's name and version, ready to
        // edit. The version also rides in the pack itself, so a
        // restore years later can still warn about a mismatch.
        String prefill = selTitle;
        if (!selPackage.isEmpty() && selGameVersionName != null
                && !selGameVersionName.isEmpty()) {
            prefill = selTitle + " — " + selGameVersionName;
        }
        ((EditText) findViewById(R.id.etPackName)).setText(prefill);
        packStyleFast = false;
        packSplitBytes = 0;
        updateStyleRows();
        updateSplitRows();
        UiAnim.reveal(findViewById(R.id.sectionConfirmPack));
        scrollTo(R.id.sectionConfirmPack);

        final int token = ++countToken;
        executor.execute(() -> {
            long total = 0;
            int count = 0;
            try {
                Packer.Source source = buildAnySource(
                        sourceKind, sourceRef, selSourceRef2, selPackage);
                for (Packer.SourceFile f : source.list()) {
                    if (!f.directory) {
                        count++;
                        total += f.size;
                    }
                }
            } catch (Exception ignored) {
            }
            final int fileCount = count;
            final long totalBytes = total;
            runOnUiThread(() -> {
                if (token != countToken) return;
                if (fileCount == 0) {
                    bodyView.setText("This folder looks empty, so there is nothing to pack.");
                    findViewById(R.id.btnStartPack).setEnabled(false);
                } else {
                    bodyView.setText(fileCount + (fileCount == 1 ? " file" : " files")
                            + " · " + Friendly.formatBytes(totalBytes)
                            + "\nFiles that can shrink will be squeezed. Files that are "
                            + "already squeezed are kept as they are, so no time or battery "
                            + "is wasted on them.");
                    findViewById(R.id.btnStartPack).setEnabled(true);
                }
            });
        });
    }

    /** One folder as a source — or, when a second folder is
     *  given, both folders as one combined source. */
    private Packer.Source buildAnySource(String sourceKind, String sourceRef,
                                         String sourceRef2, String packageName)
            throws IOException {
        Packer.Source first = buildSourceFor(sourceKind, sourceRef);
        if (sourceRef2 != null && !sourceRef2.isEmpty()) {
            return CombinedSource.of(first,
                    buildSourceFor(sourceKind, sourceRef2), packageName);
        }
        return first;
    }

    private Packer.Source buildSourceFor(String sourceKind, String sourceRef) throws IOException {
        if ("path".equals(sourceKind)) {
            return new FilePackSource(new File(sourceRef));
        }
        if (PrivAccess.isPrivileged(sourceKind)) {
            return new PrivPackSource(
                    PrivAccess.backendFor(this, sourceKind), sourceRef);
        }
        Uri docUri = Uri.parse(sourceRef);
        Uri treeUri = DocumentsContract.buildTreeDocumentUri(
                docUri.getAuthority(), DocumentsContract.getTreeDocumentId(docUri));
        return new SafPackSource(getContentResolver(), treeUri,
                DocumentsContract.getDocumentId(docUri));
    }

    private String packFileName() {
        return fileNameForName(packNameText());
    }

    /** The name in the confirm card's name field ("" = untouched). */
    private String packNameText() {
        EditText field = findViewById(R.id.etPackName);
        return field != null && field.getText() != null
                ? field.getText().toString().trim() : "";
    }

    /** A pack file name from a friendly name: the name made safe
     *  for a file system, plus the pack ending. Falls back to the
     *  source's own title when the name is blank. */
    private String fileNameForName(String name) {
        String base = name != null ? name.trim() : "";
        if (base.isEmpty()) base = selTitle;
        base = base.replaceAll("[^A-Za-z0-9._-]", "_");
        base = base.replaceAll("^[._]+", "").replaceAll("[._]+$", "");
        if (base.isEmpty()) base = "pack";
        if (base.length() > 80) base = base.substring(0, 80);
        return base + ".ziijhaypack.zip";
    }

    /** The confirm card's "Save the pack to" line, kept in step
     *  with the name field and the split choice. */
    private void updatePackDestLine() {
        TextView tv = findViewById(R.id.tvDestValue);
        if (tv == null) return;
        if (packSplitBytes > 0) {
            String file = packFileName();
            String base = file.substring(0, file.length() - ".ziijhaypack.zip".length());
            tv.setText(destLabel() + "/" + SplitPack.splitBase(base) + ".001, .002, …");
        } else {
            tv.setText(destLabel() + "/" + packFileName());
        }
    }

    /** Paints one selectable row (the style, split and batch
     *  scope rows all share the shape: a row whose first text is
     *  its name). */
    private void paintPickRow(int rowId, boolean selected) {
        View row = findViewById(rowId);
        row.setBackgroundResource(selected
                ? R.drawable.seg_selected : R.drawable.seg_track);
        if (row instanceof LinearLayout) {
            LinearLayout layout = (LinearLayout) row;
            if (layout.getChildCount() > 0
                    && layout.getChildAt(0) instanceof TextView) {
                ((TextView) layout.getChildAt(0)).setTypeface(
                        selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        }
    }

    private void updateStyleRows() {
        paintPickRow(R.id.rowStyleSmallest, !packStyleFast);
        paintPickRow(R.id.rowStyleFast, packStyleFast);
    }

    private void updateSplitRows() {
        paintPickRow(R.id.rowSplitNone, packSplitBytes == 0);
        paintPickRow(R.id.rowSplit500, packSplitBytes == 500L * 1024 * 1024);
        paintPickRow(R.id.rowSplit1g, packSplitBytes == 1024L * 1024 * 1024);
        paintPickRow(R.id.rowSplit2g, packSplitBytes == 2L * 1024 * 1024 * 1024);
        // Splitting writes several files into a plain folder;
        // with a picked folder the pack is written whole instead.
        TextView note = findViewById(R.id.tvSplitNote);
        boolean pickedFolder = "saf-tree".equals(prefs.getString(KEY_DEST_KIND, ""));
        if (packSplitBytes > 0 && pickedFolder) {
            note.setText("Splitting needs a plain folder. With a picked folder "
                    + "the pack is saved as one file — change the destination "
                    + "to a folder on the phone to split it.");
            note.setVisibility(View.VISIBLE);
        } else {
            note.setVisibility(View.GONE);
        }
        updatePackDestLine();
    }

    private String destLabel() {
        String label = prefs.getString(KEY_DEST_LABEL, null);
        return label != null ? label : "Downloads/Pack";
    }

    private void startPack() {
        String destKind = prefs.getString(KEY_DEST_KIND, null);
        if (destKind == null) {
            if (hasAllFilesAccess()) {
                File dir = new File(Environment.getExternalStorageDirectory(),
                        "Download/Pack");
                prefs.edit()
                        .putString(KEY_DEST_KIND, "path")
                        .putString(KEY_DEST_REF, dir.getAbsolutePath())
                        .putString(KEY_DEST_LABEL, "Downloads/Pack")
                        .apply();
                destKind = "path";
            } else {
                treePurpose = TREE_FOR_DEST_START;
                launchTreePicker(null);
                return;
            }
        }
        PackJobState job = PackJobState.newPack(selSourceKind, selSourceRef,
                destKind, prefs.getString(KEY_DEST_REF, ""), destLabel(),
                packFileName(), selTitle, selKind, selPackage);
        job.sourceRef2 = selSourceRef2;
        String name = packNameText();
        job.packName = !name.isEmpty() ? name : selTitle;
        job.fastPack = packStyleFast;
        job.splitPartBytes = packSplitBytes;
        job.gameVersionName = selGameVersionName;
        job.gameVersionCode = selGameVersionCode;
        job.save(this);
        startJobService();
        showProgress();
    }

    // ------------------------------------------------------------------
    // Batch pack: several games, one after another
    // ------------------------------------------------------------------

    private void updateBatchBar() {
        int n = batchSelected.size();
        ((TextView) findViewById(R.id.tvBatchCount)).setText(n == 0
                ? "No games ticked yet"
                : n + (n == 1 ? " game" : " games") + " ticked");
        ((TextView) findViewById(R.id.tvBatchDest)).setText(
                "The packs go to " + destLabel());
        findViewById(R.id.btnStartBatch).setEnabled(n > 0);
    }

    private void updateBatchScopeRows() {
        paintPickRow(R.id.rowBatchScopeObb,
                PackManifest.KIND_OBB.equals(batchScopePick));
        paintPickRow(R.id.rowBatchScopeData,
                PackManifest.KIND_DATA.equals(batchScopePick));
        paintPickRow(R.id.rowBatchScopeBoth,
                PackManifest.KIND_BOTH.equals(batchScopePick));
    }

    /**
     * Starts a batch: one pack job per ticked game, all going to
     * the pack destination, all with the bar's one scope choice
     * (a game that only has one of the two folders simply packs
     * that one). The first job becomes the saved job; the rest
     * wait in the batch queue, and the service works through
     * them in order.
     */
    private void startBatch() {
        if (packChoices == null || packChoices.choices == null) return;
        List<GameChoice> picked = new ArrayList<>();
        for (GameChoice c : packChoices.choices) {
            if (batchSelected.contains(c.pkg)) picked.add(c);
        }
        if (picked.isEmpty()) {
            toast("Tick at least one game first.");
            return;
        }
        String destKind = prefs.getString(KEY_DEST_KIND, null);
        if (destKind == null) {
            if (hasAllFilesAccess()) {
                File dir = new File(Environment.getExternalStorageDirectory(),
                        "Download/Pack");
                prefs.edit()
                        .putString(KEY_DEST_KIND, "path")
                        .putString(KEY_DEST_REF, dir.getAbsolutePath())
                        .putString(KEY_DEST_LABEL, "Downloads/Pack")
                        .apply();
                destKind = "path";
            } else {
                pendingBatchStart = true;
                treePurpose = TREE_FOR_BATCH_START;
                launchTreePicker(null);
                return;
            }
        }
        String destRef = prefs.getString(KEY_DEST_REF, "");
        String pattern = ((EditText) findViewById(R.id.etBatchName))
                .getText().toString().trim();
        List<PackJobState> jobs = new ArrayList<>();
        for (GameChoice c : picked) {
            String kind;
            String ref;
            String ref2 = "";
            if (c.hasObb && c.hasData) {
                if (PackManifest.KIND_OBB.equals(batchScopePick)) {
                    kind = PackManifest.KIND_OBB;
                    ref = c.obbRef;
                } else if (PackManifest.KIND_DATA.equals(batchScopePick)) {
                    kind = PackManifest.KIND_DATA;
                    ref = c.dataRef;
                } else {
                    kind = PackManifest.KIND_BOTH;
                    ref = c.obbRef;
                    ref2 = c.dataRef;
                }
            } else if (c.hasObb) {
                kind = PackManifest.KIND_OBB;
                ref = c.obbRef;
            } else {
                kind = PackManifest.KIND_DATA;
                ref = c.dataRef;
            }
            String name = pattern.isEmpty()
                    ? c.label + (c.versionName != null && !c.versionName.isEmpty()
                            ? " — " + c.versionName : "")
                    : pattern + " — " + c.label;
            PackJobState job = PackJobState.newPack(c.accessKind, ref,
                    destKind, destRef, destLabel(), fileNameForName(name),
                    c.label, kind, c.pkg);
            job.sourceRef2 = ref2;
            job.packName = name;
            job.gameVersionName = c.versionName;
            job.gameVersionCode = c.versionCode;
            jobs.add(job);
        }
        PackJobState first = jobs.remove(0);
        PackJobState.saveBatchQueue(this, jobs);
        PackJobState.saveBatchTotal(this, jobs.size() + 1);
        first.save(this);
        batchMode = false;
        batchSelected.clear();
        startJobService();
        showProgress();
    }

    // ------------------------------------------------------------------
    // Restore tab wiring
    // ------------------------------------------------------------------

    private void wireRestoreTab() {
        findViewById(R.id.rowRestorePack).setOnClickListener(v -> {
            restoreFlow = FLOW_RESTORE;
            launchPackPicker(REQ_PICK_PACK);
        });
        findViewById(R.id.rowCheckPack).setOnClickListener(v -> {
            restoreFlow = FLOW_VERIFY;
            launchPackPicker(REQ_PICK_PACK);
        });
        findViewById(R.id.btnBrowsePack).setOnClickListener(v -> {
            browsePurpose = BROWSE_FOR_PACK;
            if (hasAllFilesAccess()) {
                openBrowser(Environment.getExternalStorageDirectory());
            } else {
                permPurpose = BROWSE_FOR_PACK;
                selectTab(TAB_PACK);
                UiAnim.reveal(findViewById(R.id.sectionPerm));
                scrollTo(R.id.sectionPerm);
                toast("Browsing for a pack needs All Files Access — or tap "
                        + "one of the choices above instead.");
            }
        });
        findViewById(R.id.btnStartVerify).setOnClickListener(v -> startVerify());
        findViewById(R.id.btnRestoreDestChange).setOnClickListener(v -> chooseRestoreDest(false));
        findViewById(R.id.btnStartRestore).setOnClickListener(v -> startRestore());
        findViewById(R.id.rowConflictReplace).setOnClickListener(v -> {
            restoreConflictPick = Packer.CONFLICT_REPLACE;
            updateConflictRows();
        });
        findViewById(R.id.rowConflictSkip).setOnClickListener(v -> {
            restoreConflictPick = Packer.CONFLICT_SKIP;
            updateConflictRows();
        });
        findViewById(R.id.rowConflictAsk).setOnClickListener(v -> {
            restoreConflictPick = Packer.CONFLICT_ASK;
            updateConflictRows();
        });
        findViewById(R.id.rowExConflictReplace).setOnClickListener(v -> {
            extractConflictPick = Packer.CONFLICT_REPLACE;
            updateExConflictRows();
        });
        findViewById(R.id.rowExConflictSkip).setOnClickListener(v -> {
            extractConflictPick = Packer.CONFLICT_SKIP;
            updateExConflictRows();
        });
        findViewById(R.id.rowExConflictAsk).setOnClickListener(v -> {
            extractConflictPick = Packer.CONFLICT_ASK;
            updateExConflictRows();
        });
        updateConflictRows();
        updateExConflictRows();
        findViewById(R.id.btnResumeRestore).setOnClickListener(v -> resumeSavedJob());
        findViewById(R.id.btnDropRestore).setOnClickListener(v -> confirmDropJob());

        // Extract a foreign ZIP.
        findViewById(R.id.rowExtractZip).setOnClickListener(v -> {
            findViewById(R.id.sectionConfirmRestore).setVisibility(View.GONE);
            findViewById(R.id.sectionConfirmVerify).setVisibility(View.GONE);
            findViewById(R.id.sectionExtract).setVisibility(View.GONE);
            findViewById(R.id.sectionExtractDest).setVisibility(View.GONE);
            UiAnim.reveal(findViewById(R.id.sectionExtractPick));
            scrollTo(R.id.sectionExtractPick);
        });
        findViewById(R.id.btnPickZip).setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            startActivityForResult(intent, REQ_PICK_ZIP);
        });
        findViewById(R.id.btnBrowseZip).setOnClickListener(v -> {
            browsePurpose = BROWSE_FOR_ZIP;
            if (hasAllFilesAccess()) {
                openBrowser(Environment.getExternalStorageDirectory());
            } else {
                permPurpose = BROWSE_FOR_ZIP;
                selectTab(TAB_PACK);
                UiAnim.reveal(findViewById(R.id.sectionPerm));
                scrollTo(R.id.sectionPerm);
                toast("Browsing for a ZIP needs All Files Access — or tap "
                        + "\"Choose a ZIP file\" instead.");
            }
        });
        findViewById(R.id.btnExtractDestChange).setOnClickListener(v -> {
            UiAnim.reveal(findViewById(R.id.sectionExtractDest));
            scrollTo(R.id.sectionExtractDest);
        });
        findViewById(R.id.rowExtractDestGame).setOnClickListener(v -> chooseExtractGameDest());
        findViewById(R.id.rowExtractDestFolder).setOnClickListener(v -> {
            if (hasAllFilesAccess()) {
                browsePurpose = BROWSE_FOR_EXTRACT_DEST;
                openBrowser(Environment.getExternalStorageDirectory());
            } else {
                treePurpose = TREE_FOR_EXTRACT_DEST;
                launchTreePicker(null);
            }
        });
        findViewById(R.id.btnStartExtract).setOnClickListener(v -> startExtract());
        extractChoices = new GameChoices(
                findViewById(R.id.listExtractGames), false);
        ((EditText) findViewById(R.id.etExtractGamesSearch)).addTextChangedListener(
                new SimpleWatcher() {
                    @Override
                    public void afterTextChanged(Editable s) {
                        extractChoices.setQuery(s.toString());
                    }
                });
        ((EditText) findViewById(R.id.etExtractSearch)).addTextChangedListener(
                new SimpleWatcher() {
                    @Override
                    public void afterTextChanged(Editable s) {
                        renderExtractGroups(s.toString().trim());
                    }
                });
    }

    /** The system file picker, for a pack (or one of its parts). */
    private void launchPackPicker(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, requestCode);
    }

    private void onPackPicked(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        String name = displayNameOf(uri);
        if (SplitPack.isPartFileName(name) || SplitPack.isIndexFileName(name)) {
            // One part of a split pack: the rest of the parts
            // have to be found next to it before anything runs.
            onPartPicked(uri, name);
            return;
        }
        restorePackUri = uri;
        restorePackPath = null;
        restorePackName = name;
        clearSplitPick();
        loadPickedPack(() -> {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("The pack could not be opened.");
            return in;
        }, name);
    }

    /** Reads a picked pack's manifest off the UI thread, then
     *  finishes the pick (version guard + the confirm card). */
    private void loadPickedPack(Packer.ArchiveOpener opener, String fileLabel) {
        final int token = ++countToken;
        executor.execute(() -> {
            PackManifest manifest = null;
            try {
                manifest = new Packer().readManifest(opener);
            } catch (Exception ignored) {
            }
            if (token == countToken) finishPickedPack(manifest, fileLabel);
        });
    }

    /**
     * The tail of every pack pick (whole pack, or a split pack
     * whose parts were found): works out the version guard —
     * what version is the game at NOW, against the version the
     * pack was made from — then shows the right confirm card.
     * Runs on the executor; posts the UI part.
     */
    private void finishPickedPack(PackManifest found, String fileLabel) {
        boolean mismatch = false;
        String note = "";
        if (found != null && found.packageName != null
                && !found.packageName.isEmpty()) {
            String game = found.sourceName != null && !found.sourceName.isEmpty()
                    ? found.sourceName : found.displayName();
            try {
                android.content.pm.PackageInfo pi =
                        getPackageManager().getPackageInfo(found.packageName, 0);
                String nowName = pi.versionName != null ? pi.versionName : "";
                long nowCode = pi.getLongVersionCode();
                boolean differs = found.gameVersionCode >= 0
                        ? nowCode != found.gameVersionCode
                        : (found.gameVersionName != null
                                && !found.gameVersionName.isEmpty()
                                && !nowName.equals(found.gameVersionName));
                if (differs) {
                    mismatch = true;
                    note = "This pack was made for " + game + " version "
                            + found.gameVersionName + ". Your game is version "
                            + nowName + ". The files may not match.";
                }
            } catch (Exception notInstalled) {
                note = game + " is not installed on this phone. "
                        + "You can still put the files back.";
            }
        }
        final boolean fMismatch = mismatch;
        final String fNote = note;
        runOnUiThread(() -> {
            if (found == null) {
                toast("This file is not a Pack by CJVFX pack.");
                return;
            }
            restoreManifest = found;
            restoreVersionMismatch = fMismatch;
            restoreVersionNote = fNote;
            restoreFileLabel = fileLabel != null ? fileLabel : "";
            if (restoreFlow == FLOW_VERIFY) {
                showConfirmVerify();
            } else {
                setDefaultRestoreDest();
                showConfirmRestore();
            }
        });
    }

    // ------------------------------------------------------------------
    // Split packs, on the picking side
    // ------------------------------------------------------------------

    /**
     * A part (or the index) of a split pack was picked in the
     * system picker. The other parts have to be found next to it
     * — through the folder it sits in — before anything runs;
     * when they cannot, the user is pointed at the in-app
     * browser, where the parts sit together as files.
     */
    private void onPartPicked(Uri uri, String pickedName) {
        final int token = ++countToken;
        executor.execute(() -> {
            SplitPick pick = resolveSplitSiblings(uri, pickedName);
            if (pick == null) {
                runOnUiThread(() -> {
                    if (token != countToken) return;
                    toast("This is one part of a split pack. Its other parts "
                            + "could not be found next to it — use \"Look in "
                            + "your folders for a pack\" instead, where all "
                            + "the parts sit together.");
                });
                return;
            }
            restoreSplitRefs = pick.refs;
            restoreSplitSizes = pick.sizes;
            restoreSplitSha256 = pick.sha256s;
            restoreSplitUris = true;
            restorePackUri = null;
            restorePackName = pick.baseName;
            PackManifest manifest = null;
            try {
                manifest = new Packer().readManifest(
                        () -> SplitPack.join(pick.index, pick.opener));
            } catch (Exception ignored) {
            }
            if (token == countToken) {
                finishPickedPack(manifest, pickedName + " (split pack, "
                        + pick.refs.size() + " parts)");
            }
        });
    }

    /** A split pack found through the in-app folder browser:
     *  the parts are plain files in one folder. */
    private void chooseBrowsedPack(File file) {
        findViewById(R.id.sectionBrowse).setVisibility(View.GONE);
        String name0 = SplitPack.nameOf(file.getName());
        if (name0 == null) {
            // A whole pack file, picked as a plain path.
            clearSplitPick();
            restorePackUri = null;
            restorePackName = file.getName();
            restorePackPath = file.getAbsolutePath();
            final File packFile = file;
            loadPickedPack(() -> new java.io.FileInputStream(packFile),
                    file.getName());
            return;
        }
        File dir = file.getParentFile();
        SplitPack.Index idx = SplitPack.readIndex(
                new File(dir, SplitPack.indexFileName(name0)));
        List<String> refs = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        List<String> shas = new ArrayList<>();
        boolean needHash = false;
        if (idx != null) {
            for (SplitPack.PartInfo p : idx.parts) {
                refs.add(new File(dir, p.name).getAbsolutePath());
                sizes.add(p.size);
                shas.add(p.sha256);
            }
        } else {
            for (File part : SplitPack.findPartFiles(file)) {
                refs.add(part.getAbsolutePath());
                sizes.add(part.length());
                shas.add("");
                needHash = true;
            }
        }
        if (refs.isEmpty()) {
            toast("The parts of this split pack could not be found.");
            return;
        }
        restoreSplitRefs = refs;
        restoreSplitSizes = sizes;
        restoreSplitSha256 = shas;
        restoreSplitUris = false;
        restorePackUri = null;
        restorePackPath = null;
        restorePackName = name0;
        final boolean hashFirst = needHash;
        final int token = ++countToken;
        executor.execute(() -> {
            if (hashFirst) {
                // No index file: work the parts' fingerprints out
                // now, so the job can still check every part
                // before it starts.
                for (int i = 0; i < refs.size(); i++) {
                    try (InputStream in = new java.io.FileInputStream(refs.get(i))) {
                        shas.set(i, SplitPack.sha256Hex(in));
                    } catch (Exception ignored) {
                    }
                }
                restoreSplitSha256 = shas;
            }
            SplitPack.Index index = new SplitPack.Index();
            index.name = name0;
            index.base = SplitPack.splitBase(name0);
            long total = 0;
            for (int i = 0; i < refs.size(); i++) {
                index.parts.add(new SplitPack.PartInfo(
                        new File(refs.get(i)).getName(), sizes.get(i), shas.get(i)));
                total += sizes.get(i);
            }
            index.totalBytes = total;
            PackManifest manifest = null;
            try {
                manifest = new Packer().readManifest(() -> SplitPack.join(index,
                        new SplitPack.FilePartOpener(dir)));
            } catch (Exception ignored) {
            }
            if (token == countToken) {
                finishPickedPack(manifest, file.getName() + " (split pack, "
                        + refs.size() + " parts)");
            }
        });
    }

    /** The parts of a split pack, found from one picked part. */
    private static final class SplitPick {
        List<String> refs = new ArrayList<>();
        List<Long> sizes = new ArrayList<>();
        List<String> sha256s = new ArrayList<>();
        SplitPack.Index index;
        SplitPack.PartOpener opener;
        String baseName = "";
    }

    /**
     * Finds every part of the split pack a picked part belongs
     * to, by listing the folder it sits in. Uses the parts index
     * when it is there; otherwise hashes the parts themselves.
     * Null when the folder cannot be listed or a part is absent.
     */
    private SplitPick resolveSplitSiblings(Uri partUri, String pickedName) {
        try {
            String name0 = SplitPack.nameOf(pickedName);
            if (name0 == null) return null;
            String docId = DocumentsContract.getDocumentId(partUri);
            int slash = docId.lastIndexOf('/');
            if (slash < 0) return null;
            String parentId = docId.substring(0, slash);
            Uri treeUri = DocumentsContract.buildTreeDocumentUri(
                    partUri.getAuthority(), parentId);
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, parentId);
            Map<String, String> docIds = new HashMap<>();
            Map<String, Long> docSizes = new HashMap<>();
            try (Cursor c = getContentResolver().query(childrenUri,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_SIZE},
                    null, null, null)) {
                if (c == null) return null;
                while (c.moveToNext()) {
                    String id = c.getString(0);
                    String display = c.getString(1);
                    if (id == null || display == null) continue;
                    docIds.put(display, id);
                    docSizes.put(display, c.isNull(2) ? -1 : c.getLong(2));
                }
            }
            if (docIds.isEmpty()) return null;

            Map<String, String> refByName = new HashMap<>();
            SplitPack.Index index = null;
            String indexName = SplitPack.indexFileName(name0);
            if (docIds.containsKey(indexName)) {
                Uri indexUri = DocumentsContract.buildDocumentUriUsingTree(
                        treeUri, docIds.get(indexName));
                try (InputStream in = getContentResolver().openInputStream(indexUri)) {
                    if (in != null) {
                        StringBuilder text = new StringBuilder();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            text.append(new String(buf, 0, n,
                                    java.nio.charset.StandardCharsets.UTF_8));
                        }
                        index = SplitPack.Index.parse(text.toString());
                    }
                }
            }
            SplitPick pick = new SplitPick();
            pick.baseName = name0;
            if (index != null) {
                for (SplitPack.PartInfo p : index.parts) {
                    String id = docIds.get(p.name);
                    if (id == null) return null;   // a part is not here
                    String ref = DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, id).toString();
                    refByName.put(p.name, ref);
                    pick.refs.add(ref);
                    pick.sizes.add(p.size);
                    pick.sha256s.add(p.sha256);
                }
                pick.index = index;
            } else {
                index = new SplitPack.Index();
                index.name = name0;
                index.base = SplitPack.splitBase(name0);
                long total = 0;
                for (int i = 1; ; i++) {
                    String partName = SplitPack.partFileName(index.base, i);
                    String id = docIds.get(partName);
                    if (id == null) break;
                    String ref = DocumentsContract
                            .buildDocumentUriUsingTree(treeUri, id).toString();
                    long size = docSizes.containsKey(partName)
                            ? docSizes.get(partName) : -1;
                    String sha;
                    try (InputStream in = getContentResolver()
                            .openInputStream(Uri.parse(ref))) {
                        if (in == null) return null;
                        // Hash and count in one pass, so the size
                        // is the truth even when the folder did
                        // not report one.
                        java.security.MessageDigest digest =
                                java.security.MessageDigest.getInstance("SHA-256");
                        byte[] buf = new byte[64 * 1024];
                        long count = 0;
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            digest.update(buf, 0, n);
                            count += n;
                        }
                        StringBuilder hex = new StringBuilder();
                        for (byte b : digest.digest()) {
                            hex.append(String.format("%02x", b));
                        }
                        sha = hex.toString();
                        size = count;
                    }
                    refByName.put(partName, ref);
                    pick.refs.add(ref);
                    pick.sizes.add(size);
                    pick.sha256s.add(sha);
                    index.parts.add(new SplitPack.PartInfo(partName, size, sha));
                    total += size;
                }
                if (pick.refs.isEmpty()) return null;
                index.totalBytes = total;
                pick.index = index;
            }
            final Map<String, String> byName = refByName;
            pick.opener = new SplitPack.PartOpener() {
                @Override
                public InputStream open(String partName) throws IOException {
                    InputStream in = getContentResolver()
                            .openInputStream(Uri.parse(byName.get(partName)));
                    if (in == null) {
                        throw new IOException(partName + " could not be opened.");
                    }
                    return in;
                }

                @Override
                public boolean exists(String partName) {
                    return byName.containsKey(partName);
                }
            };
            return pick;
        } catch (Exception e) {
            return null;
        }
    }

    /** Drops any split-pack pick state (a whole pack was picked). */
    private void clearSplitPick() {
        restoreSplitRefs = null;
        restoreSplitSizes = null;
        restoreSplitSha256 = null;
        restoreSplitUris = false;
    }

    private void setDefaultRestoreDest() {
        restoreDestKind = null;
        restoreDestRef = null;
        restoreDestRef2 = "";
        restoreDestInner = "";
        if (restoreManifest == null) return;
        String kind = restoreManifest.kind;
        String pkg = restoreManifest.packageName;
        if (PackManifest.KIND_OBB.equals(kind) || PackManifest.KIND_DATA.equals(kind)) {
            if (tryPrivRestoreDest(kind)) {
                return;
            }
            Uri grant = grantUri(kind);
            if (grant != null) {
                String rootDocId = DocumentsContract.getTreeDocumentId(grant);
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(grant, rootDocId);
                restoreDestKind = "saf-tree";
                restoreDestRef = docUri.toString();
                restoreDestLabel = "Android/" + kind;
                restoreDestInner = pkg;
            } else if (hasAllFilesAccess()) {
                File dir = new File(Environment.getExternalStorageDirectory(),
                        "Android/" + kind + "/" + pkg);
                restoreDestKind = "path";
                restoreDestRef = dir.getAbsolutePath();
                restoreDestLabel = "Android/" + kind + "/" + pkg;
                restoreDestInner = "";
            } else {
                restoreDestLabel = "Allow the Android/" + kind + " folder first";
            }
        } else if (PackManifest.KIND_BOTH.equals(kind)) {
            if (tryPrivRestoreDest(kind)) {
                return;
            }
            Uri obbGrant = grantUri(PackManifest.KIND_OBB);
            Uri dataGrant = grantUri(PackManifest.KIND_DATA);
            if (obbGrant != null && dataGrant != null) {
                restoreDestKind = "saf-tree";
                restoreDestRef = DocumentsContract.buildDocumentUriUsingTree(
                        obbGrant, DocumentsContract.getTreeDocumentId(obbGrant)).toString();
                restoreDestRef2 = DocumentsContract.buildDocumentUriUsingTree(
                        dataGrant, DocumentsContract.getTreeDocumentId(dataGrant)).toString();
                restoreDestLabel = "Android/obb/" + pkg
                        + " and Android/data/" + pkg;
                restoreDestInner = "";
            } else if (hasAllFilesAccess()) {
                File storage = Environment.getExternalStorageDirectory();
                restoreDestKind = "path";
                restoreDestRef = new File(storage, "Android/obb").getAbsolutePath();
                restoreDestRef2 = new File(storage, "Android/data").getAbsolutePath();
                restoreDestLabel = "Android/obb/" + pkg
                        + " and Android/data/" + pkg;
                restoreDestInner = "";
            } else {
                restoreDestLabel = "Allow the Android/obb and Android/data folders first";
            }
        } else {
            restoreDestLabel = "Choose a folder";
        }
    }

    private void showConfirmRestore() {
        if (restoreManifest == null) return;
        findViewById(R.id.sectionConfirmVerify).setVisibility(View.GONE);
        findViewById(R.id.sectionExtractPick).setVisibility(View.GONE);
        findViewById(R.id.sectionExtract).setVisibility(View.GONE);
        findViewById(R.id.sectionExtractDest).setVisibility(View.GONE);
        // The pack's own name leads; the file it came from is the
        // small line under it (and the only line for old packs).
        String friendly = restoreManifest.displayName();
        ((TextView) findViewById(R.id.tvConfirmRestoreTitle)).setText(
                friendly != null && !friendly.isEmpty() ? friendly : restorePackName);
        TextView fileView = findViewById(R.id.tvConfirmRestoreFile);
        if (restoreFileLabel != null && !restoreFileLabel.isEmpty()
                && !restoreFileLabel.equals(friendly)) {
            fileView.setText(restoreFileLabel);
            fileView.setVisibility(View.VISIBLE);
        } else {
            fileView.setVisibility(View.GONE);
        }
        String body = restoreManifest.fileCount()
                + (restoreManifest.fileCount() == 1 ? " file" : " files")
                + " · " + Friendly.formatBytes(restoreManifest.totalBytes())
                + "\nThese files belong in " + restoreManifest.targetDescription() + ".";
        ((TextView) findViewById(R.id.tvConfirmRestoreBody)).setText(body);
        // The version guard: a different game version turns the
        // start button into the explicit "Restore anyway".
        TextView warning = findViewById(R.id.tvVersionWarning);
        if (restoreVersionNote != null && !restoreVersionNote.isEmpty()) {
            warning.setText(restoreVersionNote);
            warning.setVisibility(View.VISIBLE);
        } else {
            warning.setVisibility(View.GONE);
        }
        ((Button) findViewById(R.id.btnStartRestore)).setText(
                restoreVersionMismatch ? "Restore anyway" : "Put the files back");
        ((Switch) findViewById(R.id.switchBackup)).setChecked(true);
        String destText = restoreDestLabel != null ? restoreDestLabel : "";
        if (restoreDestInner != null && !restoreDestInner.isEmpty()) {
            destText += "/" + restoreDestInner;
        }
        ((TextView) findViewById(R.id.tvRestoreDestValue)).setText(destText);
        updateConflictRows();
        UiAnim.reveal(findViewById(R.id.sectionConfirmRestore));
        selectTab(TAB_RESTORE);
        scrollTo(R.id.sectionConfirmRestore);
    }

    /** The check-only confirm card: what will be checked, and
     *  the plain promise that nothing is written anywhere. */
    private void showConfirmVerify() {
        if (restoreManifest == null) return;
        findViewById(R.id.sectionConfirmRestore).setVisibility(View.GONE);
        findViewById(R.id.sectionExtractPick).setVisibility(View.GONE);
        findViewById(R.id.sectionExtract).setVisibility(View.GONE);
        findViewById(R.id.sectionExtractDest).setVisibility(View.GONE);
        String friendly = restoreManifest.displayName();
        ((TextView) findViewById(R.id.tvConfirmVerifyTitle)).setText(
                friendly != null && !friendly.isEmpty() ? friendly : restorePackName);
        TextView fileView = findViewById(R.id.tvConfirmVerifyFile);
        if (restoreFileLabel != null && !restoreFileLabel.isEmpty()
                && !restoreFileLabel.equals(friendly)) {
            fileView.setText(restoreFileLabel);
            fileView.setVisibility(View.VISIBLE);
        } else {
            fileView.setVisibility(View.GONE);
        }
        ((TextView) findViewById(R.id.tvConfirmVerifyBody)).setText(
                restoreManifest.fileCount()
                        + (restoreManifest.fileCount() == 1 ? " file" : " files")
                        + " · " + Friendly.formatBytes(restoreManifest.totalBytes())
                        + "\nEvery file will be compared against the fingerprint "
                        + "recorded when the pack was made. Nothing is written "
                        + "anywhere — this only reads the pack.");
        UiAnim.reveal(findViewById(R.id.sectionConfirmVerify));
        selectTab(TAB_RESTORE);
        scrollTo(R.id.sectionConfirmVerify);
    }

    /** The reference the restore/check job reads: the first part
     *  of a split pack, the picked file otherwise. */
    private String packSourceRef() {
        if (restoreSplitRefs != null && !restoreSplitRefs.isEmpty()) {
            return restoreSplitRefs.get(0);
        }
        if (restorePackPath != null) return restorePackPath;
        return restorePackUri != null ? restorePackUri.toString() : "";
    }

    /** Copies the split-pick state into a job, when there is one. */
    private void applySplitToJob(PackJobState job) {
        if (restoreSplitRefs == null || restoreSplitRefs.isEmpty()) return;
        job.splitPartRefs = new ArrayList<>(restoreSplitRefs);
        job.splitPartSizes = new ArrayList<>(restoreSplitSizes);
        job.splitPartSha256 = new ArrayList<>(restoreSplitSha256);
        job.splitRefsAreUris = restoreSplitUris;
        job.sourceKind = restoreSplitUris ? "pack-uri" : "path";
    }

    private void startVerify() {
        if (restoreManifest == null) return;
        String title = restoreManifest.displayName();
        if (title == null || title.isEmpty()) title = restorePackName;
        PackJobState job = PackJobState.newVerify(
                packSourceRef(), title, restoreManifest);
        if (restorePackPath != null && (restoreSplitRefs == null
                || restoreSplitRefs.isEmpty())) {
            job.sourceKind = "path";
        }
        applySplitToJob(job);
        job.save(this);
        startJobService();
        showProgress();
    }

    /** Paints the restore card's three conflict choices. */
    private void updateConflictRows() {
        setConflictRow(R.id.rowConflictReplace, R.id.tvConflictReplaceName,
                restoreConflictPick == Packer.CONFLICT_REPLACE);
        setConflictRow(R.id.rowConflictSkip, R.id.tvConflictSkipName,
                restoreConflictPick == Packer.CONFLICT_SKIP);
        setConflictRow(R.id.rowConflictAsk, R.id.tvConflictAskName,
                restoreConflictPick == Packer.CONFLICT_ASK);
    }

    /** Paints the extract card's three conflict choices. */
    private void updateExConflictRows() {
        setConflictRow(R.id.rowExConflictReplace, R.id.tvExConflictReplaceName,
                extractConflictPick == Packer.CONFLICT_REPLACE);
        setConflictRow(R.id.rowExConflictSkip, R.id.tvExConflictSkipName,
                extractConflictPick == Packer.CONFLICT_SKIP);
        setConflictRow(R.id.rowExConflictAsk, R.id.tvExConflictAskName,
                extractConflictPick == Packer.CONFLICT_ASK);
    }

    private void setConflictRow(int rowId, int nameId, boolean selected) {
        findViewById(rowId).setBackgroundResource(selected
                ? R.drawable.seg_selected : R.drawable.seg_track);
        ((TextView) findViewById(nameId)).setTypeface(
                selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private void chooseRestoreDest(boolean thenStart) {
        if (restoreManifest == null) return;
        String kind = restoreManifest.kind;
        if (PackManifest.KIND_OBB.equals(kind) || PackManifest.KIND_DATA.equals(kind)) {
            if (tryPrivRestoreDest(kind)) {
                showConfirmRestore();
                if (thenStart) startRestore();
                return;
            }
            if (grantUri(kind) == null && !hasAllFilesAccess()) {
                // No grant to fall back on: let the user pick a
                // way in (root / Shizuku / folder grant) first.
                accessPurpose = ACCESS_FOR_RESTORE;
                accessForRestoreStart = thenStart;
                selectTab(TAB_PACK);
                hidePackSteps();
                showAccessStep();
                return;
            }
            grantKindWanted = kind;
            grantPurpose = GRANT_FOR_RESTORE;
            launchGrantPicker();
            pendingRestoreStart = thenStart;
        } else if (PackManifest.KIND_BOTH.equals(kind)) {
            if (tryPrivRestoreDest(kind)) {
                showConfirmRestore();
                if (thenStart) startRestore();
                return;
            }
            boolean obbOk = grantUri(PackManifest.KIND_OBB) != null;
            boolean dataOk = grantUri(PackManifest.KIND_DATA) != null;
            if ((obbOk && dataOk) || hasAllFilesAccess()) {
                setDefaultRestoreDest();
                showConfirmRestore();
                if (thenStart) startRestore();
                return;
            }
            if (!obbOk && !dataOk) {
                accessPurpose = ACCESS_FOR_RESTORE;
                accessForRestoreStart = thenStart;
                selectTab(TAB_PACK);
                hidePackSteps();
                showAccessStep();
                return;
            }
            grantKindWanted = obbOk ? PackManifest.KIND_DATA : PackManifest.KIND_OBB;
            grantPurpose = GRANT_FOR_RESTORE;
            launchGrantPicker();
            pendingRestoreStart = thenStart;
        } else if (hasAllFilesAccess()) {
            browsePurpose = BROWSE_FOR_RESTORE;
            openBrowser(Environment.getExternalStorageDirectory());
        } else {
            treePurpose = thenStart ? TREE_FOR_RESTORE_START : TREE_FOR_RESTORE_DEST;
            launchTreePicker(null);
        }
    }

    private boolean pendingRestoreStart = false;

    private void startRestore() {
        if (restoreManifest == null) return;
        boolean hasSource = restorePackUri != null || restorePackPath != null
                || (restoreSplitRefs != null && !restoreSplitRefs.isEmpty());
        if (!hasSource) return;
        if (restoreDestKind == null) {
            chooseRestoreDest(true);
            return;
        }
        boolean keepProgress = ((Switch) findViewById(R.id.switchResume)).isChecked();
        String sourceRef = packSourceRef();
        PackJobState job = null;
        if (keepProgress) {
            PackJobState saved = PackJobState.load(this);
            if (saved != null && saved.mode == PackJobState.MODE_RESTORE
                    && sourceRef.equals(saved.sourceRef)
                    && restoreDestRef.equals(saved.destRef)
                    && restoreDestRef2.equals(
                            saved.destRef2 != null ? saved.destRef2 : "")) {
                job = saved;
                job.destInnerPath = restoreDestInner;
                job.manifest = restoreManifest;
            }
        }
        if (job == null) {
            String title = restoreManifest.displayName();
            if (title == null || title.isEmpty()) title = restorePackName;
            job = PackJobState.newRestore(sourceRef,
                    restoreDestKind, restoreDestRef, restoreDestLabel,
                    restoreDestInner, title, restoreManifest);
        }
        if (restorePackPath != null && (restoreSplitRefs == null
                || restoreSplitRefs.isEmpty())) {
            job.sourceKind = "path";
        }
        applySplitToJob(job);
        // The card's conflict choice rules this run — also on a
        // resumed job, where it replaces the choice saved earlier.
        job.destRef2 = restoreDestRef2;
        job.conflictPolicy = restoreConflictPick;
        // The safety-backup toggle, and the version the pack was
        // made from, ride along for the service and the result.
        job.backupFirst = ((Switch) findViewById(R.id.switchBackup)).isChecked();
        job.gameVersionName = restoreManifest.gameVersionName;
        job.gameVersionCode = restoreManifest.gameVersionCode;
        job.save(this);
        startJobService();
        showProgress();
    }

    // ------------------------------------------------------------------
    // Extract a foreign ZIP
    // ------------------------------------------------------------------

    private void onZipPicked(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        exZipKind = "zip-uri";
        exZipRef = uri.toString();
        exZipName = displayNameOf(uri);
        loadExtractCatalog();
    }

    private void chooseZipFile(File file) {
        findViewById(R.id.sectionBrowse).setVisibility(View.GONE);
        exZipKind = "zip-path";
        exZipRef = file.getAbsolutePath();
        exZipName = file.getName();
        loadExtractCatalog();
    }

    private Packer.ArchiveOpener extractOpener() {
        if ("zip-path".equals(exZipKind)) {
            final File file = new File(exZipRef);
            return () -> new FileInputStream(file);
        }
        final Uri uri = Uri.parse(exZipRef);
        return () -> {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("The ZIP file could not be opened.");
            return in;
        };
    }

    /** Reads the ZIP's table of contents (and notices when the
     *  ZIP is really one of this app's own packs), then shows
     *  what is inside, grouped by folder. */
    private void loadExtractCatalog() {
        final int token = ++countToken;
        findViewById(R.id.sectionExtractPick).setVisibility(View.GONE);
        findViewById(R.id.sectionConfirmRestore).setVisibility(View.GONE);
        findViewById(R.id.sectionConfirmVerify).setVisibility(View.GONE);
        findViewById(R.id.sectionExtractDest).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvExtractTitle)).setText(exZipName);
        findViewById(R.id.tvExtractPackNote).setVisibility(View.GONE);
        ((TextView) findViewById(R.id.tvExtractSummary)).setText("Reading what is inside…");
        ((TextView) findViewById(R.id.tvExtractBiggest)).setText("");
        ((LinearLayout) findViewById(R.id.listExtract)).removeAllViews();
        UiAnim.reveal(findViewById(R.id.sectionExtract));
        scrollTo(R.id.sectionExtract);
        exCatalog = null;
        exGroups = null;
        exExpanded.clear();
        exDestKind = "";
        exDestRef = "";
        exDestLabel = "";
        exDestInner = "";
        updateExtractDestUi();

        executor.execute(() -> {
            List<ForeignZip.Entry> catalog = null;
            PackManifest detected = null;
            String error = null;
            SeekableByteChannel channel = null;
            try {
                if ("zip-path".equals(exZipKind)) {
                    channel = new FileInputStream(new File(exZipRef)).getChannel();
                } else {
                    ParcelFileDescriptor pfd = getContentResolver()
                            .openFileDescriptor(Uri.parse(exZipRef), "r");
                    if (pfd != null) {
                        channel = new FileInputStream(pfd.getFileDescriptor()).getChannel();
                    }
                }
            } catch (Exception ignored) {
                channel = null;
            }
            if (channel != null) {
                try {
                    catalog = ForeignZip.readCatalog(channel);
                } catch (IOException ignored) {
                    catalog = null;
                } finally {
                    try { channel.close(); } catch (IOException ignored) { }
                }
            }
            if (catalog == null) {
                try (InputStream in = extractOpener().open()) {
                    catalog = ForeignZip.readCatalog(in);
                } catch (Exception e) {
                    error = e.getMessage();
                }
            }
            if (catalog != null) {
                try {
                    detected = new Packer().readManifest(extractOpener());
                } catch (Exception ignored) {
                }
            }
            final List<ForeignZip.Entry> cat = catalog;
            final PackManifest det = detected;
            final String err = error;
            runOnUiThread(() -> {
                if (token != countToken) return;
                if (cat == null) {
                    ((TextView) findViewById(R.id.tvExtractSummary)).setText(
                            "This file could not be read as a ZIP."
                                    + (err != null ? " " + err : ""));
                    return;
                }
                onExtractCatalogReady(cat, det);
            });
        });
    }

    private void onExtractCatalogReady(List<ForeignZip.Entry> catalog,
                                       PackManifest detectedPack) {
        exCatalog = catalog;
        List<ZipGroups.Item> items = new ArrayList<>();
        ForeignZip.Entry biggest = null;
        for (ForeignZip.Entry e : catalog) {
            if (e.directory) continue;
            items.add(new ZipGroups.Item(e.name, Math.max(e.size, 0)));
            if (biggest == null || e.size > biggest.size) biggest = e;
        }
        exGroups = ZipGroups.build(items);
        ((TextView) findViewById(R.id.tvExtractSummary)).setText(
                exGroups.fileCount + (exGroups.fileCount == 1 ? " file" : " files")
                        + " · " + Friendly.formatBytes(exGroups.totalSize)
                        + " when taken out");
        ((TextView) findViewById(R.id.tvExtractBiggest)).setText(biggest == null ? ""
                : "Biggest: " + Friendly.shortName(biggest.name)
                + " · " + Friendly.formatBytes(Math.max(biggest.size, 0)));
        findViewById(R.id.tvExtractPackNote).setVisibility(
                detectedPack != null ? View.VISIBLE : View.GONE);
        renderExtractGroups(((EditText) findViewById(R.id.etExtractSearch))
                .getText().toString().trim());
        updateExtractDestUi();
    }

    /** The "what is inside" list: folders collapsed, biggest
     *  first, files inside each folder — the same shape as
     *  Hatch by CJVFX's list. Searching shows matching files flat. */
    private void renderExtractGroups(String query) {
        LinearLayout list = findViewById(R.id.listExtract);
        list.removeAllViews();
        if (exGroups == null) return;
        boolean searching = !query.isEmpty();
        if (searching) {
            List<ZipGroups.Item> hits = ZipGroups.search(exGroups, query);
            if (hits.isEmpty()) {
                extractListMessage(list, "Nothing inside matches "
                        + "your search. Check the spelling, or clear "
                        + "the search to see everything again.");
                list.addView(emptyCta(GuideLogic.emptyLabel(
                        GuideLogic.CLEAR_SEARCH, false, false), true,
                        v -> ((EditText) findViewById(
                                R.id.etExtractSearch)).setText("")));
                return;
            }
            int cap = 300;
            int i = 0;
            for (ZipGroups.Item item : hits) {
                if (i >= cap) {
                    extractListMessage(list, "…and " + (hits.size() - i) + " more matches");
                    break;
                }
                i++;
                list.addView(extractFileRow(item.name, item.size));
            }
            return;
        }
        if (exGroups.folders.isEmpty()) {
            extractListMessage(list, "This ZIP has no files in it.");
            return;
        }
        int folderCap = 300;
        int shown = 0;
        for (ZipGroups.Folder folder : exGroups.folders) {
            if (shown >= folderCap) {
                extractListMessage(list,
                        "…and " + (exGroups.folders.size() - shown) + " more folders");
                break;
            }
            shown++;
            boolean open = exExpanded.contains(folder.path);
            list.addView(extractFolderHeader(folder, open));
            if (open) list.addView(extractFolderBody(folder));
        }
    }

    private void extractListMessage(LinearLayout list, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(colorAttr(R.attr.appInkSoft));
        tv.setTextSize(14);
        tv.setPadding(0, dp(8), 0, dp(4));
        list.addView(tv);
    }

    private View extractFileRow(String name, long size) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));
        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextColor(colorAttr(R.attr.appInk));
        nameView.setTextSize(14);
        nameView.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(nameView);
        TextView sizeView = new TextView(this);
        sizeView.setText(Friendly.formatBytes(size));
        sizeView.setTextColor(colorAttr(R.attr.appInkSoft));
        sizeView.setTextSize(12);
        row.addView(sizeView);
        return row;
    }

    private View extractFolderHeader(ZipGroups.Folder folder, boolean open) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setClickable(true);
        row.setFocusable(true);
        row.setPadding(0, dp(10), 0, dp(10));
        TextView name = new TextView(this);
        name.setText(folder.displayName());
        name.setTextColor(colorAttr(R.attr.appInk));
        name.setTextSize(15);
        name.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(name);
        TextView meta = new TextView(this);
        meta.setText(folder.files.size() + (folder.files.size() == 1 ? " file · " : " files · ")
                + Friendly.formatBytes(folder.totalSize));
        meta.setTextColor(colorAttr(R.attr.appInkSoft));
        meta.setTextSize(12);
        row.addView(meta);
        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_chevron);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(18), dp(18));
        clp.setMarginStart(dp(6));
        chevron.setLayoutParams(clp);
        chevron.setRotation(open ? 90 : 0);
        row.addView(chevron);
        row.setOnClickListener(v -> {
            if (exExpanded.contains(folder.path)) {
                exExpanded.remove(folder.path);
            } else {
                exExpanded.add(folder.path);
            }
            renderExtractGroups(((EditText) findViewById(R.id.etExtractSearch))
                    .getText().toString().trim());
        });
        UiAnim.pressable(row);
        return row;
    }

    private View extractFolderBody(ZipGroups.Folder folder) {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10), 0, 0, dp(4));
        int cap = 100;
        int i = 0;
        for (ZipGroups.Item item : folder.files) {
            if (i >= cap) {
                TextView more = new TextView(this);
                more.setText("…and " + (folder.files.size() - i) + " more files");
                more.setTextColor(colorAttr(R.attr.appInkSoft));
                more.setTextSize(13);
                more.setPadding(0, dp(6), 0, dp(6));
                body.addView(more);
                break;
            }
            i++;
            body.addView(extractFileRow(item.baseName, item.size));
        }
        return body;
    }

    /** "A game's folder" was tapped: show the choices when a way
     *  in is ready, otherwise ask for one first. */
    private void chooseExtractGameDest() {
        String mode = PrivAccess.mode(this);
        if (PrivAccess.isPrivileged(mode)) {
            boolean ready = PrivAccess.MODE_ROOT.equals(mode)
                    ? Boolean.TRUE.equals(PrivAccess.rootKnown(this))
                    : PrivAccess.shizukuStatus(this) == PrivAccess.ShizukuStatus.READY;
            if (ready) {
                showExtractGames();
                return;
            }
        }
        if (hasAllFilesAccess() || grantUri(PackManifest.KIND_OBB) != null
                || grantUri(PackManifest.KIND_DATA) != null) {
            showExtractGames();
            return;
        }
        accessPurpose = ACCESS_FOR_EXTRACT;
        selectTab(TAB_PACK);
        hidePackSteps();
        showAccessStep();
    }

    /** The folder-grant way in for an extract destination:
     *  guided grants like the pack flow, on the Pack tab. */
    private void startExtractGrantFlow() {
        if (hasAllFilesAccess()) {
            showExtractGames();
            return;
        }
        selectTab(TAB_PACK);
        hidePackSteps();
        if (grantUri(PackManifest.KIND_OBB) == null) {
            showGrantStep(PackManifest.KIND_OBB, GRANT_FOR_EXTRACT_OBB, false);
        } else if (grantUri(PackManifest.KIND_DATA) == null) {
            showGrantStep(PackManifest.KIND_DATA, GRANT_FOR_EXTRACT_DATA, true);
        } else {
            showExtractGames();
        }
    }

    private void showExtractGames() {
        selectTab(TAB_RESTORE);
        findViewById(R.id.sectionExtract).setVisibility(View.VISIBLE);
        UiAnim.reveal(findViewById(R.id.sectionExtractDest));
        findViewById(R.id.groupExtractGames).setVisibility(View.VISIBLE);
        extractChoices.reload();
        scrollTo(R.id.sectionExtractDest);
    }

    private void setExtractDest(String kind, String ref, String label, String inner) {
        exDestKind = kind;
        exDestRef = ref;
        exDestLabel = label;
        exDestInner = inner != null ? inner : "";
        findViewById(R.id.sectionExtractDest).setVisibility(View.GONE);
        updateExtractDestUi();
        scrollTo(R.id.sectionExtract);
    }

    private void updateExtractDestUi() {
        TextView value = findViewById(R.id.tvExtractDestValue);
        if (exDestRef == null || exDestRef.isEmpty()) {
            value.setText("Choose where the files go");
        } else {
            value.setText(exDestLabel
                    + (exDestInner.isEmpty() ? "" : "/" + exDestInner));
        }
        updateExtractSpace();
    }

    /** The room check, in plain words, before anything starts:
     *  the destination needs room for the files at full size. */
    private void updateExtractSpace() {
        TextView space = findViewById(R.id.tvExtractSpace);
        Button start = findViewById(R.id.btnStartExtract);
        if (exCatalog == null) {
            space.setText("");
            start.setEnabled(false);
            return;
        }
        long need = ForeignZip.totalBytes(exCatalog);
        long free = exDestRef == null || exDestRef.isEmpty()
                ? -1 : freeSpaceFor(exDestKind, exDestRef);
        space.setTextColor(colorAttr(R.attr.appInkSoft));
        if (free >= 0 && free < need) {
            space.setText("Not enough room there: the files take "
                    + Friendly.formatBytes(need) + " when they are out, but only "
                    + Friendly.formatBytes(free) + " is free. Free up some space, "
                    + "or choose another folder.");
            space.setTextColor(colorAttr(R.attr.appError));
            start.setEnabled(false);
            return;
        }
        if (free >= 0) {
            space.setText("The files take " + Friendly.formatBytes(need)
                    + " when they are out. " + Friendly.formatBytes(free)
                    + " is free where they are going.");
        } else {
            space.setText("The files take " + Friendly.formatBytes(need)
                    + " when they are out.");
        }
        start.setEnabled(exDestRef != null && !exDestRef.isEmpty());
    }

    private long freeSpaceFor(String kind, String ref) {
        if ("path".equals(kind) || PrivAccess.isPrivileged(kind)) {
            return PackService.statFsFree(ref);
        }
        try {
            String docId = DocumentsContract.getDocumentId(Uri.parse(ref));
            if (docId != null && docId.startsWith("primary:")) {
                return PackService.statFsFree(
                        Environment.getExternalStorageDirectory().getAbsolutePath());
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    private void startExtract() {
        if (exCatalog == null || exDestRef == null || exDestRef.isEmpty()) return;
        PackJobState saved = PackJobState.load(this);
        PackJobState job;
        if (saved != null && saved.mode == PackJobState.MODE_EXTRACT
                && exZipRef.equals(saved.sourceRef)
                && exDestKind.equals(saved.destKind)
                && exDestRef.equals(saved.destRef)
                && saved.destRef2.isEmpty()) {
            job = saved;    // keep the files already out and checked
        } else {
            job = PackJobState.newExtract(exZipKind, exZipRef,
                    exDestKind, exDestRef, exDestLabel, exDestInner, exZipName);
        }
        job.manifest = PackService.manifestOf(exCatalog, exZipName);
        job.conflictPolicy = extractConflictPick;
        job.save(this);
        startJobService();
        showProgress();
    }

    // ------------------------------------------------------------------
    // Resume cards
    // ------------------------------------------------------------------

    private void refreshResumeCards() {
        // Memory only: the saved job's JSON is parsed once, off
        // the UI thread (see warmSavedJob); this runs on every
        // resume and must never touch the disk or a parser.
        PackJobState saved = PackJobState.peek();
        boolean running = PackState.get().status == PackState.Status.RUNNING;
        View packCard = findViewById(R.id.sectionResumePack);
        View restoreCard = findViewById(R.id.sectionResumeRestore);
        packCard.setVisibility(View.GONE);
        restoreCard.setVisibility(View.GONE);
        if (saved == null || running) return;
        if (saved.mode == PackJobState.MODE_PACK) {
            String body;
            int pending = PackJobState.batchPendingCount(this);
            int batchTotal = PackJobState.loadBatchTotal(this);
            if (pending > 0 && batchTotal > 0) {
                body = "A batch of " + batchTotal + " games was stopped at "
                        + saved.title + ". " + pending
                        + (pending == 1 ? " game is" : " games are")
                        + " still waiting after it.";
            } else if (saved.manifest != null) {
                body = "Packing " + saved.title + " was stopped. "
                        + saved.manifest.fileCount() + " files were already read, "
                        + "so continuing is quick.";
            } else {
                body = "Packing " + saved.title + " was stopped before it finished.";
            }
            ((TextView) findViewById(R.id.tvResumePackBody)).setText(body);
            UiAnim.reveal(packCard);
        } else if (saved.mode == PackJobState.MODE_VERIFY) {
            ((TextView) findViewById(R.id.tvResumeRestoreBody)).setText(
                    "Checking " + saved.title + " was stopped. "
                            + "Nothing was written — continuing just reads the pack again.");
            UiAnim.reveal(restoreCard);
        } else if (saved.mode == PackJobState.MODE_RESTORE) {
            int total = saved.manifest != null ? saved.manifest.fileCount() : 0;
            int done = saved.donePaths.size();
            ((TextView) findViewById(R.id.tvResumeRestoreBody)).setText(
                    "Restoring " + saved.title + " was stopped. " + done + " of " + total
                            + " files are already back and checked.");
            UiAnim.reveal(restoreCard);
        } else if (saved.mode == PackJobState.MODE_EXTRACT) {
            int total = saved.manifest != null ? saved.manifest.fileCount() : 0;
            int done = saved.donePaths.size();
            ((TextView) findViewById(R.id.tvResumeRestoreBody)).setText(
                    "Extracting " + saved.title + " was stopped. " + done + " of " + total
                            + " files are already out and checked.");
            UiAnim.reveal(restoreCard);
        }
    }

    private void resumeSavedJob() {
        if (PackJobState.isWarm()) {
            if (PackJobState.peek() == null) return;
            startJobService();
            showProgress();
            return;
        }
        executor.execute(() -> {
            PackJobState loaded = PackJobState.load(this);
            runOnUiThread(() -> {
                refreshResumeCards();
                if (loaded != null) {
                    startJobService();
                    showProgress();
                }
            });
        });
    }

    private void confirmDropJob() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Start over?")
                .setView(scrollableDialogBody("The saved progress for the stopped job will be thrown away."))
                .setNegativeButton("Keep it", null)
                .setPositiveButton("Start over", (d, w) -> {
                    PackJobState.clearSaved(this);
                    PackJobState.clearBatchQueue(this);
                    refreshResumeCards();
                })
                .create();
        makeDismissible(dialog);
        blurBehind(dialog);
        trackDialog(dialog);
        dialog.show();
    }

    // ------------------------------------------------------------------
    // Settings tab
    // ------------------------------------------------------------------

    private void wireSettingsTab() {
        findViewById(R.id.segLight).setOnClickListener(v -> setAppearance(1));
        findViewById(R.id.segDark).setOnClickListener(v -> setAppearance(2));
        findViewById(R.id.segAuto).setOnClickListener(v -> setAppearance(0));
        findViewById(R.id.btnAccessChange).setOnClickListener(v -> {
            selectTab(TAB_PACK);
            hidePackSteps();
            accessPurpose = ACCESS_FOR_PACK;
            showAccessStep();
            scrollTo(R.id.sectionAccess);
        });
        findViewById(R.id.btnShizukuGuideSettings)
                .setOnClickListener(v -> showTutorial(true, null));
        findViewById(R.id.btnRootGuideSettings)
                .setOnClickListener(v -> showTutorial(false, null));
        findViewById(R.id.btnObbChange).setOnClickListener(v -> {
            grantKindWanted = PackManifest.KIND_OBB;
            grantPurpose = GRANT_FOR_SETTINGS;
            launchGrantPicker();
        });
        findViewById(R.id.btnDataChange).setOnClickListener(v -> {
            grantKindWanted = PackManifest.KIND_DATA;
            grantPurpose = GRANT_FOR_SETTINGS;
            launchGrantPicker();
        });
        findViewById(R.id.btnDestChangeSettings).setOnClickListener(v -> {
            treePurpose = TREE_FOR_DEST;
            launchTreePicker(null);
        });
        findViewById(R.id.btnBattery).setOnClickListener(v -> openBatterySettings());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> onCheckUpdatesTapped());
        findViewById(R.id.segAccentBlue).setOnClickListener(v -> setAccent(0));
        findViewById(R.id.segAccentViolet).setOnClickListener(v -> setAccent(1));
        findViewById(R.id.segAccentTeal).setOnClickListener(v -> setAccent(2));
        findViewById(R.id.segAccentOrange).setOnClickListener(v -> setAccent(3));
        findViewById(R.id.segAccentRose).setOnClickListener(v -> setAccent(4));
        ((Switch) findViewById(R.id.switchHaptics))
                .setOnCheckedChangeListener((v, checked) -> {
                    if (refreshingSettings) return;
                    prefs.edit().putBoolean(Haptics.KEY, checked).apply();
                    if (checked) Haptics.tick(v);
                });
        ((Switch) findViewById(R.id.switchAnimations))
                .setOnCheckedChangeListener((v, checked) -> {
                    if (refreshingSettings) return;
                    prefs.edit().putBoolean(KEY_ANIMATIONS, checked).apply();
                    UiAnim.setUserEnabled(checked);
                    Haptics.tick(v);
                });
        findViewById(R.id.btnHelpGuide)
                .setOnClickListener(v -> showGuide(false));
        findViewById(R.id.btnWhatsNew).setOnClickListener(v -> showWhatsNew());
        findViewById(R.id.btnCopyCrash).setOnClickListener(v -> copyCrashReport());
        findViewById(R.id.btnReportProblem).setOnClickListener(v -> {
            Haptics.tick(v);
            FeedbackReport.show(this, "Pack by CJVFX");
        });
        findViewById(R.id.btnCloudSaveCopy).setOnClickListener(v -> {
            Haptics.tick(v);
            launchCloudPick(REQ_CLOUD_PICK);
        });
        findViewById(R.id.btnCloudShare).setOnClickListener(v -> {
            Haptics.tick(v);
            launchCloudPick(REQ_CLOUD_SHARE_PICK);
        });
    }

    // ------------------------------------------------------------------
    // Cloud backup through the user's own apps (SAF / share only).
    // Pack has no cloud and no account: it hands the file to the
    // app the user picks (their Drive, etc.), and that app does
    // any uploading. Fully optional; everything else works offline.
    // ------------------------------------------------------------------

    private void launchCloudPick(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, requestCode);
        } catch (Exception e) {
            toast("No file picker was found on this phone.");
        }
    }

    private void onCloudPackPicked(Uri uri) {
        cloudSourceUri = uri;
        cloudSourceName = displayNameOf(uri);
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_TITLE, cloudSourceName);
        try {
            startActivityForResult(intent, REQ_CLOUD_CREATE);
        } catch (Exception e) {
            toast("No app was found to save a copy to.");
        }
    }

    private void onCloudSharePicked(Uri uri) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/zip");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, displayNameOf(uri));
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(displayNameOf(uri), uri));
        try {
            startActivity(Intent.createChooser(send,
                    "Share this pack to Drive or another app"));
        } catch (Exception e) {
            toast("No app was found to share to.");
        }
    }

    private void copyPackToCloudTarget(final Uri source, final Uri target,
                                       final String name) {
        TextView status = findViewById(R.id.tvCloudStatus);
        status.setVisibility(View.VISIBLE);
        status.setText("Copying " + name + "… keep the app open.");
        executor.execute(() -> {
            long copied = 0;
            String error = null;
            try (InputStream in = getContentResolver().openInputStream(source);
                 OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
                if (in == null || out == null) {
                    throw new IOException("The file could not be opened.");
                }
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    copied += n;
                }
                out.flush();
            } catch (Exception e) {
                error = e.getMessage();
            }
            final long doneBytes = copied;
            final String doneError = error;
            runOnUiThread(() -> {
                TextView st = findViewById(R.id.tvCloudStatus);
                if (doneError == null && doneBytes > 0) {
                    Haptics.success(findViewById(android.R.id.content));
                    st.setText("Copy saved (" + Friendly.formatBytes(doneBytes)
                            + "). If you picked Drive, Drive uploads it when "
                            + "you are online — Pack itself uploaded nothing.");
                } else {
                    Haptics.error(findViewById(android.R.id.content));
                    st.setText("The copy did not finish"
                            + (doneError != null ? ": " + doneError : ".")
                            + " Your original pack is untouched.");
                }
            });
        });
    }

    private void setAppearance(int appearance) {
        Haptics.tick(findViewById(android.R.id.content));
        prefs.edit().putInt(KEY_APPEARANCE, appearance).apply();
        refreshSeg();
        recreate();
    }

    private void refreshSeg() {
        int appearance = prefs.getInt(KEY_APPEARANCE, 0);
        TextView[] segs = {findViewById(R.id.segAuto), findViewById(R.id.segLight),
                findViewById(R.id.segDark)};
        int[] values = {0, 1, 2};
        for (int i = 0; i < segs.length; i++) {
            boolean selected = values[i] == appearance;
            segs[i].setBackgroundResource(selected ? R.drawable.seg_selected : 0);
            segs[i].setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    private void refreshSettings() {
        refreshSeg();
        refreshAccentSeg();
        refreshingSettings = true;
        ((Switch) findViewById(R.id.switchHaptics))
                .setChecked(prefs.getBoolean(Haptics.KEY, true));
        ((Switch) findViewById(R.id.switchAnimations))
                .setChecked(prefs.getBoolean(KEY_ANIMATIONS, true));
        refreshingSettings = false;
        findViewById(R.id.btnCopyCrash).setVisibility(
                CrashReport.pending(this) != null ? View.VISIBLE : View.GONE);
        String modeText = GuideLogic.accessModeLabel(PrivAccess.mode(this));
        ((TextView) findViewById(R.id.tvAccessModeState)).setText(modeText);
        ((TextView) findViewById(R.id.tvObbGrantState)).setText(
                grantUri(PackManifest.KIND_OBB) != null ? "Allowed" : "Not allowed yet");
        ((TextView) findViewById(R.id.tvDataGrantState)).setText(
                grantUri(PackManifest.KIND_DATA) != null ? "Allowed" : "Not allowed yet");
        ((TextView) findViewById(R.id.tvDestState)).setText(destLabel());
        try {
            String version = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
            TextView about = findViewById(R.id.tvAboutVersion);
            about.setText(about.getText().toString().replaceFirst(
                    "Pack by CJVFX( [0-9.]+)?",
                    "Pack by CJVFX " + version));
        } catch (Exception ignored) {
        }
    }

    private void openBatterySettings() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            toast("Pack by CJVFX can already run without battery limits.");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception ignored) {
            toast("Open Settings, then Battery, and allow Pack by CJVFX to run without limits.");
        }
    }

    // ------------------------------------------------------------------
    // History tab
    // ------------------------------------------------------------------

    private void refreshHistory() {
        List<HistoryStore.Item> items = HistoryStore.load(this);
        LinearLayout list = findViewById(R.id.listHistory);
        list.removeAllViews();
        boolean empty = items.isEmpty();
        findViewById(R.id.tvHistoryEmpty).setVisibility(empty ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnHistoryPack).setVisibility(empty ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnHistoryRestore).setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) {
            findViewById(R.id.btnHistoryPack).setOnClickListener(v -> {
                Haptics.tick(v);
                selectTab(TAB_PACK);
                chooseGameSource();
            });
            findViewById(R.id.btnHistoryRestore).setOnClickListener(v -> {
                Haptics.tick(v);
                selectTab(TAB_RESTORE);
            });
        }
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        findViewById(R.id.btnClearHistory).setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) return;
        boolean first = true;
        for (HistoryStore.Item item : items) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(8), 0, dp(8));
            TextView title = new TextView(this);
            title.setText(("pack".equals(item.type) ? "Packed · "
                    : "extract".equals(item.type) ? "Extracted · "
                    : "check".equals(item.type) ? "Checked · " : "Restored · ") + item.name);
            title.setTextColor(colorAttr(R.attr.appInk));
            title.setTextSize(15);
            row.addView(title);
            TextView sub = new TextView(this);
            String when = item.when > 0 ? Friendly.formatWhen(item.when) : "";
            sub.setText((item.ok ? "Done" : "Problem") + " · " + when
                    + (item.detail != null && !item.detail.isEmpty() ? " · " + item.detail : ""));
            sub.setTextColor(colorAttr(item.ok ? R.attr.appGood : R.attr.appError));
            sub.setTextSize(13);
            row.addView(sub);
            if (!first) {
                View line = new View(this);
                line.setBackgroundColor(colorAttr(R.attr.appLine));
                list.addView(line, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
            }
            first = false;
            list.addView(row);
        }
        UiAnim.pressable(findViewById(R.id.btnClearHistory));
        findViewById(R.id.btnClearHistory).setOnClickListener(v -> {
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Clear history?")
                    .setView(scrollableDialogBody("This only clears the list. Your pack files stay where they are."))
                    .setNegativeButton("Keep", null)
                    .setPositiveButton("Clear", (d, w) -> {
                        HistoryStore.clear(this);
                        refreshHistory();
                    })
                    .create();
            makeDismissible(dialog);
            blurBehind(dialog);
            trackDialog(dialog);
            dialog.show();
        });
    }

    // ------------------------------------------------------------------
    // Phone Back button: back inside the app first, exit last.
    // The decision itself is BackNav's (desktop-tested); this
    // snapshots the screen, then carries the decision out.
    // Back only changes what is shown: it never cancels a job,
    // answers a conflict question, or writes or deletes a file.
    // ------------------------------------------------------------------

    /** Android 13+ predictive back: the system gesture/button
     *  calls this instead of onBackPressed when the manifest
     *  opts in (enableOnBackInvokedCallback). Older phones use
     *  onBackPressed below; both land in handleBack(). */
    private void registerPredictiveBack() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                    this::handleBack);
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    /** Remembers a dialog so Back dismisses it (the dialog's own
     *  window normally takes Back first; this covers every
     *  route, including predictive back). Existing dismiss
     *  listeners are left alone. */
    private void trackDialog(AlertDialog dialog) {
        openDialogs.add(dialog);
    }

    private AlertDialog topOpenDialog() {
        for (int i = openDialogs.size() - 1; i >= 0; i--) {
            AlertDialog d = openDialogs.get(i);
            if (d.isShowing()) return d;
            openDialogs.remove(i);
        }
        return null;
    }

    private boolean visible(int viewId) {
        return findViewById(viewId).getVisibility() == View.VISIBLE;
    }

    private boolean searchTextActive(int fieldId) {
        return !((EditText) findViewById(fieldId)).getText()
                .toString().trim().isEmpty();
    }

    /** Closes the browser / permission card back to the screen
     *  of the flow that opened it. */
    private void closeBrowseOrPerm(int purpose) {
        findViewById(R.id.sectionBrowse).setVisibility(View.GONE);
        findViewById(R.id.sectionPerm).setVisibility(View.GONE);
        switch (purpose) {
            case BROWSE_FOR_RESTORE:
                if (restoreManifest != null) {
                    showConfirmRestore();
                } else {
                    selectTab(TAB_RESTORE);
                }
                break;
            case BROWSE_FOR_ZIP:
                selectTab(TAB_RESTORE);
                UiAnim.reveal(findViewById(R.id.sectionExtractPick));
                scrollTo(R.id.sectionExtractPick);
                break;
            case BROWSE_FOR_PACK:
                selectTab(TAB_RESTORE);
                break;
            case BROWSE_FOR_EXTRACT_DEST:
                selectTab(TAB_RESTORE);
                UiAnim.reveal(findViewById(R.id.sectionExtractDest));
                scrollTo(R.id.sectionExtractDest);
                break;
            case BROWSE_FOR_SOURCE:
            default:
                selectTab(TAB_PACK);
                break;
        }
    }

    private void handleBack() {
        AlertDialog top = topOpenDialog();
        if (top != null && top == updateDialog && updateDownloading) {
            // The update popup locks itself while downloading;
            // Back waits with it instead of dismissing it.
            toast("The update is downloading — one moment.");
            return;
        }
        PackState state = PackState.get();
        BackNav.Snapshot s = new BackNav.Snapshot();
        s.dialogOpen = top != null;
        s.tutorialOpen = visible(R.id.sectionTutorialShizuku)
                || visible(R.id.sectionTutorialRoot);
        s.progressOpen = progressOpen;
        s.status = state.status == PackState.Status.RUNNING
                ? BackNav.STATUS_RUNNING
                : state.status == PackState.Status.DONE
                        || state.status == PackState.Status.FAILED
                        ? BackNav.STATUS_RESULT : BackNav.STATUS_IDLE;
        s.tab = currentTab;
        s.browseVisible = visible(R.id.sectionBrowse);
        s.browseCanUp = browseDir != null
                && browseDir.getParentFile() != null
                && !browseDir.equals(browseRoot);
        s.permVisible = visible(R.id.sectionPerm);
        s.grantVisible = visible(R.id.sectionGrant);
        s.accessVisible = visible(R.id.sectionAccess);
        s.gamesVisible = visible(R.id.sectionGames);
        s.scopeVisible = visible(R.id.sectionScope);
        s.confirmPackVisible = visible(R.id.sectionConfirmPack);
        s.extractDestVisible = visible(R.id.sectionExtractDest);
        s.extractVisible = visible(R.id.sectionExtract);
        s.extractPickVisible = visible(R.id.sectionExtractPick);
        s.confirmRestoreVisible = visible(R.id.sectionConfirmRestore);
        s.confirmVerifyVisible = visible(R.id.sectionConfirmVerify);
        s.batchSelectionActive = batchMode && !batchSelected.isEmpty();
        s.exitArmed = System.currentTimeMillis() - exitArmedAt < 2000;
        // Search and expanded state belong to the top screen.
        if (s.extractDestVisible && currentTab == TAB_RESTORE) {
            s.searchActive = searchTextActive(R.id.etExtractGamesSearch);
            s.expandedOpen = extractChoices != null
                    && extractChoices.hasExpanded();
        } else if (s.extractVisible && currentTab == TAB_RESTORE) {
            s.searchActive = searchTextActive(R.id.etExtractSearch);
            s.expandedOpen = !exExpanded.isEmpty();
        } else if (s.gamesVisible && currentTab == TAB_PACK) {
            s.searchActive = searchTextActive(R.id.etGamesSearch);
        }

        int action = BackNav.decide(s);
        if (action != BackNav.EXIT_TOAST && action != BackNav.EXIT) {
            exitArmedAt = 0;
        }
        switch (action) {
            case BackNav.DISMISS_DIALOG:
                top.dismiss();
                break;
            case BackNav.HIDE_TUTORIAL:
                hideTutorials();
                break;
            case BackNav.PROGRESS_MINIMIZE:
                // The job keeps running; the job bar (and any
                // waiting conflict question) stays in reach.
                hideProgress();
                break;
            case BackNav.PROGRESS_CLOSE_RESULT:
                if (state.status == PackState.Status.DONE
                        || state.status == PackState.Status.FAILED) {
                    state.backToIdle();
                }
                hideProgress();
                refreshResumeCards();
                break;
            case BackNav.CLEAR_SEARCH:
                if (s.extractDestVisible && currentTab == TAB_RESTORE) {
                    ((EditText) findViewById(R.id.etExtractGamesSearch))
                            .setText("");
                } else if (s.extractVisible
                        && currentTab == TAB_RESTORE) {
                    ((EditText) findViewById(R.id.etExtractSearch))
                            .setText("");
                } else {
                    ((EditText) findViewById(R.id.etGamesSearch))
                            .setText("");
                }
                break;
            case BackNav.CLEAR_BATCH_SELECTION:
                batchSelected.clear();
                updateBatchBar();
                if (packChoices != null) packChoices.render();
                break;
            case BackNav.COLLAPSE_EXPANDED:
                if (s.extractDestVisible && extractChoices != null) {
                    extractChoices.collapseExpanded();
                } else {
                    exExpanded.clear();
                    renderExtractGroups(((EditText) findViewById(
                            R.id.etExtractSearch)).getText()
                            .toString().trim());
                }
                break;
            case BackNav.BROWSE_UP:
                openBrowser(browseDir.getParentFile());
                break;
            case BackNav.BROWSE_CLOSE:
                closeBrowseOrPerm(browsePurpose);
                break;
            case BackNav.PERM_CLOSE:
                closeBrowseOrPerm(permPurpose);
                break;
            case BackNav.GRANT_BACK:
                findViewById(R.id.sectionGrant)
                        .setVisibility(View.GONE);
                if (grantPurpose == GRANT_FOR_EXTRACT_OBB
                        || grantPurpose == GRANT_FOR_EXTRACT_DATA) {
                    selectTab(TAB_RESTORE);
                    UiAnim.reveal(findViewById(R.id.sectionExtractDest));
                    scrollTo(R.id.sectionExtractDest);
                } else {
                    hidePackSteps();
                    showAccessStep();
                }
                break;
            case BackNav.ACCESS_BACK: {
                int purpose = accessPurpose;
                accessPurpose = ACCESS_FOR_PACK;
                accessForRestoreStart = false;
                findViewById(R.id.sectionAccess)
                        .setVisibility(View.GONE);
                if (purpose == ACCESS_FOR_RESTORE
                        && restoreManifest != null) {
                    showConfirmRestore();
                } else if (purpose == ACCESS_FOR_EXTRACT) {
                    selectTab(TAB_RESTORE);
                    UiAnim.reveal(findViewById(R.id.sectionExtractDest));
                    scrollTo(R.id.sectionExtractDest);
                } else if (purpose == ACCESS_FOR_RESTORE) {
                    selectTab(TAB_RESTORE);
                } else {
                    hidePackSteps();
                }
                break;
            }
            case BackNav.GAMES_BACK:
                batchMode = false;
                batchSelected.clear();
                ((EditText) findViewById(R.id.etGamesSearch)).setText("");
                hidePackSteps();
                if (gamesReturn == 1) showAccessStep();
                break;
            case BackNav.SCOPE_BACK:
                findViewById(R.id.sectionScope)
                        .setVisibility(View.GONE);
                UiAnim.reveal(findViewById(R.id.sectionGames));
                scrollTo(R.id.sectionGames);
                break;
            case BackNav.CONFIRM_PACK_BACK:
                countToken++;
                findViewById(R.id.sectionConfirmPack)
                        .setVisibility(View.GONE);
                if (confirmPackReturn == 3) {
                    UiAnim.reveal(findViewById(R.id.sectionScope));
                    scrollTo(R.id.sectionScope);
                } else if (confirmPackReturn == 2) {
                    UiAnim.reveal(findViewById(R.id.sectionGames));
                    scrollTo(R.id.sectionGames);
                }
                break;
            case BackNav.EXTRACT_DEST_BACK:
                findViewById(R.id.sectionExtractDest)
                        .setVisibility(View.GONE);
                scrollTo(R.id.sectionExtract);
                break;
            case BackNav.EXTRACT_BACK:
                countToken++;
                findViewById(R.id.sectionExtract)
                        .setVisibility(View.GONE);
                findViewById(R.id.sectionExtractDest)
                        .setVisibility(View.GONE);
                UiAnim.reveal(findViewById(R.id.sectionExtractPick));
                scrollTo(R.id.sectionExtractPick);
                break;
            case BackNav.EXTRACT_PICK_BACK:
                findViewById(R.id.sectionExtractPick)
                        .setVisibility(View.GONE);
                break;
            case BackNav.CONFIRM_RESTORE_BACK:
                pendingRestoreStart = false;
                findViewById(R.id.sectionConfirmRestore)
                        .setVisibility(View.GONE);
                break;
            case BackNav.CONFIRM_VERIFY_BACK:
                findViewById(R.id.sectionConfirmVerify)
                        .setVisibility(View.GONE);
                break;
            case BackNav.TAB_TO_PACK:
                selectTab(TAB_PACK);
                break;
            case BackNav.EXIT_TOAST:
                exitArmedAt = System.currentTimeMillis();
                Toast.makeText(this, "Press Back again to exit Pack",
                        Toast.LENGTH_SHORT).show();
                break;
            case BackNav.EXIT:
            default:
                finish();
                break;
        }
    }

    // ------------------------------------------------------------------
    // Progress screen + job bar
    // ------------------------------------------------------------------

    private void wireProgress() {
        findViewById(R.id.jobBar).setOnClickListener(v -> showProgress());
        findViewById(R.id.btnJobPause).setOnClickListener(v -> {
            PackState st = PackState.get();
            st.setPaused(!st.paused);
        });
        findViewById(R.id.btnPauseResume).setOnClickListener(v -> {
            PackState st = PackState.get();
            st.setPaused(!st.paused);
        });
        findViewById(R.id.btnHideProgress).setOnClickListener(v -> hideProgress());
        findViewById(R.id.btnCancelJob).setOnClickListener(v -> {
            PackState.get().requestCancel();
            hideProgress();
        });
        // "Ask me" conflict answers. Recording an answer is a few
        // field writes in PackState — it never blocks this thread;
        // the job thread wakes up and carries on by itself.
        findViewById(R.id.btnConflictReplace).setOnClickListener(v ->
                PackState.get().answerConflict(Packer.CONFLICT_REPLACE, false));
        findViewById(R.id.btnConflictSkip).setOnClickListener(v ->
                PackState.get().answerConflict(Packer.CONFLICT_SKIP, false));
        findViewById(R.id.btnConflictReplaceAll).setOnClickListener(v ->
                PackState.get().answerConflict(Packer.CONFLICT_REPLACE, true));
        findViewById(R.id.btnConflictSkipAll).setOnClickListener(v ->
                PackState.get().answerConflict(Packer.CONFLICT_SKIP, true));
        findViewById(R.id.btnCloseProgress).setOnClickListener(v -> {
            PackState st = PackState.get();
            if (st.status == PackState.Status.DONE || st.status == PackState.Status.FAILED) {
                st.backToIdle();
            }
            hideProgress();
            refreshResumeCards();
        });
        findViewById(R.id.btnResultDetails).setOnClickListener(v -> {
            TextView details = findViewById(R.id.tvResultDetails);
            boolean show = details.getVisibility() != View.VISIBLE;
            if (show) {
                UiAnim.expand(details);
            } else {
                UiAnim.collapse(details);
            }
            ((TextView) findViewById(R.id.btnResultDetails))
                    .setText(show ? "Hide details" : "Show details");
        });
    }

    private void showProgress() {
        progressOpen = true;
        View screen = findViewById(R.id.sectionProgress);
        screen.animate().cancel();
        screen.setVisibility(View.VISIBLE);
        // The job bar renders above the progress screen, so it goes
        // away instantly here; refreshFromState fades it in and out
        // while the user is on the tabs.
        jobBarShown = false;
        View jobBar = findViewById(R.id.jobBar);
        jobBar.animate().cancel();
        jobBar.setVisibility(View.GONE);
        jobBar.setAlpha(1f);
        jobBar.setTranslationY(0f);
        View tabBar = findViewById(R.id.tabBar);
        tabBar.animate().cancel();
        if (UiAnim.on() && tabBar.getVisibility() == View.VISIBLE) {
            // The bar floats above the progress screen, so it fades
            // and sinks away while the screen rises over it.
            tabBar.animate().alpha(0f).translationY(dp(24)).setDuration(180)
                    .setInterpolator(UiAnim.EASE_OUT)
                    .withEndAction(() -> {
                        if (progressOpen) {
                            tabBar.setVisibility(View.GONE);
                            tabBar.setAlpha(1f);
                            tabBar.setTranslationY(0f);
                        }
                    }).start();
        } else {
            tabBar.setVisibility(View.GONE);
            tabBar.setAlpha(1f);
            tabBar.setTranslationY(0f);
        }
        if (UiAnim.on()) {
            screen.setAlpha(0f);
            screen.setTranslationY(dp(28));
            screen.animate().alpha(1f).translationY(0f).setDuration(290)
                    .setInterpolator(UiAnim.EASE_OUT).start();
        } else {
            screen.setAlpha(1f);
            screen.setTranslationY(0f);
        }
        refreshFromState();
    }

    private void hideProgress() {
        progressOpen = false;
        View screen = findViewById(R.id.sectionProgress);
        screen.animate().cancel();
        View tabBar = findViewById(R.id.tabBar);
        tabBar.animate().cancel();
        tabBar.setVisibility(View.VISIBLE);
        if (UiAnim.on()) {
            tabBar.setAlpha(0f);
            tabBar.setTranslationY(dp(24));
            tabBar.animate().alpha(1f).translationY(0f).setDuration(260)
                    .setInterpolator(UiAnim.EASE_OUT).start();
            screen.animate().alpha(0f).translationY(dp(16)).setDuration(220)
                    .setInterpolator(UiAnim.EASE_OUT)
                    .withEndAction(() -> {
                        if (!progressOpen) {
                            screen.setVisibility(View.GONE);
                            screen.setAlpha(1f);
                            screen.setTranslationY(0f);
                        }
                    }).start();
        } else {
            tabBar.setAlpha(1f);
            tabBar.setTranslationY(0f);
            screen.setVisibility(View.GONE);
        }
        refreshFromState();
    }

    /** Slides and fades the floating job bar in or out, once per change. */
    private void setJobBar(boolean show) {
        View bar = findViewById(R.id.jobBar);
        if (show == jobBarShown) return; // no change; an animation may be running
        jobBarShown = show;
        bar.animate().cancel();
        if (show) {
            bar.setVisibility(View.VISIBLE);
            if (UiAnim.on()) {
                bar.setAlpha(0f);
                bar.setTranslationY(dp(20));
                bar.animate().alpha(1f).translationY(0f).setDuration(280)
                        .setInterpolator(UiAnim.EASE_OUT).start();
            } else {
                bar.setAlpha(1f);
                bar.setTranslationY(0f);
            }
        } else if (UiAnim.on() && bar.getVisibility() == View.VISIBLE) {
            bar.animate().alpha(0f).translationY(dp(14)).setDuration(180)
                    .setInterpolator(UiAnim.EASE_OUT)
                    .withEndAction(() -> {
                        if (!jobBarShown) {
                            bar.setVisibility(View.GONE);
                            bar.setAlpha(1f);
                            bar.setTranslationY(0f);
                        }
                    }).start();
        } else {
            bar.setVisibility(View.GONE);
            bar.setAlpha(1f);
            bar.setTranslationY(0f);
        }
    }

    private void refreshFromState() {
        PackState st = PackState.get();
        // An update popup that waited out a running job gets its
        // moment as soon as no job is running anymore.
        if (st.status != PackState.Status.RUNNING && updatePopupDeferred) {
            maybeShowUpdatePopup();
        }
        // Job bar.
        boolean jobActive = st.status == PackState.Status.RUNNING;
        setJobBar(jobActive && !progressOpen);
        if (jobActive) {
            String file = st.currentFile != null && !st.currentFile.isEmpty()
                    ? Friendly.shortName(st.currentFile)
                    : PackService.phaseLabel(st.phase);
            if (st.conflictFile != null) {
                ((TextView) findViewById(R.id.tvJobFile)).setText(
                        "Needs your answer · " + Friendly.shortName(st.conflictFile));
                ((TextView) findViewById(R.id.tvJobPercent)).setText(
                        "A file is already there");
            } else if (st.batchLabel != null && !st.batchLabel.isEmpty()
                    && st.mode == PackState.Mode.PACK) {
                ((TextView) findViewById(R.id.tvJobFile)).setText(
                        st.paused ? "Paused · " + st.batchLabel : st.batchLabel);
                ((TextView) findViewById(R.id.tvJobPercent)).setText(
                        PackService.phaseLabel(st.phase) + " · " + st.percent() + "%"
                                + " · " + file);
            } else {
                ((TextView) findViewById(R.id.tvJobFile)).setText(
                        st.paused ? "Paused · " + file : file);
                ((TextView) findViewById(R.id.tvJobPercent)).setText(
                        PackService.phaseLabel(st.phase) + " · " + st.percent() + "%");
            }
            ((TextView) findViewById(R.id.btnJobPause)).setText(st.paused ? "Resume" : "Pause");
            ((PackMascotView) findViewById(R.id.mascotJob)).setMood(moodFor(st));
        }
        // Main mascot follows the job too.
        ((PackMascotView) findViewById(R.id.mascotMain)).setMood(
                jobActive ? moodFor(st) : PackMascotView.Mood.IDLE);
        if (!progressOpen) return;

        PackMascotView mascot = findViewById(R.id.mascotProgress);
        if (st.status == PackState.Status.RUNNING) {
            View runGroup = findViewById(R.id.groupRunning);
            boolean runWasGone = runGroup.getVisibility() != View.VISIBLE;
            runGroup.setVisibility(View.VISIBLE);
            findViewById(R.id.groupResult).setVisibility(View.GONE);
            if (runWasGone) UiAnim.fadeIn(runGroup);
            // An open conflict question takes over the running
            // group: the job is waiting, the mascot waits with it.
            boolean conflict = st.conflictFile != null;
            View conflictGroup = findViewById(R.id.groupConflict);
            conflictGroup.setVisibility(conflict ? View.VISIBLE : View.GONE);
            if (conflict) {
                if (!st.conflictFile.equals(conflictShownFor)) {
                    conflictShownFor = st.conflictFile;
                    Haptics.tick(conflictGroup);
                    ((TextView) findViewById(R.id.tvConflictFile)).setText(st.conflictFile);
                    UiAnim.fadeIn(conflictGroup);
                }
                mascot.setMood(PackMascotView.Mood.PAUSED);
            } else {
                conflictShownFor = null;
                mascot.setMood(moodFor(st));
            }
            ((TextView) findViewById(R.id.tvPhase)).setText(conflict
                    ? "Waiting for your answer"
                    : st.paused ? "Paused" : PackService.phaseLabel(st.phase));
            ((TextView) findViewById(R.id.tvPercent)).setText(st.percent() + "%");
            ((ProgressBar) findViewById(R.id.progressBar)).setProgress(st.percent(), true);
            ((TextView) findViewById(R.id.tvCurrentFile)).setText(
                    st.currentFile != null ? st.currentFile : "");
            ((TextView) findViewById(R.id.tvCurrentCount)).setText(
                    st.totalFiles > 0 ? "File " + st.currentIndex + " of " + st.totalFiles : "");
            ((ProgressBar) findViewById(R.id.progressFile))
                    .setProgress(st.currentFilePercent(), true);
            ((TextView) findViewById(R.id.tvRunDest)).setText(st.destDisplay);
            ((Button) findViewById(R.id.btnPauseResume)).setText(st.paused ? "Resume" : "Pause");
        } else if (st.status == PackState.Status.DONE || st.status == PackState.Status.FAILED) {
            View resultGroup = findViewById(R.id.groupResult);
            boolean resultWasGone = resultGroup.getVisibility() != View.VISIBLE;
            findViewById(R.id.groupRunning).setVisibility(View.GONE);
            resultGroup.setVisibility(View.VISIBLE);
            if (resultWasGone) {
                UiAnim.fadeIn(resultGroup);
                if (st.status == PackState.Status.DONE) {
                    Haptics.success(resultGroup);
                } else {
                    Haptics.error(resultGroup);
                }
            }
            showResult(st, mascot);
        }
    }

    private PackMascotView.Mood moodFor(PackState st) {
        if (st.paused) return PackMascotView.Mood.PAUSED;
        switch (st.phase) {
            case Packer.PHASE_WRITE: return PackMascotView.Mood.PRESSING;
            case Packer.PHASE_READ:
            case Packer.PHASE_CHECK:
            case Packer.PHASE_RESTORE:
                return PackMascotView.Mood.LOADING;
            default: return PackMascotView.Mood.LOADING;
        }
    }

    private void showResult(PackState st, PackMascotView mascot) {
        TextView title = findViewById(R.id.tvResultTitle);
        TextView body = findViewById(R.id.tvResultBody);
        TextView where = findViewById(R.id.tvResultWhere);
        LinearLayout list = findViewById(R.id.listResult);
        list.removeAllViews();
        TextView details = findViewById(R.id.tvResultDetails);
        details.animate().cancel();
        details.setVisibility(View.GONE);
        details.setAlpha(1f);
        details.getLayoutParams().height =
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
        findViewById(R.id.btnResultDetails).setVisibility(View.GONE);

        if (st.status == PackState.Status.FAILED) {
            mascot.setMood(PackMascotView.Mood.ERROR);
            title.setText(st.mode == PackState.Mode.RESTORE ? "Restore stopped"
                    : st.mode == PackState.Mode.EXTRACT ? "Extraction stopped"
                    : st.mode == PackState.Mode.VERIFY ? "Check stopped"
                    : "Packing stopped");
            body.setText(st.errorMessage != null ? st.errorMessage
                    : "Something went wrong. Please try again.");
            where.setText("");
            list.setVisibility(View.GONE);
            return;
        }

        mascot.setMood(PackMascotView.Mood.DONE);
        if (st.mode == PackState.Mode.PACK && st.batchSummary != null
                && !st.batchSummary.isEmpty()) {
            // A finished batch: one line per game, good or bad.
            title.setText("Batch finished");
            int okCount = 0;
            for (String line : st.batchSummary) {
                if (line.contains(" — packed (")) okCount++;
            }
            body.setText(okCount + " of " + st.batchSummary.size()
                    + (st.batchSummary.size() == 1 ? " game" : " games") + " packed.");
            where.setText("The packs are in " + destLabel());
            list.setVisibility(View.VISIBLE);
            for (String line : st.batchSummary) {
                addResultRow(list, line, "", "");
            }
        } else if (st.mode == PackState.Mode.VERIFY && st.checkResult != null) {
            Packer.CheckResult r = st.checkResult;
            if (r.ok) {
                title.setText("Pack checked — all good");
                body.setText(r.checkedFiles
                        + (r.checkedFiles == 1 ? " file" : " files")
                        + " · " + Friendly.formatBytes(
                                st.manifest != null ? st.manifest.totalBytes() : 0)
                        + "\nEvery file matches the fingerprint recorded "
                        + "when the pack was made.");
                where.setText("");
                list.setVisibility(View.VISIBLE);
                addCheckedRows(list, st.files, null);
            } else {
                mascot.setMood(PackMascotView.Mood.ERROR);
                title.setText("Check found problems");
                body.setText(r.checkedFiles + " files checked out. "
                        + r.problems.size()
                        + (r.problems.size() == 1 ? " problem" : " problems")
                        + " — the files below are missing from the pack or "
                        + "do not match their fingerprints, so this pack "
                        + "should not be trusted as it is.");
                where.setText("");
                list.setVisibility(View.VISIBLE);
                int shown = 0;
                for (String problem : r.problems) {
                    if (shown >= RESULT_ROW_CAP) break;
                    addResultRow(list, problem, "", "");
                    shown++;
                }
                if (r.problems.size() > shown) {
                    addMoreRow(list, r.problems.size() - shown);
                }
            }
        } else if (st.mode == PackState.Mode.PACK && st.packResult != null) {
            Packer.PackResult r = st.packResult;
            title.setText("Your pack is ready");
            int saved = r.savedPercent();
            String honest;
            if (saved <= 5) {
                honest = "Most of this game's files were already squeezed, so the pack "
                        + "is almost the same size. It is still one checked file that is "
                        + "easy to share and put back.";
            } else {
                honest = "The pack is " + saved + "% smaller than the original files.";
            }
            String scopeLine = "";
            if (st.manifest != null) {
                if (PackManifest.KIND_OBB.equals(st.manifest.kind)) {
                    scopeLine = "Packed: OBB only";
                } else if (PackManifest.KIND_DATA.equals(st.manifest.kind)) {
                    scopeLine = "Packed: Data only";
                } else if (PackManifest.KIND_BOTH.equals(st.manifest.kind)) {
                    scopeLine = "Packed: both folders";
                }
                if (!scopeLine.isEmpty()) {
                    scopeLine += " — " + Friendly.formatBytes(r.totalOriginalBytes) + "\n";
                }
            }
            body.setText(scopeLine + Friendly.formatBytes(st.archiveBytes) + " · "
                    + r.fileCount + (r.fileCount == 1 ? " file" : " files") + "\n" + honest);
            where.setText("Saved to " + st.destDisplay);
            list.setVisibility(View.VISIBLE);
            if (st.manifest != null) {
                int totalFiles = 0;
                for (PackManifest.FileRec f : st.manifest.files) {
                    if (!f.directory) totalFiles++;
                }
                int shown = 0;
                for (PackManifest.FileRec f : st.manifest.files) {
                    if (f.directory) continue;
                    if (shown >= RESULT_ROW_CAP) break;
                    addResultRow(list, f.path,
                            PackManifest.METHOD_DEFLATED.equals(f.method)
                                    ? "squeezed smaller" : "kept as-is",
                            Friendly.formatBytes(f.size));
                    shown++;
                }
                if (totalFiles > shown) addMoreRow(list, totalFiles - shown);
                findViewById(R.id.btnResultDetails).setVisibility(View.VISIBLE);
                // The full manifest text can run to megabytes for
                // a big game; build it off the UI thread. The
                // details view stays hidden until tapped anyway.
                details.setText("");
                final PackManifest mf = st.manifest;
                final int rToken = ++resultToken;
                executor.execute(() -> {
                    String json = mf.toJson();
                    runOnUiThread(() -> {
                        if (rToken == resultToken
                                && PackState.get().manifest == mf) {
                            details.setText(json);
                        }
                    });
                });
            }
        } else if (st.mode == PackState.Mode.RESTORE && st.restoreResult != null) {
            Packer.RestoreResult r = st.restoreResult;
            if (r.failures.isEmpty()) {
                title.setText("Files are back");
                String text = r.restoredCount
                        + (r.restoredCount == 1 ? " file" : " files") + " put back and checked";
                if (r.skippedCount > 0) {
                    text += "\n" + r.skippedCount + " were already there and still good";
                }
                text += conflictSkipText(r.conflictSkipped);
                if (st.backupNote != null && !st.backupNote.isEmpty()) {
                    text += "\n" + st.backupNote + ".";
                }
                body.setText(text);
                where.setText("Put in " + st.destDisplay);
                list.setVisibility(View.VISIBLE);
                addCheckedRows(list, st.files, new HashSet<>(r.conflictSkipped));
            } else {
                mascot.setMood(PackMascotView.Mood.ERROR);
                title.setText("Some files did not check out");
                body.setText(r.restoredCount + " files are back. " + r.failures.size()
                        + (r.failures.size() == 1 ? " file" : " files")
                        + " did not match the pack, so the bad copies were removed. "
                        + "Nothing broken was left in your game."
                        + conflictSkipText(r.conflictSkipped)
                        + (st.backupNote != null && !st.backupNote.isEmpty()
                                ? "\n" + st.backupNote + "." : ""));
                where.setText("Tap Done, then Continue restoring to try the missing files again.");
                list.setVisibility(View.VISIBLE);
                int shown = 0;
                for (Packer.FailedFile f : r.failures) {
                    if (shown >= RESULT_ROW_CAP) break;
                    addResultRow(list, f.path, f.reason, "");
                    shown++;
                }
                for (String skipped : r.conflictSkipped) {
                    if (shown >= RESULT_ROW_CAP) break;
                    addResultRow(list, skipped, "skipped — already there", "");
                    shown++;
                }
                int totalRows = r.failures.size() + r.conflictSkipped.size();
                if (totalRows > shown) {
                    addMoreRow(list, totalRows - shown);
                }
            }
        } else if (st.mode == PackState.Mode.EXTRACT && st.extractResult != null) {
            ForeignZip.ExtractResult r = st.extractResult;
            Set<String> failed = new HashSet<>();
            for (Packer.FailedFile f : r.failures) failed.add(f.path);
            if (r.failures.isEmpty()) {
                title.setText("Files are out");
                String text = r.extractedCount
                        + (r.extractedCount == 1 ? " file" : " files")
                        + " taken out and checked";
                if (r.skippedCount > 0) {
                    text += "\n" + r.skippedCount
                            + " were already out from an earlier try and still good";
                }
                text += conflictSkipText(r.conflictSkipped);
                body.setText(text);
                where.setText("Put in " + st.destDisplay);
                list.setVisibility(View.VISIBLE);
                addCheckedRows(list, st.files, new HashSet<>(r.conflictSkipped));
            } else if (r.stoppedEarly) {
                mascot.setMood(PackMascotView.Mood.ERROR);
                title.setText("Extraction stopped");
                body.setText("The file " + Friendly.shortName(r.stoppedAt)
                        + " did not check out — it may be damaged, so nothing after "
                        + "it was taken out. The files already taken out were left in "
                        + "place, and the ZIP itself was not changed."
                        + conflictSkipText(r.conflictSkipped));
                where.setText("Tap Done, then Continue to go on from where it stopped.");
                list.setVisibility(View.VISIBLE);
                Set<String> exSkip = new HashSet<>(r.conflictSkipped);
                boolean pastStop = false;
                int shown = 0;
                for (PackState.FileItem f : st.files) {
                    boolean isStop = f.name.equals(r.stoppedAt);
                    if (shown < RESULT_ROW_CAP) {
                        if (isStop) {
                            addResultRow(list, f.name, "did not check out", "");
                        } else if (pastStop) {
                            addResultRow(list, f.name, "not taken out", "");
                        } else if (exSkip.contains(f.name)) {
                            addResultRow(list, f.name, "skipped — already there", "");
                        } else {
                            addResultRow(list, f.name, "checked",
                                    Friendly.formatBytes(f.size));
                        }
                        shown++;
                    }
                    if (isStop) pastStop = true;
                }
                if (st.files.size() > shown) addMoreRow(list, st.files.size() - shown);
            } else {
                title.setText("Files are out, with notes");
                body.setText(r.extractedCount + " files were taken out and checked. "
                        + r.failures.size()
                        + (r.failures.size() == 1 ? " file" : " files")
                        + " could not be taken out — they are listed below."
                        + conflictSkipText(r.conflictSkipped));
                where.setText("Put in " + st.destDisplay);
                list.setVisibility(View.VISIBLE);
                Set<String> exSkip = new HashSet<>(r.conflictSkipped);
                int totalRows = r.failures.size();
                for (PackState.FileItem f : st.files) {
                    if (!failed.contains(f.name)) totalRows++;
                }
                int shown = 0;
                for (Packer.FailedFile f : r.failures) {
                    if (shown >= RESULT_ROW_CAP) break;
                    addResultRow(list, f.path, f.reason, "");
                    shown++;
                }
                for (PackState.FileItem f : st.files) {
                    if (failed.contains(f.name)) continue;
                    if (shown >= RESULT_ROW_CAP) break;
                    if (exSkip.contains(f.name)) {
                        addResultRow(list, f.name, "skipped — already there", "");
                    } else {
                        addResultRow(list, f.name, "checked",
                                Friendly.formatBytes(f.size));
                    }
                    shown++;
                }
                if (totalRows > shown) addMoreRow(list, totalRows - shown);
            }
        }
    }

    /** "Checked" rows for a finished job's files, capped at
     *  RESULT_ROW_CAP with a summary row for the rest. */
    private void addCheckedRows(LinearLayout list, List<PackState.FileItem> files) {
        addCheckedRows(list, files, null);
    }

    /** As above, except the files in {@code conflictSkipped}:
     *  they were left in place untouched, so their rows say
     *  "skipped — already there" and show no size — calling them
     *  "checked" would not be true. */
    private void addCheckedRows(LinearLayout list, List<PackState.FileItem> files,
                                Set<String> conflictSkipped) {
        int shown = 0;
        for (PackState.FileItem f : files) {
            if (shown >= RESULT_ROW_CAP) break;
            boolean skipped = conflictSkipped != null && conflictSkipped.contains(f.name);
            addResultRow(list, f.name,
                    skipped ? "skipped — already there" : "checked",
                    skipped ? "" : Friendly.formatBytes(f.size));
            shown++;
        }
        if (files.size() > shown) addMoreRow(list, files.size() - shown);
    }

    /** The plain sentence naming the conflict-skipped files in a
     *  result, or "" when there were none. Skipped files were not
     *  written and not checked, and the sentence says so. */
    private static String conflictSkipText(List<String> conflictSkipped) {
        if (conflictSkipped == null || conflictSkipped.isEmpty()) return "";
        return "\nSkipped " + conflictSkipped.size()
                + (conflictSkipped.size() == 1 ? " file" : " files")
                + " — already there, so the copies in place were left as they"
                + " were (not checked)";
    }

    private void addMoreRow(LinearLayout list, int remaining) {
        TextView tv = new TextView(this);
        tv.setText("…and " + remaining + " more files");
        tv.setTextColor(colorAttr(R.attr.appInkSoft));
        tv.setTextSize(13);
        tv.setPadding(0, dp(9), 0, dp(9));
        list.addView(tv);
    }

    private void addResultRow(LinearLayout list, String name, String note, String size) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(9), 0, dp(9));
        TextView title = new TextView(this);
        title.setText(name);
        title.setTextColor(colorAttr(R.attr.appInk));
        title.setTextSize(14);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(title);
        TextView sub = new TextView(this);
        sub.setText(size.isEmpty() ? note : note + " · " + size);
        sub.setTextColor(colorAttr(R.attr.appInkSoft));
        sub.setTextSize(12);
        row.addView(sub);
        list.addView(row);
        View line = new View(this);
        line.setBackgroundColor(colorAttr(R.attr.appLine));
        list.addView(line, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
    }

    // ------------------------------------------------------------------
    // Activity results
    // ------------------------------------------------------------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FeedbackReport.handleActivityResult(
                this, requestCode, resultCode, data)) return;
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_PICK_PACK) {
            if (data.getData() != null) onPackPicked(data.getData());
            return;
        }
        if (requestCode == REQ_PICK_ZIP) {
            if (data.getData() != null) onZipPicked(data.getData());
            return;
        }
        if (requestCode == REQ_CLOUD_PICK) {
            if (data.getData() != null) onCloudPackPicked(data.getData());
            return;
        }
        if (requestCode == REQ_CLOUD_SHARE_PICK) {
            if (data.getData() != null) onCloudSharePicked(data.getData());
            return;
        }
        if (requestCode == REQ_CLOUD_CREATE) {
            if (data.getData() != null && cloudSourceUri != null) {
                copyPackToCloudTarget(cloudSourceUri, data.getData(),
                        cloudSourceName);
            }
            return;
        }
        Uri treeUri = data.getData();
        if (treeUri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
        }
        if (requestCode == REQ_GRANT) {
            onGrantPicked(treeUri);
        } else if (requestCode == REQ_TREE) {
            onTreePicked(treeUri);
        }
    }

    private void onGrantPicked(Uri treeUri) {
        String expected = "primary:Android/"
                + (PackManifest.KIND_OBB.equals(grantKindWanted) ? "obb" : "data");
        String picked = DocumentsContract.getTreeDocumentId(treeUri);
        if (!expected.equals(picked)) {
            toast("Please choose the " + expected.replace("primary:", "") + " folder itself.");
            return;
        }
        prefs.edit().putString(grantPrefKey(grantKindWanted), treeUri.toString()).apply();
        findViewById(R.id.sectionGrant).setVisibility(View.GONE);
        refreshSettings();
        switch (grantPurpose) {
            case GRANT_FOR_PACK_OBB:
                if (grantUri(PackManifest.KIND_DATA) == null) {
                    showGrantStep(PackManifest.KIND_DATA, GRANT_FOR_PACK_DATA, true);
                } else {
                    showGameChoices();
                }
                break;
            case GRANT_FOR_PACK_DATA:
                showGameChoices();
                break;
            case GRANT_FOR_EXTRACT_OBB:
                if (grantUri(PackManifest.KIND_DATA) == null) {
                    showGrantStep(PackManifest.KIND_DATA, GRANT_FOR_EXTRACT_DATA, true);
                } else {
                    showExtractGames();
                }
                break;
            case GRANT_FOR_EXTRACT_DATA:
                showExtractGames();
                break;
            case GRANT_FOR_RESTORE:
                if (restoreManifest != null
                        && PackManifest.KIND_BOTH.equals(restoreManifest.kind)
                        && (grantUri(PackManifest.KIND_OBB) == null
                                || grantUri(PackManifest.KIND_DATA) == null)
                        && !hasAllFilesAccess()) {
                    grantKindWanted = grantUri(PackManifest.KIND_OBB) == null
                            ? PackManifest.KIND_OBB : PackManifest.KIND_DATA;
                    launchGrantPicker();
                    break;
                }
                setDefaultRestoreDest();
                showConfirmRestore();
                if (pendingRestoreStart) {
                    pendingRestoreStart = false;
                    startRestore();
                }
                break;
            default:
                break;
        }
    }

    private void onTreePicked(Uri treeUri) {
        String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId);
        String name = docName(docUri);
        switch (treePurpose) {
            case TREE_FOR_SOURCE:
                selScopeNote = "";
                selGameVersionName = "";
                selGameVersionCode = -1;
                selectSource("saf-tree", docUri.toString(),
                        PackManifest.KIND_FOLDER, "", name);
                break;
            case TREE_FOR_DEST:
                prefs.edit()
                        .putString(KEY_DEST_KIND, "saf-tree")
                        .putString(KEY_DEST_REF, docUri.toString())
                        .putString(KEY_DEST_LABEL, name)
                        .apply();
                ((TextView) findViewById(R.id.tvDestValue)).setText(
                        destLabel() + "/" + packFileName());
                refreshSettings();
                break;
            case TREE_FOR_DEST_START:
                prefs.edit()
                        .putString(KEY_DEST_KIND, "saf-tree")
                        .putString(KEY_DEST_REF, docUri.toString())
                        .putString(KEY_DEST_LABEL, name)
                        .apply();
                startPack();
                break;
            case TREE_FOR_BATCH_START:
                prefs.edit()
                        .putString(KEY_DEST_KIND, "saf-tree")
                        .putString(KEY_DEST_REF, docUri.toString())
                        .putString(KEY_DEST_LABEL, name)
                        .apply();
                pendingBatchStart = false;
                startBatch();
                break;
            case TREE_FOR_RESTORE_DEST:
            case TREE_FOR_RESTORE_START:
                restoreDestKind = "saf-tree";
                restoreDestRef = docUri.toString();
                restoreDestRef2 = "";
                restoreDestLabel = name;
                restoreDestInner = "";
                showConfirmRestore();
                if (treePurpose == TREE_FOR_RESTORE_START) startRestore();
                break;
            case TREE_FOR_EXTRACT_DEST:
                selectTab(TAB_RESTORE);
                findViewById(R.id.sectionExtract).setVisibility(View.VISIBLE);
                setExtractDest("saf-tree", docUri.toString(), name, "");
                break;
            default:
                break;
        }
    }

    private String docName(Uri docUri) {
        try (Cursor c = getContentResolver().query(docUri,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Exception ignored) {
        }
        return "folder";
    }

    private String displayNameOf(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Exception ignored) {
        }
        return "pack.zip";
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private void startJobService() {
        Intent intent = new Intent(this, PackService.class).setAction(PackService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void scrollTo(int viewId) {
        View target = findViewById(viewId);
        View scroll = findViewById(R.id.scrollMain);
        scroll.post(() -> ((android.widget.ScrollView) scroll).smoothScrollTo(0, target.getTop()));
    }

    /** A ScrollView whose height never passes ~58% of the
     *  screen, so a long dialog body scrolls inside its card
     *  instead of pushing the title/buttons off screen. */
    private ScrollView cappedScrollView() {
        return new ScrollView(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int max = (int) (getResources().getDisplayMetrics()
                        .heightPixels * 0.58f);
                super.onMeasure(widthSpec, View.MeasureSpec
                        .makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
    }

    /** Long dialog text in a capped ScrollView; the dialog's
     *  own title and buttons stay pinned and visible. */
    private View scrollableDialogBody(CharSequence body) {
        ScrollView scroll = cappedScrollView();
        TextView text = new TextView(this);
        text.setText(body);
        text.setTextSize(15);
        text.setTextColor(colorAttr(R.attr.appInkSoft));
        text.setPadding(dp(24), dp(6), dp(24), dp(8));
        scroll.addView(text);
        return scroll;
    }

    /** Update popup: only the what's-new text scrolls (capped);
     *  label, download progress and status stay pinned below
     *  it, and the dialog buttons stay on screen. */
    private void scrollPopupWhatsNew(View content, TextView whats) {
        if (!(content instanceof LinearLayout)) return;
        LinearLayout box = (LinearLayout) content;
        int index = box.indexOfChild(whats);
        if (index < 0) return;
        box.removeView(whats);
        ScrollView scroll = cappedScrollView();
        scroll.addView(whats);
        box.addView(scroll, index, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Every dialog can be left the same ways: its button,
     *  Back, or a tap outside. */
    private void makeDismissible(AlertDialog dialog) {
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);
    }

    private void blurBehind(AlertDialog dialog) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            WindowManager.LayoutParams lp = dialog.getWindow().getAttributes();
            lp.setBlurBehindRadius(60);
            dialog.getWindow().setAttributes(lp);
        }
    }


    // Less scrolling (v0.11): a sticky copy of the main button
    // appears above the tab bar whenever the real main button is
    // below the fold, so the next step is always one tap away.
    // It mirrors the real button's text/enabled state and simply
    // presses it. Expandable sections keep long lists and
    // secondary options folded until asked for.
    private Button stickyPrimary;
    private Button stickyTarget;
    private final Handler stickyHandler =
            new Handler(Looper.getMainLooper());
    private final Runnable stickyTick = new Runnable() {
        @Override public void run() {
            refreshStickyPrimary();
            stickyHandler.postDelayed(this, 350);
        }
    };

    private void setupLessScrolling(int[] primaryIds) {
        stickyPrimary = findViewById(R.id.btnStickyPrimary);
        stickyPrimary.setOnClickListener(v -> {
            if (stickyTarget != null && stickyTarget.isShown()) {
                stickyTarget.performClick();
            }
        });
        stickyPrimary.setTag(primaryIds);
        stickyHandler.post(stickyTick);
    }

    private void refreshStickyPrimary() {
        if (stickyPrimary == null) return;
        View job = findViewById(R.id.jobBar);
        if (job != null && job.getVisibility() == View.VISIBLE) {
            stickyPrimary.setVisibility(View.GONE);
            return;
        }
        int rootH = findViewById(android.R.id.content).getHeight();
        if (rootH <= 0) return;
        int fold = rootH - dp(176);
        Button best = null;
        int bestTop = Integer.MAX_VALUE;
        int[] loc = new int[2];
        for (int id : (int[]) stickyPrimary.getTag()) {
            View v = findViewById(id);
            if (!(v instanceof Button) || !v.isShown()) continue;
            v.getLocationOnScreen(loc);
            if (loc[1] >= fold && loc[1] < bestTop) {
                best = (Button) v;
                bestTop = loc[1];
            }
        }
        if (best == null) {
            stickyTarget = null;
            stickyPrimary.setVisibility(View.GONE);
            return;
        }
        stickyTarget = best;
        stickyPrimary.setText(best.getText());
        stickyPrimary.setEnabled(best.isEnabled());
        stickyPrimary.setVisibility(View.VISIBLE);
    }

    private void wireToggle(int buttonId, int boxId,
                            String showText, String hideText) {
        Button btn = findViewById(buttonId);
        View box = findViewById(boxId);
        if (btn == null || box == null) return;
        btn.setOnClickListener(v -> {
            boolean show = box.getVisibility() != View.VISIBLE;
            box.setVisibility(show ? View.VISIBLE : View.GONE);
            btn.setText(show ? hideText : showText);
        });
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
