package com.cjd.ziijhaypack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared, observable state of the current pack/restore job.
 * The foreground service writes here; the activity (progress screen
 * and the floating job bar) reads and listens. Because the state
 * lives outside both, leaving and returning to the app never loses
 * or restarts the job.
 */
public class PackState {

    public enum Status { IDLE, RUNNING, DONE, FAILED }

    public enum Mode { NONE, PACK, RESTORE, EXTRACT, VERIFY }

    public interface Listener {
        void onStateChanged();
    }

    /** One file in the pack, as shown in the file lists. */
    public static class FileItem {
        public final String name;
        public final long size;

        public FileItem(String name, long size) {
            this.name = name;
            this.size = size;
        }
    }

    private static final PackState INSTANCE = new PackState();

    public static PackState get() {
        return INSTANCE;
    }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    public volatile Status status = Status.IDLE;
    public volatile Mode mode = Mode.NONE;
    public volatile int phase = -1;              // Packer.PHASE_* while running
    public volatile boolean paused = false;
    public volatile boolean cancelled = false;
    public volatile String jobTitle = "";        // game name or pack name
    public volatile String currentFile = "";
    public volatile int currentIndex = 0;        // 1-based
    public volatile int totalFiles = 0;
    public volatile long currentFileBytes = 0;
    public volatile long currentFileTotal = 0;
    public volatile long processedBytes = 0;     // content handled so far (this phase run)
    public volatile long totalBytes = 0;         // content total for the job
    public volatile List<FileItem> files = new ArrayList<>();
    public volatile String destDisplay = "";     // friendly "Saved to" / "Put back to" text
    public volatile PackManifest manifest = null;
    public volatile Packer.PackResult packResult = null;
    public volatile Packer.CheckResult checkResult = null;
    public volatile Packer.RestoreResult restoreResult = null;
    public volatile ForeignZip.ExtractResult extractResult = null;
    public volatile long archiveBytes = -1;      // final pack size, when known
    public volatile String errorMessage = null;

    /** Under the "Ask me" conflict policy: the file the job is
     *  waiting for an answer about, or null when no question is
     *  open. The job thread blocks in awaitConflictAnswer() while
     *  this is set; the progress screen and the notification show
     *  the question, and either one can answer it. */
    public volatile String conflictFile = null;

    /** Batch packs: "Game 2 of 5 — <name>" while a batch runs;
     *  "" for an ordinary single job. Shown by the job bar and
     *  the progress screen. */
    public volatile String batchLabel = "";

    /** Restore with the safety-backup toggle on: where the backup
     *  pack went, or why there is none ("Nothing to back up — the
     *  folder is empty"). Shown on the result screen. "" when the
     *  toggle was off. */
    public volatile String backupNote = "";

    /** Batch packs: one summary line per game, filled as the
     *  queue runs and shown on the final result screen. NOT
     *  cleared by resetForJob — the last game of a batch must not
     *  wipe the lines of the games before it. Cleared when a
     *  batch (or a fresh single job) starts. */
    public volatile List<String> batchSummary = new ArrayList<>();

    private final Object pauseLock = new Object();
    private final Object conflictLock = new Object();
    private int conflictAnswer = -1;          // Packer.CONFLICT_* once answered
    private boolean conflictAnswerAll = false;

