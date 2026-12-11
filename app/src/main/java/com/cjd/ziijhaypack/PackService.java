package com.cjd.ziijhaypack;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * Runs pack and restore jobs in the background as a foreground
 * service, with a progress notification the user can pause, resume
 * or stop. All live progress is published to {@link PackState},
 * which the progress screen and the floating job bar observe.
 */
public class PackService extends Service {

    public static final String ACTION_START = "com.cjd.ziijhaypack.action.START";
    public static final String ACTION_PAUSE = "com.cjd.ziijhaypack.action.PAUSE";
    public static final String ACTION_RESUME = "com.cjd.ziijhaypack.action.RESUME";
    public static final String ACTION_CANCEL = "com.cjd.ziijhaypack.action.CANCEL";
    // Answers to an open "Ask me" conflict question, tapped on the
    // question notification while the app is in the background.
    public static final String ACTION_CONFLICT_REPLACE =
            "com.cjd.ziijhaypack.action.CONFLICT_REPLACE";
    public static final String ACTION_CONFLICT_SKIP =
            "com.cjd.ziijhaypack.action.CONFLICT_SKIP";
    public static final String ACTION_CONFLICT_REPLACE_ALL =
            "com.cjd.ziijhaypack.action.CONFLICT_REPLACE_ALL";
    public static final String ACTION_CONFLICT_SKIP_ALL =
            "com.cjd.ziijhaypack.action.CONFLICT_SKIP_ALL";

    private static final String CHANNEL_ID = "jobs";
    private static final int NOTIF_PROGRESS = 1;
    private static final int NOTIF_RESULT = 2;

    private Thread worker;
    private long lastNotifAt = 0;

