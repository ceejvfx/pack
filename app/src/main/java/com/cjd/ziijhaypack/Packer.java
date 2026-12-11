package com.cjd.ziijhaypack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * The pack engine: folder -> one checked ZIP pack, and back.
 *
 * Pure Java (only java.util.zip), so the exact same code runs in the
 * app and in the desktop proof. The Android side feeds it through the
 * Source / RestoreSink interfaces (real folders, or folders the user
 * allowed through the system picker).
 *
 * Packing works in two passes:
 *   1. READ — every file is read once to measure it, hash it
 *      (SHA-256 + CRC32), and test how much it would shrink.
 *   2. WRITE — the archive is written. A file is squeezed (DEFLATE,
 *      strongest level) only when squeezing truly makes it smaller;
 *      a file that is already compressed is STORED as-is, so packing
 *      never wastes time or battery for nothing.
 * The pack list (PackManifest) is written as the first entry.
 *
 * After writing, CHECK re-reads the finished archive and compares
 * every file against its hash. A pack is only called "done" after
 * that check passes.
 */
public final class Packer {

    public static final int PHASE_READ = 0;
    public static final int PHASE_WRITE = 1;
    public static final int PHASE_CHECK = 2;
    public static final int PHASE_RESTORE = 3;
    /** Extracting a foreign ZIP (see {@link ForeignZip}). */
    public static final int PHASE_EXTRACT = 4;

    // What to do when a file being restored or extracted is
    // already at the destination. The user picks one for the
    // whole job on the confirm card; it can be changed per job.
    /** Overwrite the file that is there, then check the new copy. */
    public static final int CONFLICT_REPLACE = 0;
    /** Leave the file that is there untouched; never checked. */
    public static final int CONFLICT_SKIP = 1;
    /** Pause the job and ask the user, file by file. */
    public static final int CONFLICT_ASK = 2;

    private static final int BUF = 64 * 1024;

    /**
     * "Fast" packing style: store every file as-is, never test
     * whether squeezing would help and never squeeze. The pack is
     * bigger, but packing takes a fraction of the time — the user
     * picks it on the confirm card ("Fast — no squeezing, the
     * pack will be bigger"). The default is the "Smallest" style:
     * test-squeeze each file and keep whichever is smaller.
     */
    private boolean fastMode = false;

    public void setFastMode(boolean fastMode) {
        this.fastMode = fastMode;
    }

    public boolean isFastMode() {
        return fastMode;
    }

    // ------------------------------------------------------------------
    // Interfaces the platform implements
    // ------------------------------------------------------------------

    /** A folder tree to pack. Paths are relative, forward slashes. */
    public interface Source {
        List<SourceFile> list() throws IOException;

        InputStream open(String relPath) throws IOException;
    }

    public static final class SourceFile {
        public final String relPath;
        public final long size;          // advisory; the read pass measures the truth
        public final boolean directory;
        public final long lastModified;  // 0 when unknown

        public SourceFile(String relPath, long size, boolean directory, long lastModified) {
            this.relPath = relPath;
            this.size = size;
            this.directory = directory;
            this.lastModified = lastModified;
        }
    }

    /** Where restored files go. Paths are relative, forward slashes. */
    public interface RestoreSink {
        OutputStream create(String relPath) throws IOException;

        void mkdir(String relPath) throws IOException;

        void delete(String relPath) throws IOException;

        /** True when a file is already at this path. Only asked
         *  when the job's conflict policy is not "replace", so the
         *  plain overwrite path never pays for the check. */
        boolean exists(String relPath) throws IOException;
    }

    /** Opens a fresh stream over an archive, as often as needed. */
    public interface ArchiveOpener {
        InputStream open() throws IOException;
    }

    public interface Listener {
        void onPhase(int phase);

        void onFileStart(String relPath, int index, int total);

        void onFileProgress(String relPath, long doneBytes, long totalBytes);

        void onFileDone(String relPath);

        /** Restore only: this file was written AND passed its check.
         *  The app uses it to save resume progress — a file that
         *  failed its check is never reported here. */
        default void onFileVerified(String relPath) { }

        /** Restore/extract only, and only under the
         *  {@link #CONFLICT_ASK} policy: a file with this name is
         *  already at the destination. Return
         *  {@link #CONFLICT_REPLACE} or {@link #CONFLICT_SKIP} for
         *  this file. Called on the job thread; the app may block
         *  here while it asks the user. The default replaces. */
        default int onConflict(String relPath) {
            return CONFLICT_REPLACE;
        }
    }