    private PackState() {
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public void resetForJob(Mode mode, String title, List<FileItem> fileList,
                            long totalBytes, String destDisplay, PackManifest manifest) {
        this.mode = mode;
        status = Status.RUNNING;
        phase = -1;
        paused = false;
        cancelled = false;
        jobTitle = title != null ? title : "";
        currentFile = "";
        currentIndex = 0;
        totalFiles = fileList.size();
        currentFileBytes = 0;
        currentFileTotal = 0;
        processedBytes = 0;
        this.totalBytes = totalBytes;
        files = fileList;
        this.destDisplay = destDisplay != null ? destDisplay : "";
        this.manifest = manifest;
        synchronized (conflictLock) {
            conflictFile = null;
            conflictAnswer = -1;
            conflictAnswerAll = false;
        }
        packResult = null;
        checkResult = null;
        restoreResult = null;
        extractResult = null;
        archiveBytes = -1;
        errorMessage = null;
        // batchLabel and batchSummary deliberately survive: the
        // service sets them around each game of a batch, and the
        // final result screen reads the summary after the last
        // game's own reset. backupNote is per-restore, so it goes.
        backupNote = "";
        fire();
    }

    public void setPhase(int phase) {
        this.phase = phase;
        fire();
    }

    public void updateProgress(String file, int index, int total,
                               long fileBytes, long fileTotal, long processed) {
        currentFile = file;
        currentIndex = index;
        totalFiles = total;
        currentFileBytes = fileBytes;
        currentFileTotal = fileTotal;
        processedBytes = processed;
        fire();
    }

    public void finishOk() {
        status = Status.DONE;
        paused = false;
        fire();
    }

    public void finishFailed(String message) {
        errorMessage = message;
        status = Status.FAILED;
        paused = false;
        fire();
    }

    public void backToIdle() {
        status = Status.IDLE;
        mode = Mode.NONE;
        phase = -1;
        paused = false;
        cancelled = false;
        synchronized (conflictLock) {
            conflictFile = null;
            conflictAnswer = -1;
            conflictAnswerAll = false;
            conflictLock.notifyAll();
        }
        currentFile = "";
        currentIndex = 0;
        currentFileBytes = 0;
        currentFileTotal = 0;
        batchLabel = "";
        backupNote = "";
        resultClear();
        fire();
    }

    private void resultClear() {
        packResult = null;
        checkResult = null;
        restoreResult = null;
        extractResult = null;
        errorMessage = null;
    }

    /** 0-100 progress across the whole job, by content bytes. */
    public int percent() {
        if (totalBytes > 0) {
            long done = Math.min(processedBytes, totalBytes);
            return (int) (done * 100 / totalBytes);
        }
        if (totalFiles > 0) {
            return Math.min(100, currentIndex * 100 / totalFiles);
        }
        return 0;
    }

    /** 0-100 progress inside the file being handled right now. */
    public int currentFilePercent() {
        if (currentFileTotal <= 0) return 0;
        long done = Math.min(currentFileBytes, currentFileTotal);
        return (int) (done * 100 / currentFileTotal);
    }

    // ------------------------------------------------------------------
    // Pause / cancel, driven by the job bar, the progress screen and
    // the notification. The service thread waits in awaitIfPaused().
    // ------------------------------------------------------------------

    public void setPaused(boolean paused) {
        synchronized (pauseLock) {
            this.paused = paused;
            pauseLock.notifyAll();
        }
        fire();
    }

    public void requestCancel() {
        synchronized (pauseLock) {
            cancelled = true;
            paused = false;
            pauseLock.notifyAll();
        }
        synchronized (conflictLock) {
            conflictLock.notifyAll();
        }
        fire();
    }

    // ------------------------------------------------------------------
    // "Ask me" conflicts. The job thread puts the question up and
    // waits; the progress screen or the notification answers it.
    // Nothing here touches the UI or the disk — the wait and the
    // answer are a few field writes, so answering can never block
    // the UI thread.
    // ------------------------------------------------------------------

    /**
     * Called by the job thread when a file is already at the
     * destination under the "Ask me" policy. Publishes the
     * question (screens and the notification render it from
     * {@link #conflictFile}) and waits for the answer.
     *
     * @return {decision, applyToAll ? 1 : 0}, where decision is
     *         Packer.CONFLICT_REPLACE or Packer.CONFLICT_SKIP.
     * @throws CancelledException when the job is stopped while waiting.
     */
    public int[] awaitConflictAnswer(String relPath) {
        synchronized (conflictLock) {
            conflictFile = relPath;
            conflictAnswer = -1;
            conflictAnswerAll = false;
        }
        fire();
        synchronized (conflictLock) {
            while (conflictAnswer < 0) {
                if (cancelled) {
                    conflictFile = null;
                    fire();
                    throw new CancelledException();
                }
                try {
                    conflictLock.wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    conflictFile = null;
                    throw new CancelledException();
                }
            }
            int decision = conflictAnswer;
            boolean all = conflictAnswerAll;
            conflictFile = null;
            fire();
            return new int[]{decision, all ? 1 : 0};
        }
    }

    /**
     * Answers the open conflict question. Safe to call from the
     * UI thread or a notification action: it only records the
     * answer and wakes the job thread. Ignored when no question
     * is open.
     *
     * @param applyToAll true when the user picked "Replace all"
     *                   or "Skip all" — the service records that
     *                   standing decision in the job state, so no
     *                   later conflict in this job asks again.
     */
    public void answerConflict(int decision, boolean applyToAll) {
        synchronized (conflictLock) {
            if (conflictFile == null) return;
            conflictAnswer = decision;
            conflictAnswerAll = applyToAll;
            conflictLock.notifyAll();
        }
        fire();
    }

    /** Thrown by the service thread when the user cancels. */
    public static final class CancelledException extends RuntimeException {
    }

    /** Called often by the service thread: waits while paused,
     *  throws when cancelled. */
    public void checkpoint() {
        synchronized (pauseLock) {
            while (paused && !cancelled) {
                try {
                    pauseLock.wait(200);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new CancelledException();
                }
            }
            if (cancelled) throw new CancelledException();
        }
    }

    private void fire() {
        for (Listener l : listeners) {
            l.onStateChanged();
        }
    }
}