    private final PackState.Listener stateListener = () -> refreshNotification(false);

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        PackState.get().addListener(stateListener);
    }

    @Override
    public void onDestroy() {
        PackState.get().removeListener(stateListener);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CONFLICT_REPLACE.equals(action) || ACTION_CONFLICT_SKIP.equals(action)
                || ACTION_CONFLICT_REPLACE_ALL.equals(action)
                || ACTION_CONFLICT_SKIP_ALL.equals(action)) {
            // An answer to the open conflict question. The job is
            // waiting for exactly this; record the answer and let
            // it run on — never stop the service here.
            boolean all = ACTION_CONFLICT_REPLACE_ALL.equals(action)
                    || ACTION_CONFLICT_SKIP_ALL.equals(action);
            int decision = ACTION_CONFLICT_REPLACE.equals(action)
                    || ACTION_CONFLICT_REPLACE_ALL.equals(action)
                    ? Packer.CONFLICT_REPLACE : Packer.CONFLICT_SKIP;
            PackState.get().answerConflict(decision, all);
            refreshNotification(true);
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(action) || ACTION_RESUME.equals(action)
                || ACTION_CANCEL.equals(action)) {
            boolean running = (worker != null && worker.isAlive())
                    || PackState.get().status == PackState.Status.RUNNING;
            if (!running) {
                // A stray control tap with no job: do not linger.
                stopSelf();
                return START_NOT_STICKY;
            }
            if (ACTION_PAUSE.equals(action)) {
                PackState.get().setPaused(true);
                refreshNotification(true);
            } else if (ACTION_RESUME.equals(action)) {
                PackState.get().setPaused(false);
                refreshNotification(true);
            } else {
                PackState.get().requestCancel();
            }
            return START_NOT_STICKY;
        }
        // ACTION_START (or a plain start): run the saved job, if any.
        if (worker != null && worker.isAlive()) {
            return START_NOT_STICKY;
        }
        PackJobState job = PackJobState.load(this);
        if (job == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_PROGRESS, buildProgressNotification());
        worker = new Thread(() -> runJob(job), "pack-job");
        worker.start();
        return START_NOT_STICKY;
    }

    // ------------------------------------------------------------------
    // Job running
    // ------------------------------------------------------------------

    private static String jobType(PackJobState job) {
        switch (job.mode) {
            case PackJobState.MODE_PACK: return "pack";
            case PackJobState.MODE_EXTRACT: return "extract";
            case PackJobState.MODE_VERIFY: return "check";
            default: return "restore";
        }
    }

    private static String jobNoun(PackJobState job) {
        switch (job.mode) {
            case PackJobState.MODE_PACK: return "Packing";
            case PackJobState.MODE_EXTRACT: return "Extracting";
            case PackJobState.MODE_VERIFY: return "Check";
            default: return "Restore";
        }
    }

    private void runJob(PackJobState job) {
        PackState state = PackState.get();
        if (job.mode != PackJobState.MODE_PACK) {
            state.batchSummary = new ArrayList<>();
            state.batchLabel = "";
        }
        try {
            if (job.mode == PackJobState.MODE_PACK) {
                runPackEntry(job);
            } else if (job.mode == PackJobState.MODE_EXTRACT) {
                runExtract(job);
            } else if (job.mode == PackJobState.MODE_VERIFY) {
                runVerify(job);
            } else {
                runRestore(job);
            }
        } catch (PackState.CancelledException stopped) {
            // The user stopped the job. A half-written pack is no
            // good to anyone, so it is removed; restore progress is
            // already saved file by file, so nothing is lost there.
            // A stopped BATCH keeps its current game as the saved
            // job and its queue untouched, so Resume picks the
            // batch up exactly where it stopped — runPackEntry
            // already saved the game that was running, and the
            // job object here may be an earlier game of the batch,
            // so it must NOT be saved over it.
            if (job.mode == PackJobState.MODE_PACK) {
                if (PackJobState.loadBatchTotal(this) <= 0) {
                    deletePackOutput(job);
                    PackJobState.clearSaved(this);
                }
            } else {
                job.save(this);
            }
            state.backToIdle();
            cancelProgressNotification();
        } catch (Exception e) {
            String message = friendlyError(e);
            state.finishFailed(message);
            HistoryStore.add(this, new HistoryStore.Item(
                    jobType(job), job.title, false, message));
            showResultNotification(false, jobNoun(job) + " stopped", message);
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    /** How one game of a (possibly one-game) batch ended. */
    private static final class PackOutcome {
        boolean ok;
        String detail = "";
    }

    /**
     * Entry point for pack jobs. A single pack runs exactly as it
     * always has. When a batch queue is saved behind this job, the
     * games run one after another: each is packed and checked on
     * its own, a game that fails is written into the summary and
     * the queue moves on, and the result screen at the end lists
     * every game. Stopping mid-batch keeps the current game as
     * the saved job and the rest of the queue untouched.
     */
    private void runPackEntry(PackJobState job) throws Exception {
        PackState state = PackState.get();
        List<PackJobState> queue = PackJobState.loadBatchQueue(this);
        int batchTotal = PackJobState.loadBatchTotal(this);
        if (queue.isEmpty() && batchTotal <= 0) {
            // A single pack: no batch lines may survive from an
            // earlier batch into this job's result screen.
            state.batchSummary = new ArrayList<>();
            state.batchLabel = "";
            packOne(job, false);
            return;
        }
        int total = Math.max(batchTotal, queue.size() + 1);
        List<PackJobState> remaining = new ArrayList<>(queue);
        state.batchSummary = new ArrayList<>();
        PackJobState current = job;
        int index = total - remaining.size();
        int doneCount = 0;
        while (current != null) {
            state.batchLabel = "Game " + index + " of " + total
                    + " — " + current.title;
            boolean ok;
            try {
                PackOutcome outcome = packOne(current, true);
                ok = outcome.ok;
                state.batchSummary.add(current.title + " — " + outcome.detail);
            } catch (PackState.CancelledException stopped) {
                // The current game stays the saved job; the queue
                // stays as it is. Resume continues the batch. (The
                // half-written pack goes — a resumed pack job
                // writes its file from the start anyway.)
                deletePackOutput(current);
                current.save(this);
                throw stopped;
            } catch (Exception e) {
                ok = false;
                deletePackOutput(current);
                String message = friendlyError(e);
                state.batchSummary.add(current.title
                        + " — could not be packed: " + message);
                HistoryStore.add(this, new HistoryStore.Item("pack",
                        current.packName != null && !current.packName.isEmpty()
                                ? current.packName : current.title,
                        false, message));
            }
            if (ok) doneCount++;
            if (remaining.isEmpty()) {
                current = null;
            } else {
                current = remaining.remove(0);
                PackJobState.saveBatchQueue(this, remaining);
                current.save(this);
                index++;
            }
        }
        PackJobState.clearSaved(this);
        PackJobState.clearBatchQueue(this);
        state.batchLabel = "";
        state.finishOk();
        showResultNotification(doneCount == total, "Batch finished",
                doneCount + " of " + total + " games packed. Open the app "
                        + "to see the list.");
    }

    /**
     * Packs one game. With {@code inBatch} false this is the whole
     * job: it finishes the state, writes History and notifies,
     * exactly as packing always has. With it true, the outcome is
     * returned and the batch loop owns the finishing; History is
     * still written per game here, so every game gets its own
     * entry either way.
     */
    private PackOutcome packOne(PackJobState job, boolean inBatch) throws Exception {
        PackState state = PackState.get();
        Packer packer = new Packer();
        packer.setFastMode(job.fastPack);
        Packer.Source source = buildSource(job);

        List<Packer.SourceFile> listing = source.list();
        Map<String, Long> sizes = new HashMap<>();
        long contentTotal = 0;
        List<PackState.FileItem> items = new ArrayList<>();
        for (Packer.SourceFile f : listing) {
            if (f.directory) continue;
            sizes.put(f.relPath, f.size);
            contentTotal += f.size;
            items.add(new PackState.FileItem(f.relPath, f.size));
        }

        // Split packs are written as part files in a plain folder;
        // the confirm card only offers them there.
        boolean split = job.splitPartBytes > 0 && "path".equals(job.destKind);
        String splitName = split ? splitNameOf(job) : null;
        String destDisplay = job.destRootLabel + "/" + job.destFileName;
        if (split) {
            destDisplay = job.destRootLabel + "/"
                    + SplitPack.splitBase(splitName) + " (parts)";
        }
        state.resetForJob(PackState.Mode.PACK, job.title, items,
                contentTotal * 3, destDisplay, job.manifest);
        Bridge bridge = new Bridge(job, sizes, contentTotal, 3);

        PackManifest manifest;
        if (job.snapshotMatches(listing)) {
            manifest = job.manifest;
            state.manifest = manifest;
            // The reading step is already done from last time.
            bridge.skipPhase(Packer.PHASE_READ);
        } else {
            String kind = job.kind != null && !job.kind.isEmpty()
                    ? job.kind : PackManifest.KIND_FOLDER;
            manifest = packer.analyze(source, kind, job.packageName, job.title, bridge);
            // The user's own name for the pack, and the game
            // version it was packed from, ride in the manifest.
            manifest.packName = job.packName != null && !job.packName.trim().isEmpty()
                    ? job.packName.trim() : job.title;
            manifest.gameVersionName = job.gameVersionName != null
                    ? job.gameVersionName : "";
            manifest.gameVersionCode = job.gameVersionCode;
            job.setAnalysis(manifest, listing);
            job.save(this);
            state.manifest = manifest;
            bridge.useManifestSizes(manifest);
        }

        // Open the destination. The pack is written under a
        // staging name first and only moved onto its real name
        // after the check passes, so a failed or stopped pack
        // never destroys an earlier pack with the same name.
        String stagingName = job.destFileName + ".part";
        File outFile = null;
        File finalFile = null;
        Uri outUri = null;
        SafTree outTree = null;
        String outParentDocId = null;
        File splitDir = null;
        OutputStream rawOut;
        if ("path".equals(job.destKind)) {
            File dir = new File(job.destRef);
            if (!dir.exists()) dir.mkdirs();
            if (split) {
                splitDir = dir;
                rawOut = new SplitPack.SplitOutputStream(
                        new SplitPack.FilePartFactory(dir),
                        SplitPack.splitBase(splitName) + ".part", job.splitPartBytes);
            } else {
                outFile = new File(dir, stagingName);
                finalFile = new File(dir, job.destFileName);
                rawOut = new FileOutputStream(outFile);
            }
        } else {
            Uri docUri = Uri.parse(job.destRef);
            outTree = treeOf(docUri);
            outParentDocId = DocumentsContract.getDocumentId(docUri);
            outUri = outTree.createFile(outParentDocId, stagingName);
            rawOut = getContentResolver().openOutputStream(outUri, "wt");
            if (rawOut == null) throw new IOException("The pack file could not be made.");
        }
        CountingOutputStream counting = new CountingOutputStream(rawOut);

        Packer.PackResult result;
        try {
            result = packer.pack(source, manifest, counting, bridge);
        } finally {
            counting.close();
        }
        state.packResult = result;
        state.archiveBytes = counting.count;

        // History names the pack by its own (friendly) name.
        final String historyName = manifest.displayName() != null
                && !manifest.displayName().isEmpty()
                ? manifest.displayName() : job.title;

        // A split pack's index is written only after the check
        // below passes; until then the parts are just a half pack.
        final SplitPack.Index splitIndex = (rawOut instanceof SplitPack.SplitOutputStream)
                ? ((SplitPack.SplitOutputStream) rawOut).toIndex(splitName) : null;

        // Read the whole pack back and check every file's fingerprint.
        final File verifyFile = outFile;
        final Uri verifyUri = outUri;
        final File verifyDir = splitDir;
        Packer.ArchiveOpener opener = () -> {
            if (splitIndex != null) {
                return SplitPack.join(splitIndex,
                        new SplitPack.FilePartOpener(verifyDir));
            }
            if (verifyFile != null) return new FileInputStream(verifyFile);
            InputStream in = getContentResolver().openInputStream(verifyUri);
            if (in == null) throw new IOException("The pack could not be opened again.");
            return in;
        };
        Packer.CheckResult check = packer.verify(opener, bridge);
        state.checkResult = check;

        if (!check.ok) {
            if (splitIndex != null) {
                deleteSplitParts(verifyDir, splitIndex);
            } else {
                deletePackOutput(job, outFile, outTree, outParentDocId);
            }
            if (!inBatch) PackJobState.clearSaved(this);
            String message = "The finished pack did not pass its check, so it was "
                    + "deleted to be safe. Please try packing again.";
            HistoryStore.add(this, new HistoryStore.Item("pack", historyName, false,
                    "The pack did not check out and was removed."));
            PackOutcome outcome = new PackOutcome();
            outcome.ok = false;
            outcome.detail = "did not pass its check, so it was removed";
            if (!inBatch) {
                state.finishFailed(message);
                showResultNotification(false, "Pack removed", message);
            }
            return outcome;
        }

        if (splitIndex != null) {
            // Move the checked staging parts onto their real
            // names, drop any extra parts an older, bigger split
            // pack left behind, then write the index last.
            SplitPack.Index finalIndex = new SplitPack.Index();
            finalIndex.name = splitName;
            finalIndex.base = SplitPack.splitBase(splitName);
            finalIndex.totalBytes = splitIndex.totalBytes;
            for (int i = 0; i < splitIndex.parts.size(); i++) {
                SplitPack.PartInfo part = splitIndex.parts.get(i);
                String finalName = SplitPack.partFileName(finalIndex.base, i + 1);
                File staging = new File(verifyDir, part.name);
                File dest = new File(verifyDir, finalName);
                if (dest.exists()) dest.delete();
                if (!staging.renameTo(dest)) {
                    throw new IOException("The pack parts could not be finished. "
                            + "They are saved as " + part.name + " and its "
                            + "sister parts.");
                }
                finalIndex.parts.add(new SplitPack.PartInfo(
                        finalName, part.size, part.sha256));
            }
            for (int i = splitIndex.parts.size() + 1; i <= 9999; i++) {
                File extra = new File(verifyDir,
                        SplitPack.partFileName(finalIndex.base, i));
                if (!extra.exists()) break;
                extra.delete();
            }
            SplitPack.writeIndex(
                    new File(verifyDir, SplitPack.indexFileName(splitName)), finalIndex);
        } else if (finalFile != null) {
            if (finalFile.exists()) finalFile.delete();
            if (!outFile.renameTo(finalFile)) {
                throw new IOException("The pack could not be finished. "
                        + "It is saved as " + stagingName + ".");
            }
        } else if (outTree != null) {
            try {
                outTree.deleteChild(outParentDocId, job.destFileName + ".part");
                Uri renamed = DocumentsContract.renameDocument(
                        getContentResolver(), outUri, job.destFileName);
                if (renamed == null) throw new IOException("rename failed");
            } catch (Exception e) {
                throw new IOException("The pack could not be finished. "
                        + "It is saved as " + stagingName + ".");
            }
        }

        if (!inBatch) PackJobState.clearSaved(this);
        String detail = Friendly.formatBytes(counting.count) + " · saved "
                + result.savedPercent() + "%";
        if (job.fastPack) detail += " · Fast";
        if (splitIndex != null) {
            detail += " · " + splitIndex.parts.size()
                    + (splitIndex.parts.size() == 1 ? " part" : " parts");
        }
        HistoryStore.add(this, new HistoryStore.Item("pack", historyName, true, detail));
        PackOutcome outcome = new PackOutcome();
        outcome.ok = true;
        outcome.detail = "packed (" + detail + ")";
        if (!inBatch) {
            state.finishOk();
            showResultNotification(true, "Your pack is ready",
                    (splitIndex != null
                            ? SplitPack.partFileName(SplitPack.splitBase(splitName), 1)
                                    + " + " + (splitIndex.parts.size() - 1) + " more parts"
                            : job.destFileName)
                            + " · " + Friendly.formatBytes(counting.count)
                            + " · saved " + result.savedPercent() + "%");
        }
        return outcome;
    }

    /** The plain name a split pack's parts are built from:
     *  "Foo.ziijhaypack.zip" -> "Foo". */
    private static String splitNameOf(PackJobState job) {
        String name = job.destFileName != null ? job.destFileName : "";
        String suffix = ".ziijhaypack.zip";
        if (name.endsWith(suffix)) return name.substring(0, name.length() - suffix.length());
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** Removes a split pack's staging part files. The index of
     *  any earlier finished pack is never touched here. */
    private void deleteSplitParts(File dir, SplitPack.Index index) {
        if (dir == null || index == null) return;
        for (SplitPack.PartInfo p : index.parts) {
            try {
                new File(dir, p.name).delete();
            } catch (Exception ignored) {
            }
        }
    }

    private void runRestore(PackJobState job) throws Exception {
        PackState state = PackState.get();
        Packer packer = new Packer();
        final Packer.ArchiveOpener opener = packOpener(job);

        PackManifest manifest = job.manifest;
        if (manifest != null) manifest.validate();
        if (manifest == null) {
            manifest = packer.readManifest(opener);
            if (manifest == null) {
                throw new IOException("This file does not look like a Pack by CJVFX pack.");
            }
            job.manifest = manifest;
            job.save(this);
        }

        Map<String, Long> sizes = new HashMap<>();
        List<PackState.FileItem> items = new ArrayList<>();
        for (PackManifest.FileRec f : manifest.files) {
            if (f.directory) continue;
            sizes.put(f.path, f.size);
            items.add(new PackState.FileItem(f.path, f.size));
        }
        String destDisplay = job.destRootLabel
                + (job.destInnerPath != null && !job.destInnerPath.isEmpty()
                        ? "/" + job.destInnerPath : "");

        // A split pack is checked part by part BEFORE anything
        // is written: one missing or damaged part stops the whole
        // restore, with the part named.
        checkSplitPartsFirst(job, PackState.Mode.RESTORE, destDisplay, manifest);

        // The safety backup: pack the files that are already
        // where this pack is going, so a restore can never be the
        // only copy of anything. A failed backup stops the job —
        // nothing is overwritten after one.
        String backupNote = "";
        if (job.backupFirst) {
            backupNote = makeSafetyBackup(job, manifest);
        }

        state.resetForJob(PackState.Mode.RESTORE, job.title, items,
                manifest.totalBytes(), destDisplay, manifest);
        state.backupNote = backupNote;
        Bridge bridge = new Bridge(job, sizes, manifest.totalBytes(), 1);

        Packer.RestoreSink sink = buildSink(job);

        Packer.RestoreResult rr = packer.restore(opener, manifest, sink,
                new HashSet<>(job.donePaths), bridge, job.conflictPolicy);
        job.save(this);
        state.restoreResult = rr;

        if (rr.failures.isEmpty()) {
            PackJobState.clearSaved(this);
            String detail = rr.restoredCount + (rr.restoredCount == 1 ? " file" : " files")
                    + " put back";
            if (rr.skippedCount > 0) {
                detail += " · " + rr.skippedCount + " already there";
            }
            if (!rr.conflictSkipped.isEmpty()) {
                detail += " · skipped " + rr.conflictSkipped.size()
                        + " that were already there";
            }
            HistoryStore.add(this, new HistoryStore.Item("restore", job.title, true, detail));
            state.finishOk();
            showResultNotification(true, "Files are back", detail + " · " + destDisplay);
        } else {
            String detail = rr.failures.size()
                    + (rr.failures.size() == 1 ? " file" : " files")
                    + " did not check out";
            HistoryStore.add(this, new HistoryStore.Item("restore", job.title, false, detail));
            state.finishOk();
            showResultNotification(false, "Restore finished with problems",
                    detail + ". Open the app to see which files and try again.");
        }
    }

    // ------------------------------------------------------------------
    // Check a pack (verify only — nothing is written anywhere)
    // ------------------------------------------------------------------

    private void runVerify(PackJobState job) throws Exception {
        PackState state = PackState.get();
        Packer packer = new Packer();
        final Packer.ArchiveOpener opener = packOpener(job);

        PackManifest manifest = job.manifest;
        if (manifest != null) manifest.validate();
        if (manifest == null) {
            manifest = packer.readManifest(opener);
            if (manifest == null) {
                throw new IOException("This file does not look like a Pack by CJVFX pack.");
            }
            job.manifest = manifest;
            job.save(this);
        }

        Map<String, Long> sizes = new HashMap<>();
        List<PackState.FileItem> items = new ArrayList<>();
        for (PackManifest.FileRec f : manifest.files) {
            if (f.directory) continue;
            sizes.put(f.path, f.size);
            items.add(new PackState.FileItem(f.path, f.size));
        }

        // Split packs are checked part by part first: a missing
        // or damaged part ends the check before it starts.
        checkSplitPartsFirst(job, PackState.Mode.VERIFY, "", manifest);

        state.resetForJob(PackState.Mode.VERIFY, job.title, items,
                manifest.totalBytes(), "", manifest);
        Bridge bridge = new Bridge(job, sizes, manifest.totalBytes(), 1);

        Packer.CheckResult check = packer.verify(opener, bridge);
        state.checkResult = check;
        PackJobState.clearSaved(this);

        if (check.ok) {
            String detail = check.checkedFiles
                    + (check.checkedFiles == 1 ? " file" : " files") + " · "
                    + Friendly.formatBytes(manifest.totalBytes()) + " — all good";
            HistoryStore.add(this, new HistoryStore.Item("check", job.title, true, detail));
            state.finishOk();
            showResultNotification(true, "Pack checked — all good", detail);
        } else {
            String detail = check.problems.size()
                    + (check.problems.size() == 1 ? " problem" : " problems")
                    + " found — first: " + check.problems.get(0);
            HistoryStore.add(this, new HistoryStore.Item("check", job.title, false, detail));
            state.finishOk();
            showResultNotification(false, "Check found problems",
                    detail + ". Open the app to see the list.");
        }
    }

    // ------------------------------------------------------------------
    // Split packs, on the read side
    // ------------------------------------------------------------------

    /**
     * Opens a job's pack: the parts joined as one stream for a
     * split pack, the picked file otherwise. Split parts are
     * referenced by path, or by document URI when they were
     * picked one by one.
     */
    private Packer.ArchiveOpener packOpener(final PackJobState job) throws IOException {
        if (job.splitPartRefs != null && !job.splitPartRefs.isEmpty()) {
            final SplitPack.Index index = splitIndexOf(job);
            final SplitPack.PartOpener parts = partOpener(job);
            return () -> SplitPack.join(index, parts);
        }
        if ("path".equals(job.sourceKind)) {
            final File file = new File(job.sourceRef);
            return () -> new FileInputStream(file);
        }
        final Uri packUri = Uri.parse(job.sourceRef);
        return () -> {
            InputStream in = getContentResolver().openInputStream(packUri);
            if (in == null) throw new IOException("The pack file could not be opened.");
            return in;
        };
    }

    /** The parts of a split-pack job as a SplitPack opener. */
    private SplitPack.PartOpener partOpener(final PackJobState job) {
        if (job.splitRefsAreUris) {
            return new SplitPack.PartOpener() {
                @Override
                public InputStream open(String partName) throws IOException {
                    InputStream in = getContentResolver()
                            .openInputStream(Uri.parse(refFor(job, partName)));
                    if (in == null) {
                        throw new IOException(partName + " could not be opened.");
                    }
                    return in;
                }

                @Override
                public boolean exists(String partName) {
                    try {
                        InputStream in = getContentResolver()
                                .openInputStream(Uri.parse(refFor(job, partName)));
                        if (in == null) return false;
                        in.close();
                        return true;
                    } catch (Exception e) {
                        return false;
                    }
                }
            };
        }
        return new SplitPack.PartOpener() {
            @Override
            public InputStream open(String partName) throws IOException {
                return new FileInputStream(new File(refFor(job, partName)));
            }

            @Override
            public boolean exists(String partName) {
                return new File(refFor(job, partName)).isFile();
            }
        };
    }

    /** A part's reference (path or URI string) by its file name. */
    private static String refFor(PackJobState job, String partName) {
        SplitPack.Index index = splitIndexOf(job);
        for (int i = 0; i < index.parts.size(); i++) {
            if (index.parts.get(i).name.equals(partName)) {
                return job.splitPartRefs.get(i);
            }
        }
        return job.splitPartRefs.isEmpty() ? "" : job.splitPartRefs.get(0);
    }

    /** The parts index a split-pack job carries. */
    private static SplitPack.Index splitIndexOf(PackJobState job) {
        SplitPack.Index index = new SplitPack.Index();
        String first = job.splitPartRefs.isEmpty() ? "" : job.splitPartRefs.get(0);
        String firstName = job.splitRefsAreUris ? uriFileName(first) : new File(first).getName();
        index.name = SplitPack.nameOf(firstName);
        if (index.name == null) index.name = "";
        index.base = SplitPack.splitBase(index.name);
        long total = 0;
        for (int i = 0; i < job.splitPartRefs.size(); i++) {
            String ref = job.splitPartRefs.get(i);
            String name = job.splitRefsAreUris ? uriFileName(ref) : new File(ref).getName();
            long size = i < job.splitPartSizes.size() ? job.splitPartSizes.get(i) : 0;
            String sha = i < job.splitPartSha256.size() ? job.splitPartSha256.get(i) : "";
            index.parts.add(new SplitPack.PartInfo(name, size, sha));
            total += size;
        }
        index.totalBytes = total;
        return index;
    }

    /** The file name at the end of a document URI string. */
    private static String uriFileName(String uriString) {
        try {
            String docId = DocumentsContract.getDocumentId(Uri.parse(uriString));
            int slash = docId.lastIndexOf('/');
            return slash >= 0 ? docId.substring(slash + 1) : docId;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * For a split-pack job: checks every part against the index
     * (present, right size, right SHA-256) and throws — naming
     * the bad part — when anything is wrong, so a restore or a
     * check never starts on a pack that cannot finish. Does
     * nothing for ordinary one-file packs.
     */
    private void checkSplitPartsFirst(PackJobState job, PackState.Mode mode,
                                      String destDisplay, PackManifest manifest)
            throws Exception {
        if (job.splitPartRefs == null || job.splitPartRefs.isEmpty()) return;
        PackState state = PackState.get();
        SplitPack.Index index = splitIndexOf(job);
        List<PackState.FileItem> partItems = new ArrayList<>();
        for (SplitPack.PartInfo p : index.parts) {
            partItems.add(new PackState.FileItem(p.name, p.size));
        }
        state.resetForJob(mode, job.title, partItems, index.totalBytes,
                destDisplay, manifest);
        state.setPhase(Packer.PHASE_CHECK);
        List<String> problems = SplitPack.checkParts(index, partOpener(job),
                new PartsBridge());
        if (!problems.isEmpty()) {
            StringBuilder b = new StringBuilder(
                    "A part of this split pack has a problem, so nothing was done: ");
            for (int i = 0; i < problems.size(); i++) {
                if (i > 0) b.append("; ");
                b.append(problems.get(i));
            }
            b.append(". Put all the parts back together in one place and try again.");
            throw new IOException(b.toString());
        }
    }

    /** Progress bridge for the parts check: file names are part
     *  names, sizes come from the index itself. */
    private class PartsBridge implements Packer.Listener {
        private long doneBefore = 0;
        private long curSize = 0;

        @Override
        public void onPhase(int phase) {
            PackState.get().setPhase(Packer.PHASE_CHECK);
        }

        @Override
        public void onFileStart(String relPath, int index, int total) {
            PackState.get().checkpoint();
            curSize = 0;
            PackState.get().updateProgress(relPath, index, total, 0, 0, doneBefore);
        }

        @Override
        public void onFileProgress(String relPath, long doneBytes, long totalBytes) {
            PackState.get().checkpoint();
            curSize = Math.max(curSize, totalBytes);
            PackState.get().updateProgress(relPath,
                    PackState.get().currentIndex, PackState.get().totalFiles,
                    doneBytes, totalBytes, doneBefore + doneBytes);
        }

        @Override
        public void onFileDone(String relPath) {
            doneBefore += curSize;
            curSize = 0;
        }
    }

    // ------------------------------------------------------------------
    // The safety backup before a restore
    // ------------------------------------------------------------------

    private static final Packer.Source EMPTY_SOURCE = new Packer.Source() {
        @Override
        public List<Packer.SourceFile> list() {
            return new ArrayList<>();
        }

        @Override
        public InputStream open(String relPath) throws IOException {
            throw new IOException("There is nothing here.");
        }
    };

    /**
     * Packs the files that are currently where the restore is
     * going into a safety pack, and says where it went. Returns
     * the note for the result screen. Throws when the backup
     * cannot be made or does not check out — the restore then
     * never starts, so the current files are never the only copy
     * lost.
     */
    private String makeSafetyBackup(PackJobState job, PackManifest manifest)
            throws Exception {
        Packer.Source source = buildDestSource(job, manifest);
        List<Packer.SourceFile> listing = source.list();
        Map<String, Long> sizes = new HashMap<>();
        long contentTotal = 0;
        List<PackState.FileItem> items = new ArrayList<>();
        for (Packer.SourceFile f : listing) {
            if (f.directory) continue;
            sizes.put(f.relPath, f.size);
            contentTotal += f.size;
            items.add(new PackState.FileItem(f.relPath, f.size));
        }
        if (items.isEmpty()) {
            return "Nothing to back up — the folder is empty";
        }

        String fileName = backupFileName(manifest);
        BackupOut out = openBackupOut(fileName);
        PackState state = PackState.get();
        state.resetForJob(PackState.Mode.RESTORE, job.title, items,
                contentTotal * 3, out.display, null);
        // The Bridge wants a job to hang resume bookkeeping on;
        // the backup is a one-shot pack, so it gets a scratch job
        // that is never saved.
        PackJobState scratch = PackJobState.newPack(job.destKind, job.destRef,
                "", "", "", "", job.title,
                manifest.kind, manifest.packageName);
        Bridge bridge = new Bridge(scratch, sizes, contentTotal, 3);
        Packer packer = new Packer();
        try {
            PackManifest backupManifest = packer.analyze(source,
                    manifest.kind, manifest.packageName, manifest.sourceName, bridge);
            backupManifest.packName = manifest.displayName() + " backup";
            CountingOutputStream counting = new CountingOutputStream(out.open());
            try {
                packer.pack(source, backupManifest, counting, bridge);
            } finally {
                try {
                    counting.close();
                } catch (Exception ignored) {
                }
            }
            Packer.CheckResult check = packer.verify(out.opener(), bridge);
            if (!check.ok) {
                throw new IOException("it did not pass its check");
            }
        } catch (PackState.CancelledException stopped) {
            out.delete();
            throw stopped;
        } catch (Exception e) {
            out.delete();
            throw new IOException("The safety backup could not be made ("
                    + friendlyError(e) + "), so nothing was put back. "
                    + "Your current files were not touched.");
        }
        return "Safety backup saved first: " + out.display;
    }

    /** A pack Source over the place a restore is going to. */
    private Packer.Source buildDestSource(PackJobState job, PackManifest manifest)
            throws IOException {
        if (job.destRef2 != null && !job.destRef2.isEmpty()) {
            // A "both" restore: the two roots are the obb and data
            // folders themselves; the game's own folder sits
            // inside each, and CombinedSource adds the prefixes.
            String pkg = manifest.packageName != null ? manifest.packageName : "";
            Packer.Source obb = destPackageSource(job, job.destRef, pkg);
            Packer.Source data = destPackageSource(job, job.destRef2, pkg);
            return CombinedSource.of(obb, data, pkg);
        }
        if (PrivAccess.isPrivileged(job.destKind)) {
            String root = job.destRef;
            if (job.destInnerPath != null && !job.destInnerPath.isEmpty()) {
                root = PrivPackSource.join(root, job.destInnerPath);
            }
            PrivBackend backend = PrivAccess.backendFor(this, job.destKind);
            // A game folder that does not exist yet (first restore)
            // has nothing to back up — it must not block the restore.
            if (!backend.exists(root)) return EMPTY_SOURCE;
            return new PrivPackSource(backend, root);
        }
        if ("path".equals(job.destKind)) {
            File dir = new File(job.destRef);
            if (!dir.isDirectory()) return EMPTY_SOURCE;
            return new FilePackSource(dir);
        }
        Uri docUri = Uri.parse(job.destRef);
        SafTree tree = treeOf(docUri);
        String rootId = DocumentsContract.getDocumentId(docUri);
        if (job.destInnerPath != null && !job.destInnerPath.isEmpty()) {
            rootId = tree.resolvePathFrom(rootId, job.destInnerPath.split("/"));
            if (rootId == null) return EMPTY_SOURCE;
        }
        Uri treeUri = DocumentsContract.buildTreeDocumentUri(
                docUri.getAuthority(), DocumentsContract.getTreeDocumentId(docUri));
        return new SafPackSource(getContentResolver(), treeUri, rootId);
    }

    /** The game's own folder inside one obb/data root, as a Source. */
    private Packer.Source destPackageSource(PackJobState job, String rootRef,
                                            String pkg) throws IOException {
        if (PrivAccess.isPrivileged(job.destKind)) {
            PrivBackend backend = PrivAccess.backendFor(this, job.destKind);
            String root = PrivPackSource.join(rootRef, pkg);
            if (!backend.exists(root)) return EMPTY_SOURCE;
            return new PrivPackSource(backend, root);
        }
        if ("path".equals(job.destKind)) {
            File dir = new File(rootRef, pkg);
            if (!dir.isDirectory()) return EMPTY_SOURCE;
            return new FilePackSource(dir);
        }
        Uri docUri = Uri.parse(rootRef);
        SafTree tree = treeOf(docUri);
        String rootId = DocumentsContract.getDocumentId(docUri);
        String pkgId = (pkg == null || pkg.isEmpty())
                ? rootId : tree.resolvePathFrom(rootId, pkg.split("/"));
        if (pkgId == null) return EMPTY_SOURCE;
        Uri treeUri = DocumentsContract.buildTreeDocumentUri(
                docUri.getAuthority(), DocumentsContract.getTreeDocumentId(docUri));
        return new SafPackSource(getContentResolver(), treeUri, pkgId);
    }

    /** "<Game name> backup 2026-12-05 17-30.ziijhaypack.zip". */
    private static String backupFileName(PackManifest manifest) {
        String base = manifest.displayName();
        if (base == null || base.trim().isEmpty()) base = manifest.sourceName;
        if (base == null || base.trim().isEmpty()) base = "Game";
        base = base.replaceAll("[^A-Za-z0-9 ._-]+", "").trim();
        if (base.isEmpty()) base = "Game";
        String date = new java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss",
                java.util.Locale.US).format(new java.util.Date());
        return base + " backup " + date + ".ziijhaypack.zip";
    }

    /** Where a safety-backup pack is written: the "Pack by CJVFX
     *  Backups" folder inside the user's pack folder, or the
     *  app's own folder when that cannot be reached. */
    private final class BackupOut {
        File file;
        Uri uri;
        SafTree tree;
        String parentDocId;
        String display = "";

        OutputStream open() throws IOException {
            if (file != null) return new FileOutputStream(file);
            OutputStream out = getContentResolver().openOutputStream(uri, "wt");
            if (out == null) throw new IOException("The backup file could not be made.");
            return out;
        }

        Packer.ArchiveOpener opener() {
            return () -> {
                if (file != null) return new FileInputStream(file);
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) {
                    throw new IOException("The backup could not be opened again.");
                }
                return in;
            };
        }

        void delete() {
            try {
                if (file != null) {
                    if (file.exists()) file.delete();
                } else if (tree != null) {
                    String name = display.substring(display.lastIndexOf('/') + 1);
                    tree.deleteChild(parentDocId, name);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** A backup name that is not taken yet in a plain folder:
     *  an earlier safety backup is never overwritten. */
    private static String uniqueBackupName(File dir, String fileName) {
        if (!new File(dir, fileName).exists()) return fileName;
        String stem = fileName.endsWith(".ziijhaypack.zip")
                ? fileName.substring(0, fileName.length() - ".ziijhaypack.zip".length())
                : fileName;
        for (int i = 2; ; i++) {
            String candidate = stem + " (" + i + ").ziijhaypack.zip";
            if (!new File(dir, candidate).exists()) return candidate;
        }
    }

    private BackupOut openBackupOut(String fileName) throws IOException {
        SharedPreferences p = getSharedPreferences(PackJobState.PREFS, MODE_PRIVATE);
        String destKind = p.getString("dest_kind", "");
        String destRef = p.getString("dest_ref", "");
        String destLabel = p.getString("dest_label", "");
        BackupOut out = new BackupOut();
        try {
            if ("path".equals(destKind) && destRef != null && !destRef.isEmpty()) {
                File dir = new File(destRef, "Pack by CJVFX Backups");
                if (!dir.exists()) dir.mkdirs();
                fileName = uniqueBackupName(dir, fileName);
                out.file = new File(dir, fileName);
                out.display = (destLabel != null && !destLabel.isEmpty()
                        ? destLabel : destRef) + "/Pack by CJVFX Backups/" + fileName;
                return out;
            }
            if ("saf-tree".equals(destKind) && destRef != null && !destRef.isEmpty()) {
                Uri docUri = Uri.parse(destRef);
                SafTree tree = treeOf(docUri);
                String rootId = DocumentsContract.getDocumentId(docUri);
                String backupsId = tree.ensureDir(rootId, "Pack by CJVFX Backups");
                if (tree.findChild(backupsId, fileName) != null) {
                    String stem = fileName.endsWith(".ziijhaypack.zip")
                            ? fileName.substring(0,
                                    fileName.length() - ".ziijhaypack.zip".length())
                            : fileName;
                    int i = 2;
                    while (tree.findChild(backupsId,
                            stem + " (" + i + ").ziijhaypack.zip") != null) i++;
                    fileName = stem + " (" + i + ").ziijhaypack.zip";
                }
                out.tree = tree;
                out.parentDocId = backupsId;
                out.uri = tree.createFile(backupsId, fileName);
                out.display = (destLabel != null && !destLabel.isEmpty()
                        ? destLabel : "the pack folder")
                        + "/Pack by CJVFX Backups/" + fileName;
                return out;
            }
        } catch (Exception ignored) {
            // Fall through to the app's own folder below.
        }
        File base = getExternalFilesDir(null);
        if (base == null) base = getFilesDir();
        File dir = new File(base, "Pack by CJVFX Backups");
        if (!dir.exists()) dir.mkdirs();
        fileName = uniqueBackupName(dir, fileName);
        out.file = new File(dir, fileName);
        out.display = "Pack by CJVFX Backups/" + fileName + " (in the app's folder)";
        return out;
    }

    // ------------------------------------------------------------------
    // Extract a foreign ZIP
    // ------------------------------------------------------------------

    private void runExtract(PackJobState job) throws Exception {
        PackState state = PackState.get();
        final Packer.ArchiveOpener opener = zipOpener(job);

        // The ZIP's table of contents: from the saved job when a
        // stopped run already read it, otherwise read it now (the
        // central directory when the file can be read at random
        // positions, one streaming pass when it cannot).
        List<ForeignZip.Entry> catalog;
        if (job.manifest != null) {
            catalog = catalogOf(job.manifest);
        } else {
            catalog = readZipCatalog(job, opener);
            job.manifest = manifestOf(catalog, job.title);
            job.save(this);
        }
        long total = ForeignZip.totalBytes(catalog);

        // Room check, in plain words: this mode takes the files
        // out as they are — it does not shrink the ZIP — so the
        // destination needs room for all of them.
        long free = freeSpaceForDest(job);
        if (free >= 0 && total > free) {
            String message = "There is not enough room where the files are going. "
                    + "The files inside take " + Friendly.formatBytes(total)
                    + " when they are out, but only " + Friendly.formatBytes(free)
                    + " is free there. Free up some space, or choose another folder.";
            HistoryStore.add(this, new HistoryStore.Item("extract", job.title,
                    false, "Not enough room where the files were going"));
            state.finishFailed(message);
            showResultNotification(false, "Not enough room", message);
            return;
        }

        Map<String, Long> sizes = new HashMap<>();
        List<PackState.FileItem> items = new ArrayList<>();
        for (ForeignZip.Entry e : catalog) {
            if (e.directory) continue;
            sizes.put(e.name, Math.max(e.size, 0));
            items.add(new PackState.FileItem(e.name, Math.max(e.size, 0)));
        }
        String destDisplay = job.destRootLabel
                + (job.destInnerPath != null && !job.destInnerPath.isEmpty()
                        ? "/" + job.destInnerPath : "");
        state.resetForJob(PackState.Mode.EXTRACT, job.title, items,
                total, destDisplay, job.manifest);
        Bridge bridge = new Bridge(job, sizes, total, 1);

        Packer.RestoreSink sink = buildSink(job);
        ForeignZip.ExtractResult er = ForeignZip.extract(opener, catalog, sink,
                new HashSet<>(job.donePaths), bridge, job.conflictPolicy);
        job.save(this);
        state.extractResult = er;

        if (er.failures.isEmpty()) {
            PackJobState.clearSaved(this);
            String detail = er.extractedCount
                    + (er.extractedCount == 1 ? " file" : " files") + " taken out";
            if (er.skippedCount > 0) {
                detail += " · " + er.skippedCount + " already there";
            }
            if (!er.conflictSkipped.isEmpty()) {
                detail += " · skipped " + er.conflictSkipped.size()
                        + " that were already there";
            }
            HistoryStore.add(this, new HistoryStore.Item("extract", job.title, true, detail));
            state.finishOk();
            showResultNotification(true, "Files are out", detail + " · " + destDisplay);
        } else if (er.stoppedEarly) {
            String detail = "Stopped at " + Friendly.shortName(er.stoppedAt)
                    + " — it did not check out";
            HistoryStore.add(this, new HistoryStore.Item("extract", job.title, false, detail));
            state.finishOk();
            showResultNotification(false, "Extraction stopped",
                    detail + ". The files already taken out were left in place.");
        } else {
            String detail = er.failures.size()
                    + (er.failures.size() == 1 ? " file was" : " files were") + " skipped";
            HistoryStore.add(this, new HistoryStore.Item("extract", job.title, false, detail));
            state.finishOk();
            showResultNotification(false, "Files are out, with notes",
                    detail + ". Open the app to see which and why.");
        }
    }

    /** Opens the extract job's ZIP, by real path or by picked URI. */
    private Packer.ArchiveOpener zipOpener(PackJobState job) {
        if ("zip-path".equals(job.sourceKind)) {
            final File file = new File(job.sourceRef);
            return () -> new FileInputStream(file);
        }
        final Uri zipUri = Uri.parse(job.sourceRef);
        return () -> {
            InputStream in = getContentResolver().openInputStream(zipUri);
            if (in == null) throw new IOException("The ZIP file could not be opened.");
            return in;
        };
    }

    /** Reads a foreign ZIP's table of contents, central directory
     *  first and streaming pass as the fallback. */
    private List<ForeignZip.Entry> readZipCatalog(PackJobState job,
                                                  Packer.ArchiveOpener opener)
            throws IOException {
        java.nio.channels.SeekableByteChannel channel = zipChannel(job);
        if (channel != null) {
            try {
                return ForeignZip.readCatalog(channel);
            } catch (IOException e) {
                // Not readable that way — fall through to the pass
                // that reads the archive from the start.
            } finally {
                try { channel.close(); } catch (IOException ignored) { }
            }
        }
        try (InputStream in = opener.open()) {
            return ForeignZip.readCatalog(in);
        }
    }

    /** A random-access channel over the ZIP, when one can be had. */
    private java.nio.channels.SeekableByteChannel zipChannel(PackJobState job) {
        try {
            if ("zip-path".equals(job.sourceKind)) {
                return new FileInputStream(new File(job.sourceRef)).getChannel();
            }
            android.os.ParcelFileDescriptor pfd = getContentResolver()
                    .openFileDescriptor(Uri.parse(job.sourceRef), "r");
            if (pfd == null) return null;
            return new FileInputStream(pfd.getFileDescriptor()).getChannel();
        } catch (Exception e) {
            return null;
        }
    }

    /** The catalog as a manifest-shaped record, so it can ride in
     *  the saved job and the progress screens can list the files. */
    static PackManifest manifestOf(List<ForeignZip.Entry> catalog, String zipName) {
        PackManifest m = new PackManifest();
        m.createdEpochMs = System.currentTimeMillis();
        m.kind = PackManifest.KIND_FOLDER;
        m.sourceName = zipName != null ? zipName : "";
        for (ForeignZip.Entry e : catalog) {
            PackManifest.FileRec rec = new PackManifest.FileRec(e.name, e.directory);
            rec.size = Math.max(e.size, 0);
            rec.crc = e.crc;    // -1 stays "unknown" — never invent a CRC
            m.files.add(rec);
        }
        return m;
    }

    static List<ForeignZip.Entry> catalogOf(PackManifest m) {
        List<ForeignZip.Entry> out = new ArrayList<>();
        for (PackManifest.FileRec f : m.files) {
            out.add(new ForeignZip.Entry(f.path, f.size, f.crc, f.directory));
        }
        return out;
    }

    /**
     * Free bytes where the job's files are going, or -1 when that
     * cannot be known (for example a folder grant on a memory card
     * this build cannot map to a volume). A check that cannot be
     * made never blocks the job.
     */
    private long freeSpaceForDest(PackJobState job) {
        try {
            if ("path".equals(job.destKind) || PrivAccess.isPrivileged(job.destKind)) {
                return statFsFree(job.destRef);
            }
            // A folder grant: the primary volume is the phone's
            // own storage; other volumes cannot be mapped simply.
            String docId = DocumentsContract.getDocumentId(Uri.parse(job.destRef));
            if (docId != null && docId.startsWith("primary:")) {
                return statFsFree(
                        android.os.Environment.getExternalStorageDirectory().getAbsolutePath());
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** Usable free bytes of the volume holding a path, walking up
     *  to the nearest folder that exists. -1 when unknown. */
    static long statFsFree(String path) {
        if (path == null || path.isEmpty()) return -1;
        File f = new File(path);
        while (f != null && !f.exists()) f = f.getParentFile();
        if (f == null) return -1;
        try {
            return new android.os.StatFs(f.getAbsolutePath()).getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------
    // Sources, trees, outputs
    // ------------------------------------------------------------------

    private Packer.Source buildSource(PackJobState job) throws IOException {
        Packer.Source first = buildSingleSource(job.sourceKind, job.sourceRef);
        if (job.sourceRef2 != null && !job.sourceRef2.isEmpty()) {
            // A game with files in obb AND data: one pack, every
            // path prefixed with the half it came from.
            Packer.Source second = buildSingleSource(job.sourceKind, job.sourceRef2);
            return CombinedSource.of(first, second, job.packageName);
        }
        return first;
    }

    private Packer.Source buildSingleSource(String sourceKind, String sourceRef)
            throws IOException {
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
        String docId = DocumentsContract.getDocumentId(docUri);
        return new SafPackSource(getContentResolver(), treeUri, docId);
    }

    /**
     * The restore/extract destination as a sink. When the job
     * carries a second destination root (a "both" pack being put
     * back), the sink splits by each path's first folder instead.
     */
    private Packer.RestoreSink buildSink(PackJobState job) throws IOException {
        if (job.destRef2 != null && !job.destRef2.isEmpty()) {
            return new SplitSink(
                    buildSingleSink(job, job.destRef, ""),
                    buildSingleSink(job, job.destRef2, ""));
        }
        return buildSingleSink(job, job.destRef, job.destInnerPath);
    }

    private Packer.RestoreSink buildSingleSink(PackJobState job, String destRef,
                                               String innerPath) throws IOException {
        if (PrivAccess.isPrivileged(job.destKind)) {
            // Back into Android/obb or Android/data through the
            // root or Shizuku helper — the only ways in on newer
            // Android when the folder picker refuses the grant.
            String rootPath = destRef;
            if (innerPath != null && !innerPath.isEmpty()) {
                rootPath = PrivPackSource.join(rootPath, innerPath);
            }
            return new PrivPackSink(PrivAccess.backendFor(this, job.destKind), rootPath);
        }
        if ("path".equals(job.destKind)) {
            File dir = new File(destRef);
            if (!dir.exists()) dir.mkdirs();
            return new FilePackSink(dir);
        }
        Uri docUri = Uri.parse(destRef);
        SafTree tree = treeOf(docUri);
        String rootDocId = DocumentsContract.getDocumentId(docUri);
        if (innerPath != null && !innerPath.isEmpty()) {
            rootDocId = tree.ensurePathFrom(rootDocId, innerPath.split("/"));
        }
        return new SafPackSink(getContentResolver(), tree, rootDocId);
    }

    private SafTree treeOf(Uri docUri) {
        Uri treeUri = DocumentsContract.buildTreeDocumentUri(
                docUri.getAuthority(), DocumentsContract.getTreeDocumentId(docUri));
        return new SafTree(getContentResolver(), treeUri);
    }

    private void deletePackOutput(PackJobState job) {
        try {
            if (job.splitPartBytes > 0 && "path".equals(job.destKind)) {
                // A stopped split pack: remove the staging parts
                // only — an earlier finished pack stays untouched.
                File dir = new File(job.destRef);
                String base = SplitPack.splitBase(splitNameOf(job)) + ".part";
                for (int i = 1; i <= 9999; i++) {
                    File part = new File(dir, SplitPack.partFileName(base, i));
                    if (!part.exists()) break;
                    part.delete();
                }
                return;
            }
            if ("path".equals(job.destKind)) {
                File f = new File(job.destRef, job.destFileName + ".part");
                if (f.exists()) f.delete();
            } else {
                Uri docUri = Uri.parse(job.destRef);
                SafTree tree = treeOf(docUri);
                tree.deleteChild(DocumentsContract.getDocumentId(docUri),
                        job.destFileName + ".part");
            }
        } catch (Exception ignored) {
        }
    }

    private void deletePackOutput(PackJobState job, File outFile,
                                  SafTree outTree, String outParentDocId) {
        try {
            if (outFile != null) {
                if (outFile.exists()) outFile.delete();
            } else if (outTree != null) {
                outTree.deleteChild(outParentDocId, job.destFileName);
            }
        } catch (Exception ignored) {
        }
    }

    private static String friendlyError(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) {
            return "Something went wrong. Please try again.";
        }
        return m;
    }

    // ------------------------------------------------------------------
    // Progress bridge: Packer callbacks -> PackState, with pause and
    // cancel checkpoints, and restore resume bookkeeping.
    // ------------------------------------------------------------------

    private class Bridge implements Packer.Listener {
        private final PackJobState job;
        private final Map<String, Long> sizes;
        private final long contentTotal;
        private final int phaseCount;
        private int curPhase = -1;
        private long phaseBase = 0;    // work bytes finished in earlier phases
        private long phaseDone = 0;    // work bytes finished in this phase
        private long curSize = 0;
        private int verifiedSinceSave = 0;

        Bridge(PackJobState job, Map<String, Long> sizes, long contentTotal, int phaseCount) {
            this.job = job;
            this.sizes = new HashMap<>(sizes);
            this.contentTotal = contentTotal;
            this.phaseCount = phaseCount;
        }

        void useManifestSizes(PackManifest manifest) {
            for (PackManifest.FileRec f : manifest.files) {
                if (!f.directory) sizes.put(f.path, f.size);
            }
        }

        /** Mark a phase as already done (a resumed pack skips reading). */
        void skipPhase(int phase) {
            curPhase = phase;
            phaseBase = contentTotal;
            phaseDone = 0;
        }

        private int phaseIndex(int phase) {
            switch (phase) {
                case Packer.PHASE_READ: return 0;
                case Packer.PHASE_WRITE: return 1;
                case Packer.PHASE_CHECK: return 2;
                default: return 0; // RESTORE
            }
        }

        @Override
        public void onPhase(int phase) {
            if (phase != curPhase) {
                if (curPhase >= 0 || phaseCount > 1) {
                    phaseBase = (long) phaseIndex(phase) * contentTotal;
                }
                curPhase = phase;
                phaseDone = 0;
            }
            PackState.get().setPhase(phase);
        }

        @Override
        public void onFileStart(String relPath, int index, int total) {
            PackState.get().checkpoint();
            Long s = sizes.get(relPath);
            curSize = s != null ? s : 0;
            PackState.get().updateProgress(relPath, index, total, 0, curSize,
                    phaseBase + phaseDone);
        }

        @Override
        public void onFileProgress(String relPath, long doneBytes, long totalBytes) {
            PackState.get().checkpoint();
            PackState.get().updateProgress(relPath,
                    PackState.get().currentIndex, PackState.get().totalFiles,
                    doneBytes, Math.max(totalBytes, curSize),
                    phaseBase + phaseDone + Math.min(doneBytes, curSize > 0 ? curSize : doneBytes));
        }

        @Override
        public void onFileDone(String relPath) {
            phaseDone += curSize;
            curSize = 0;
            PackState st = PackState.get();
            st.updateProgress(relPath, st.currentIndex, st.totalFiles, 0, 0,
                    phaseBase + phaseDone);
        }

        @Override
        public void onFileVerified(String relPath) {
            job.addDone(relPath);
            verifiedSinceSave++;
            if (verifiedSinceSave >= 5) {
                verifiedSinceSave = 0;
                job.save(PackService.this);
            }
        }

        /**
         * "Ask me" policy: a file is already at the destination.
         * Files answered before (this run, or an earlier run of
         * the same job — the answers ride in the saved job state)
         * and any "Replace all" / "Skip all" standing decision
         * are answered from memory; anything else puts the
         * question to the user and waits for the answer. The
         * answer is saved before it is returned, so a job that is
         * stopped and resumed never asks about the same file
         * twice.
         */
        @Override
        public int onConflict(String relPath) {
            Integer decided = job.conflictDecisions.get(relPath);
            if (decided != null) return decided;
            if (job.conflictAll == Packer.CONFLICT_REPLACE
                    || job.conflictAll == Packer.CONFLICT_SKIP) {
                return job.conflictAll;
            }
            int[] answer = PackState.get().awaitConflictAnswer(relPath);
            int decision = answer[0];
            if (answer[1] == 1) {
                job.conflictAll = decision;
            } else {
                job.conflictDecisions.put(relPath, decision);
            }
            job.save(PackService.this);
            return decision;
        }
    }

    private static final class CountingOutputStream extends OutputStream {
        private final OutputStream inner;
        long count = 0;

        CountingOutputStream(OutputStream inner) {
            this.inner = inner;
        }

        @Override
        public void write(int b) throws IOException {
            inner.write(b);
            count++;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            inner.write(b, off, len);
            count += len;
        }

        @Override
        public void flush() throws IOException {
            inner.flush();
        }

        @Override
        public void close() throws IOException {
            inner.close();
        }
    }

    // ------------------------------------------------------------------
    // Notifications
    // ------------------------------------------------------------------

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                        "Packing and restoring", NotificationManager.IMPORTANCE_LOW);
                ch.setDescription("Shows progress while a pack is made or put back.");
                nm.createNotificationChannel(ch);
            }
        }
    }

    private int accentColor() {
        SharedPreferences p = getSharedPreferences(PackJobState.PREFS, MODE_PRIVATE);
        int appearance = p.getInt("appearance", 0);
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
        return dark ? 0xFF0A84FF : 0xFF007AFF;
    }

    public static String phaseLabel(int phase) {
        switch (phase) {
            case Packer.PHASE_READ: return "Reading the game files";
            case Packer.PHASE_WRITE: return "Packing";
            case Packer.PHASE_CHECK: return "Checking the pack";
            case Packer.PHASE_RESTORE: return "Putting files back";
            case Packer.PHASE_EXTRACT: return "Extracting";
            default: return "Working";
        }
    }

    private PendingIntent serviceIntent(String action, int requestCode) {
        Intent i = new Intent(this, PackService.class).setAction(action);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this, requestCode, i, flags);
    }

    private PendingIntent appIntent() {
        Intent i = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(this, 0, i, flags);
    }

    private Notification buildProgressNotification() {
        PackState st = PackState.get();
        if (st.conflictFile != null) {
            // The job is waiting for an answer: the notification
            // carries the question, so it can be answered without
            // opening the app.
            String text = st.conflictFile
                    + " is already where the files are going. Replace it with"
                    + " the new copy, or skip it and keep the one that is there?";
            Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_pack)
                    .setColor(accentColor())
                    .setContentTitle("A file is already there")
                    .setContentText(Friendly.shortName(st.conflictFile)
                            + " — replace it, or skip it?")
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(appIntent())
                    .setOngoing(true)
                    .setOnlyAlertOnce(true);
            b.addAction(0, "Replace", serviceIntent(ACTION_CONFLICT_REPLACE, 11));
            b.addAction(0, "Skip", serviceIntent(ACTION_CONFLICT_SKIP, 12));
            b.addAction(0, "Replace all", serviceIntent(ACTION_CONFLICT_REPLACE_ALL, 13));
            b.addAction(0, "Skip all", serviceIntent(ACTION_CONFLICT_SKIP_ALL, 14));
            return b.build();
        }
        String title;
        if (st.mode == PackState.Mode.RESTORE) {
            title = "Putting back " + st.jobTitle;
        } else if (st.mode == PackState.Mode.EXTRACT) {
            title = "Extracting " + st.jobTitle;
        } else if (st.mode == PackState.Mode.VERIFY) {
            title = "Checking " + st.jobTitle;
        } else {
            title = "Packing " + st.jobTitle;
        }
        if (st.batchLabel != null && !st.batchLabel.isEmpty()
                && st.mode == PackState.Mode.PACK) {
            title = st.batchLabel;
        }
        if (st.paused) title = "Paused — " + title;
        String text = phaseLabel(st.phase);
        if (st.currentFile != null && !st.currentFile.isEmpty()) {
            text += " · " + Friendly.shortName(st.currentFile);
        }
        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_pack)
                .setColor(accentColor())
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(appIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (st.totalBytes > 0) {
            b.setProgress(100, st.percent(), false);
        } else {
            b.setProgress(0, 0, true);
        }
        if (st.paused) {
            b.addAction(0, "Resume", serviceIntent(ACTION_RESUME, 2));
        } else {
            b.addAction(0, "Pause", serviceIntent(ACTION_PAUSE, 1));
        }
        b.addAction(0, "Stop", serviceIntent(ACTION_CANCEL, 3));
        return b.build();
    }

    private void refreshNotification(boolean force) {
        PackState st = PackState.get();
        if (st.status != PackState.Status.RUNNING) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastNotifAt < 300) return;
        lastNotifAt = now;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_PROGRESS, buildProgressNotification());
    }

    private void cancelProgressNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(NOTIF_PROGRESS);
    }

    private void showResultNotification(boolean ok, String title, String text) {
        cancelProgressNotification();
        Notification n = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(ok ? R.drawable.ic_stat_done : R.drawable.ic_stat_error)
                .setColor(accentColor())
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(appIntent())
                .setAutoCancel(true)
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIF_RESULT, n);
    }
}