    private static final Listener NOOP = new Listener() {
        @Override public void onPhase(int phase) { }
        @Override public void onFileStart(String relPath, int index, int total) { }
        @Override public void onFileProgress(String relPath, long doneBytes, long totalBytes) { }
        @Override public void onFileDone(String relPath) { }
    };

    // ------------------------------------------------------------------
    // Results
    // ------------------------------------------------------------------

    public static final class PackResult {
        public long totalOriginalBytes;
        public long totalPackedBytes;   // sum of the file entries as stored in the pack
        public int fileCount;
        public int deflatedCount;
        public int storedCount;

        /** Share of size removed by packing, 0-100. */
        public int savedPercent() {
            if (totalOriginalBytes <= 0) return 0;
            long saved = totalOriginalBytes - totalPackedBytes;
            if (saved < 0) saved = 0;
            return (int) (saved * 100 / totalOriginalBytes);
        }
    }

    public static final class CheckResult {
        public boolean ok;
        public int checkedFiles;
        public final List<String> problems = new ArrayList<>();
    }

    public static final class FailedFile {
        public final String path;
        public final String reason;

        public FailedFile(String path, String reason) {
            this.path = path;
            this.reason = reason;
        }
    }

    public static final class RestoreResult {
        public int restoredCount;
        /** Passed over because an earlier run already wrote and
         *  checked them (the resume set). */
        public int skippedCount;
        /** Left untouched because a file was already there and
         *  the job's conflict policy (or the user's answer) said
         *  to keep it. These files were NOT written and NOT
         *  checked by this run — the result screens say so. */
        public final List<String> conflictSkipped = new ArrayList<>();
        public final List<FailedFile> failures = new ArrayList<>();

        public boolean success() {
            return failures.isEmpty();
        }
    }

    // ------------------------------------------------------------------
    // Pass 1: read and measure
    // ------------------------------------------------------------------

    public PackManifest analyze(Source source, String kind, String packageName,
                                String sourceName, Listener listener) throws IOException {
        if (listener == null) listener = NOOP;
        listener.onPhase(PHASE_READ);

        List<SourceFile> all = new ArrayList<>(source.list());
        all.sort((a, b) -> a.relPath.compareTo(b.relPath));

        PackManifest manifest = new PackManifest();
        manifest.createdEpochMs = System.currentTimeMillis();
        manifest.kind = kind;
        manifest.packageName = packageName != null ? packageName : "";
        manifest.sourceName = sourceName != null ? sourceName : "";

        int total = 0;
        for (SourceFile f : all) if (!f.directory) total++;
        int index = 0;

        java.util.Set<String> seenPaths = new HashSet<>();
        for (SourceFile f : all) {
            if (!isSafeRelPath(f.relPath)) {
                // Never silently leave a file out of a pack that
                // will be called complete.
                throw new IOException("A file name cannot be packed safely: "
                        + f.relPath + ". Please rename it and try again.");
            }
            if (!seenPaths.add(f.relPath)) {
                throw new IOException("Two files would have the same name "
                        + "in the pack: " + f.relPath
                        + ". Please rename one and try again.");
            }
            if (f.directory) {
                manifest.files.add(new PackManifest.FileRec(f.relPath, true));
                continue;
            }
            if (PackManifest.ENTRY_NAME.equals(f.relPath)) {
                throw new IOException("A file named " + PackManifest.ENTRY_NAME
                        + " is in the way. Please rename it and try again.");
            }
            index++;
            listener.onFileStart(f.relPath, index, total);
            PackManifest.FileRec rec = measure(source, f, listener);
            manifest.files.add(rec);
            listener.onFileDone(f.relPath);
        }
        return manifest;
    }

    /** Reads one file fully: size, SHA-256, CRC32, and squeezed size. */
    private PackManifest.FileRec measure(Source source, SourceFile f, Listener listener)
            throws IOException {
        MessageDigest sha = newSha256();
        CRC32 crc = new CRC32();
        // In Fast style there is no test-squeeze at all: the file
        // will be stored as-is, so measuring the squeeze would
        // only burn time and battery.
        Deflater def = fastMode ? null : new Deflater(Deflater.BEST_COMPRESSION, true);
        byte[] inBuf = new byte[BUF];
        byte[] outBuf = new byte[BUF];
        long size = 0;
        long squeezed = 0;
        try (InputStream in = source.open(f.relPath)) {
            int n;
            while ((n = in.read(inBuf)) > 0) {
                sha.update(inBuf, 0, n);
                crc.update(inBuf, 0, n);
                size += n;
                if (def != null) {
                    def.setInput(inBuf, 0, n);
                    while (!def.needsInput()) {
                        squeezed += def.deflate(outBuf, 0, outBuf.length);
                    }
                }
                listener.onFileProgress(f.relPath, size, Math.max(f.size, size));
            }
        } finally {
            if (def != null) {
                def.finish();
                while (!def.finished()) {
                    squeezed += def.deflate(outBuf, 0, outBuf.length);
                }
                def.end();
            }
        }
        PackManifest.FileRec rec = new PackManifest.FileRec(f.relPath, false);
        rec.size = size;
        rec.sha256 = toHex(sha.digest());
        rec.crc = crc.getValue();
        // Squeeze only when it truly helps. Game data is often already
        // compressed; storing it as-is is faster and just as small.
        rec.method = (!fastMode && size > 0 && squeezed < size)
                ? PackManifest.METHOD_DEFLATED : PackManifest.METHOD_STORED;
        return rec;
    }

    // ------------------------------------------------------------------
    // Pass 2: write the archive
    // ------------------------------------------------------------------

    public PackResult pack(Source source, PackManifest manifest, OutputStream out,
                           Listener listener) throws IOException {
        if (listener == null) listener = NOOP;
        listener.onPhase(PHASE_WRITE);

        PackResult result = new PackResult();
        byte[] buf = new byte[BUF];

        ZipOutputStream zip = new ZipOutputStream(out);
        zip.setLevel(Deflater.BEST_COMPRESSION);
        try {
            // The pack list goes first, stored as-is (it is small).
            byte[] listBytes = manifest.toJson().getBytes(StandardCharsets.UTF_8);
            CRC32 listCrc = new CRC32();
            listCrc.update(listBytes);
            ZipEntry listEntry = new ZipEntry(PackManifest.ENTRY_NAME);
            listEntry.setMethod(ZipEntry.STORED);
            listEntry.setSize(listBytes.length);
            listEntry.setCompressedSize(listBytes.length);
            listEntry.setCrc(listCrc.getValue());
            zip.putNextEntry(listEntry);
            zip.write(listBytes);
            zip.closeEntry();

            int total = manifest.fileCount();
            int index = 0;
            for (PackManifest.FileRec rec : manifest.files) {
                if (rec.directory) {
                    ZipEntry dir = new ZipEntry(rec.path + "/");
                    dir.setMethod(ZipEntry.STORED);
                    dir.setSize(0);
                    dir.setCompressedSize(0);
                    dir.setCrc(0);
                    zip.putNextEntry(dir);
                    zip.closeEntry();
                    continue;
                }
                index++;
                listener.onFileStart(rec.path, index, total);
                ZipEntry entry = new ZipEntry(rec.path);
                if (PackManifest.METHOD_DEFLATED.equals(rec.method)) {
                    entry.setMethod(ZipEntry.DEFLATED);
                } else {
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(rec.size);
                    entry.setCompressedSize(rec.size);
                    entry.setCrc(rec.crc);
                }
                zip.putNextEntry(entry);
                long written = 0;
                try (InputStream in = source.open(rec.path)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        zip.write(buf, 0, n);
                        written += n;
                        listener.onFileProgress(rec.path, written, rec.size);
                    }
                }
                if (written != rec.size) {
                    throw new IOException("A file changed while packing: " + rec.path);
                }
                zip.closeEntry();

                long packed = entry.getCompressedSize();
                if (packed < 0) packed = rec.size;
                result.totalPackedBytes += packed;
                result.totalOriginalBytes += rec.size;
                result.fileCount++;
                if (PackManifest.METHOD_DEFLATED.equals(rec.method)) result.deflatedCount++;
                else result.storedCount++;
                listener.onFileDone(rec.path);
            }
        } finally {
            zip.close();
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Reading the pack list back
    // ------------------------------------------------------------------

    public PackManifest readManifest(ArchiveOpener opener) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(opener.open())) {
            ZipEntry entry;
            byte[] buf = new byte[BUF];
            while ((entry = zip.getNextEntry()) != null) {
                if (PackManifest.ENTRY_NAME.equals(entry.getName())) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    int n;
                    long total = 0;
                    while ((n = zip.read(buf)) > 0) {
                        total += n;
                        if (total > 64L * 1024 * 1024) {
                            throw new IOException("The pack list is too large to trust.");
                        }
                        bos.write(buf, 0, n);
                    }
                    PackManifest manifest = PackManifest.fromJson(
                            new String(bos.toByteArray(), StandardCharsets.UTF_8));
                    manifest.validate();
                    return manifest;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Check a finished pack
    // ------------------------------------------------------------------

    public CheckResult verify(ArchiveOpener opener, Listener listener) throws IOException {
        if (listener == null) listener = NOOP;
        listener.onPhase(PHASE_CHECK);

        CheckResult result = new CheckResult();
        PackManifest manifest = readManifest(opener);
        if (manifest == null) {
            result.problems.add("This file has no Pack by CJVFX list inside.");
            result.ok = false;
            return result;
        }

        Map<String, PackManifest.FileRec> remaining = new HashMap<>();
        for (PackManifest.FileRec f : manifest.files) {
            if (!f.directory) remaining.put(f.path, f);
        }

        byte[] buf = new byte[BUF];
        int total = manifest.fileCount();
        int index = 0;
        // Set when the archive itself breaks mid-read (a damaged
        // entry fails its own CRC check inside the ZIP reader):
        // the file being read is reported, and the check stops —
        // nothing after the break can be read reliably, and the
        // files beyond it are NOT called missing.
        boolean aborted = false;
        try (ZipInputStream zip = new ZipInputStream(opener.open())) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (PackManifest.ENTRY_NAME.equals(name) || entry.isDirectory()) {
                    drain(zip, buf);
                    continue;
                }
                PackManifest.FileRec rec = remaining.remove(name);
                if (rec == null) {
                    result.problems.add(name + ": not in the pack's list");
                    drain(zip, buf);
                    continue;
                }
                index++;
                listener.onFileStart(name, index, total);
                MessageDigest sha = newSha256();
                long count = 0;
                boolean bad = false;
                try {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        sha.update(buf, 0, n);
                        count += n;
                        listener.onFileProgress(name, count, rec.size);
                    }
                } catch (IOException e) {
                    bad = true;
                    aborted = true;
                }
                if (bad || count != rec.size || !toHex(sha.digest()).equals(rec.sha256)) {
                    result.problems.add(name + ": does not match its check");
                } else {
                    result.checkedFiles++;
                }
                listener.onFileDone(name);
                if (aborted) break;
            }
        } catch (IOException e) {
            result.problems.add("The pack could not be read fully — it may be damaged");
            aborted = true;
        }
        if (aborted) {
            result.problems.add("The rest of the pack could not be checked");
        } else {
            for (String missing : remaining.keySet()) {
                result.problems.add(missing + ": missing from the pack");
            }
        }
        result.ok = result.problems.isEmpty();
        return result;
    }

    // ------------------------------------------------------------------
    // Restore
    // ------------------------------------------------------------------

    /**
     * Writes the pack's files back through the sink, checking every
     * file's hash as it is written. Files in {@code skip} (already
     * restored and checked by an earlier, interrupted run) are passed
     * over. A file that fails its check is deleted again and reported
     * — never left half-written in place.
     */
    public RestoreResult restore(ArchiveOpener opener, PackManifest manifest,
                                 RestoreSink sink, Set<String> skip,
                                 Listener listener) throws IOException {
        return restore(opener, manifest, sink, skip, listener, CONFLICT_REPLACE);
    }

    /**
     * Restore with a conflict policy for files that are already at
     * the destination: {@link #CONFLICT_REPLACE} overwrites and
     * checks them like any other file; {@link #CONFLICT_SKIP}
     * leaves them untouched (and un-checked — they land in
     * {@link RestoreResult#conflictSkipped}); {@link #CONFLICT_ASK}
     * asks {@link Listener#onConflict} per conflicting file.
     * Files in the resume set are passed over before any of this —
     * they were written and checked by the earlier run already.
     */
    public RestoreResult restore(ArchiveOpener opener, PackManifest manifest,
                                 RestoreSink sink, Set<String> skip,
                                 Listener listener, int conflictPolicy)
            throws IOException {
        if (listener == null) listener = NOOP;
        if (skip == null) skip = new HashSet<>();
        listener.onPhase(PHASE_RESTORE);

        RestoreResult result = new RestoreResult();
        byte[] buf = new byte[BUF];
        int total = manifest.fileCount();
        int index = 0;
        java.util.Set<String> seenInArchive = new HashSet<>();

        try (ZipInputStream zip = new ZipInputStream(opener.open())) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = normalize(entry.getName());
                if (PackManifest.ENTRY_NAME.equals(name)) {
                    drain(zip, buf);
                    continue;
                }
                if (entry.isDirectory() || name.endsWith("/")) {
                    String dir = name.endsWith("/")
                            ? name.substring(0, name.length() - 1) : name;
                    if (isSafeRelPath(dir)) {
                        try { sink.mkdir(dir); } catch (IOException ignored) { }
                    }
                    drain(zip, buf);
                    continue;
                }
                if (!isSafeRelPath(name)) {
                    result.failures.add(new FailedFile(name, "has an unsafe name"));
                    drain(zip, buf);
                    continue;
                }
                PackManifest.FileRec rec = manifest.find(name);
                if (rec == null || rec.directory) {
                    result.failures.add(new FailedFile(name, "was not in the pack's list"));
                    drain(zip, buf);
                    continue;
                }
                index++;
                listener.onFileStart(name, index, total);
                if (!seenInArchive.add(name)) {
                    result.failures.add(new FailedFile(name,
                            "appears twice in the pack"));
                    drain(zip, buf);
                    listener.onFileDone(name);
                    continue;
                }
                if (skip.contains(name)) {
                    drain(zip, buf);
                    result.skippedCount++;
                    listener.onFileDone(name);
                    continue;
                }
                boolean alreadyThere = false;
                if (conflictPolicy != CONFLICT_REPLACE) {
                    try {
                        alreadyThere = sink.exists(name);
                    } catch (IOException e) {
                        result.failures.add(new FailedFile(name,
                                "could not be checked at the destination"));
                        drain(zip, buf);
                        listener.onFileDone(name);
                        continue;
                    }
                }
                if (alreadyThere) {
                    int decision = conflictPolicy == CONFLICT_SKIP
                            ? CONFLICT_SKIP : listener.onConflict(name);
                    if (decision == CONFLICT_SKIP) {
                        drain(zip, buf);
                        result.conflictSkipped.add(name);
                        listener.onFileDone(name);
                        continue;
                    }
                    // Replace: fall through and write over it;
                    // the new copy is checked like any other file.
                }
                MessageDigest sha = newSha256();
                long count = 0;
                boolean writeFailed = false;
                try (OutputStream out = sink.create(name)) {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        sha.update(buf, 0, n);
                        count += n;
                        listener.onFileProgress(name, count, rec.size);
                    }
                } catch (IOException e) {
                    writeFailed = true;
                }
                if (writeFailed) {
                    try { sink.delete(name); } catch (IOException ignored) { }
                    result.failures.add(new FailedFile(name,
                            "could not be written to the folder"));
                } else if (count != rec.size || !toHex(sha.digest()).equals(rec.sha256)) {
                    try { sink.delete(name); } catch (IOException ignored) { }
                    result.failures.add(new FailedFile(name,
                            "did not match its check — the pack may be damaged"));
                } else {
                    result.restoredCount++;
                    listener.onFileVerified(name);
                }
                listener.onFileDone(name);
            }
        }
        for (PackManifest.FileRec rec : manifest.files) {
            if (!rec.directory && !seenInArchive.contains(rec.path)) {
                result.failures.add(new FailedFile(rec.path,
                        "is missing from the pack"));
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Relative paths inside a pack must stay inside the folder. */
    public static boolean isSafeRelPath(String path) {
        if (path == null || path.isEmpty()) return false;
        if (path.startsWith("/") || path.indexOf('\\') >= 0) return false;
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) return false;
        }
        return true;
    }

    private static String normalize(String zipName) {
        return zipName == null ? "" : zipName.replace('\\', '/');
    }

    private static void drain(ZipInputStream zip, byte[] buf) throws IOException {
        while (zip.read(buf) > 0) {
            // discard
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static String toHex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = digits[(bytes[i] >> 4) & 0xF];
            out[i * 2 + 1] = digits[bytes[i] & 0xF];
        }
        return new String(out);
    }
}
