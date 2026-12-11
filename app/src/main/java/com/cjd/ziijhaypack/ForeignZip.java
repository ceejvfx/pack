package com.cjd.ziijhaypack;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Reads and extracts ZIP files that were NOT made by Pack by CJVFX —
 * any ZIP, from anyone (a game-data ZIP a friend shared, a download,
 * anything). This is the second way the Restore tab unpacks things,
 * next to putting a Pack by CJVFX pack back through its list.
 *
 * The table of contents (the "catalog") is read from the ZIP's
 * central directory when the archive can be read at random access
 * positions — that is fast and never decompresses anything. When it
 * cannot (some picked files only offer a stream), the catalog is
 * built by one streaming pass that counts every file's true size.
 *
 * Extraction streams one file at a time through a
 * {@link Packer.RestoreSink} — plain files, or the root / Shizuku
 * helper for game folders — so multi-GB archives never sit in
 * memory. Every file's CRC32 is checked as it finishes (that is
 * the check value the ZIP format itself carries). The first file
 * that fails its check stops the run: its half-written copy is
 * removed, the files already extracted stay where they are, and
 * the result names the file that failed.
 *
 * Pure Java, so the exact same code runs in the app and in the
 * desktop proof.
 */
public final class ForeignZip {

    private static final int BUF = 64 * 1024;

    /** Old ZIPs name their files in this encoding when the UTF-8
     *  flag is not set. Not present on every runtime; ISO-8859-1 is
     *  the fallback then. */
    private static final Charset LEGACY_NAME_CHARSET = legacyCharset();

    private static Charset legacyCharset() {
        try {
            return Charset.forName("Cp437");
        } catch (Exception e) {
            return StandardCharsets.ISO_8859_1;
        }
    }

    // ------------------------------------------------------------------
    // The catalog: one entry of the table of contents
    // ------------------------------------------------------------------

    public static final class Entry {
        public final String name;      // normalized, forward slashes, no trailing slash
        public final long size;        // uncompressed bytes; -1 when unknown
        public final long crc;         // CRC32; -1 when unknown
        public final boolean directory;

        public Entry(String name, long size, long crc, boolean directory) {
            this.name = name;
            this.size = size;
            this.crc = crc;
            this.directory = directory;
        }
    }

    public static final class ExtractResult {
        public int extractedCount;
        public int skippedCount;      // already out and checked (resume)
        /** Left untouched because a file was already there and
         *  the job's conflict policy (or the user's answer) said
         *  to keep it. These files were NOT written and NOT
         *  checked by this run — the result screens say so. */
        public final List<String> conflictSkipped = new ArrayList<>();
        public final List<Packer.FailedFile> failures = new ArrayList<>();
        /** True when a bad file stopped the run early: everything
         *  before it is in place, it and everything after it is not. */
        public boolean stoppedEarly;
        public String stoppedAt;      // the file that failed, when stoppedEarly

        public boolean success() {
            return failures.isEmpty();
        }
    }

    private static final Packer.Listener NOOP = new Packer.Listener() {
        @Override public void onPhase(int phase) { }
        @Override public void onFileStart(String relPath, int index, int total) { }
        @Override public void onFileProgress(String relPath, long doneBytes, long totalBytes) { }
        @Override public void onFileDone(String relPath) { }
    };

    /** Sum of the uncompressed sizes of all files (folders excluded). */
    public static long totalBytes(List<Entry> catalog) {
        long total = 0;
        if (catalog != null) {
            for (Entry e : catalog) {
                if (!e.directory && e.size > 0) total += e.size;
            }
        }
        return total;
    }

    public static int fileCount(List<Entry> catalog) {
        int n = 0;
        if (catalog != null) {
            for (Entry e : catalog) if (!e.directory) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------
    // Catalog from the central directory (random access)
    // ------------------------------------------------------------------

    private static final int SIG_EOCD = 0x06054b50;
    private static final int SIG_ZIP64_EOCD = 0x06064b50;
    private static final int SIG_ZIP64_LOCATOR = 0x07064b50;
    private static final int SIG_CENTRAL = 0x02014b50;

    /**
     * Reads the table of contents from the ZIP's central directory.
     * The channel is only ever read at chosen positions; nothing is
     * decompressed. Throws when the file is not a ZIP this reader
     * understands — callers fall back to the streaming catalog.
     */
    public static List<Entry> readCatalog(SeekableByteChannel ch) throws IOException {
        long size = ch.size();
        if (size < 22) throw new IOException("This file is too small to be a ZIP.");

        int tailLen = (int) Math.min(size, 65557);
        byte[] tail = readAt(ch, size - tailLen, tailLen);
        int eocd = -1;
        for (int i = tailLen - 22; i >= 0; i--) {
            if (u32(tail, i) == SIG_EOCD) {
                int commentLen = u16(tail, i + 20);
                if (i + 22 + commentLen == tailLen) {
                    eocd = i;
                    break;
                }
            }
        }
        if (eocd < 0) throw new IOException("This file does not look like a ZIP.");

        long entryCount = u16(tail, eocd + 10);
        long cdSize = u32(tail, eocd + 12);
        long cdOffset = u32(tail, eocd + 16);

        if (entryCount == 0xFFFF || cdSize == 0xFFFFFFFFL || cdOffset == 0xFFFFFFFFL) {
            // ZIP64: the real numbers live in the ZIP64 end record,
            // whose position the locator (right before the EOCD) gives.
            long eocdAbs = size - tailLen + eocd;
            if (eocdAbs < 20) throw new IOException("This ZIP's ending is damaged.");
            byte[] locator = readAt(ch, eocdAbs - 20, 20);
            if (u32(locator, 0) != SIG_ZIP64_LOCATOR) {
                throw new IOException("This ZIP's ending is damaged.");
            }
            long zip64Offset = u64(locator, 8);
            byte[] record = readAt(ch, zip64Offset, 56);
            if (u32(record, 0) != SIG_ZIP64_EOCD) {
                throw new IOException("This ZIP's ending is damaged.");
            }
            entryCount = u64(record, 32);
            cdSize = u64(record, 40);
            cdOffset = u64(record, 48);
        }
        if (cdSize < 0 || cdSize > 512L * 1024 * 1024 || cdOffset < 0 || cdOffset > size) {
            throw new IOException("This ZIP's table of contents is too large to trust.");
        }

        byte[] cd = readAt(ch, cdOffset, (int) cdSize);
        List<Entry> out = new ArrayList<>();
        int pos = 0;
        for (long i = 0; i < entryCount; i++) {
            if (pos + 46 > cd.length || u32(cd, pos) != SIG_CENTRAL) break;
            int flags = u16(cd, pos + 8);
            long crc = u32(cd, pos + 16);
            long compSize = u32(cd, pos + 20);
            long entrySize = u32(cd, pos + 24);
            int nameLen = u16(cd, pos + 28);
            int extraLen = u16(cd, pos + 30);
            int commentLen = u16(cd, pos + 32);
            int diskStart = u16(cd, pos + 34);
            long localOffset = u32(cd, pos + 42);
            if (pos + 46 + nameLen + extraLen + commentLen > cd.length) break;

            if (entrySize == 0xFFFFFFFFL || compSize == 0xFFFFFFFFL
                    || localOffset == 0xFFFFFFFFL || diskStart == 0xFFFF) {
                // ZIP64 extra field: the widened values appear in a
                // fixed order, one per field that overflowed.
                int extraPos = pos + 46 + nameLen;
                int extraEnd = extraPos + extraLen;
                while (extraPos + 4 <= extraEnd) {
                    int id = u16(cd, extraPos);
                    int len = u16(cd, extraPos + 2);
                    int data = extraPos + 4;
                    if (id == 0x0001) {
                        int p = data;
                        if (entrySize == 0xFFFFFFFFL && p + 8 <= extraEnd) {
                            entrySize = u64(cd, p);
                            p += 8;
                        }
                        if (compSize == 0xFFFFFFFFL && p + 8 <= extraEnd) {
                            p += 8; // compressed size: not needed here
                        }
                        // local header offset / disk number: not needed
                    }
                    extraPos = data + len;
                }
            }

            Charset cs = (flags & 0x800) != 0 ? StandardCharsets.UTF_8 : LEGACY_NAME_CHARSET;
            String name = new String(cd, pos + 46, nameLen, cs);
            boolean directory = name.endsWith("/") || name.endsWith("\\");
            String clean = cleanName(name);
            if (!clean.isEmpty()) {
                out.add(new Entry(clean, directory ? 0 : entrySize,
                        directory ? 0 : crc, directory));
            }
            pos += 46 + nameLen + extraLen + commentLen;
        }
        if (out.size() != entryCount) {
            // A partial table of contents would make the extract
            // look complete while files were never listed.
            throw new IOException("This ZIP's table of contents could not be read fully.");
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Catalog by one streaming pass (fallback)
    // ------------------------------------------------------------------

    /**
     * Builds the catalog by reading the whole archive once and
     * counting every file's true size and check value. Slower than
     * the central-directory read (it decompresses everything), so it
     * is only the fallback for archives that cannot be read at
     * random access positions.
     */
    public static List<Entry> readCatalog(InputStream in) throws IOException {
        List<Entry> out = new ArrayList<>();
        byte[] buf = new byte[BUF];
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry ze;
            while ((ze = zip.getNextEntry()) != null) {
                String raw = cleanName(ze.getName());
                boolean directory = ze.isDirectory() || ze.getName().endsWith("/")
                        || ze.getName().endsWith("\\");
                if (raw.isEmpty()) {
                    drainQuietly(zip, buf);
                    continue;
                }
                if (directory) {
                    out.add(new Entry(raw, 0, 0, true));
                    drainQuietly(zip, buf);
                    continue;
                }
                CRC32 crc = new CRC32();
                long count = 0;
                boolean bad = false;
                try {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        crc.update(buf, 0, n);
                        count += n;
                    }
                } catch (ZipException e) {
                    bad = true;
                }
                long entryCrc = ze.getCrc();
                out.add(new Entry(raw, count,
                        bad ? -1 : (entryCrc >= 0 ? entryCrc : crc.getValue()), false));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Extraction
    // ------------------------------------------------------------------

    /**
     * Streams the archive's files into the sink, one at a time,
     * checking every file's CRC32 against the catalog as it
     * finishes. Files in {@code skip} (already extracted and checked
     * by an earlier, interrupted run) are passed over. The first
     * file that fails its check stops the run: its half-written
     * copy is deleted, earlier files stay in place, and the result
     * says which file failed.
     */
    public static ExtractResult extract(Packer.ArchiveOpener opener, List<Entry> catalog,
                                        Packer.RestoreSink sink, Set<String> skip,
                                        Packer.Listener listener) throws IOException {
        return extract(opener, catalog, sink, skip, listener, Packer.CONFLICT_REPLACE);
    }

    /**
     * Extraction with a conflict policy for files that are
     * already where the files are going — the same three choices
     * as a restore (see {@link Packer#restore}): replace them,
     * skip them untouched (they land in
     * {@link ExtractResult#conflictSkipped} and are not checked),
     * or ask per file through {@link Packer.Listener#onConflict}.
     */
    public static ExtractResult extract(Packer.ArchiveOpener opener, List<Entry> catalog,
                                        Packer.RestoreSink sink, Set<String> skip,
                                        Packer.Listener listener, int conflictPolicy)
            throws IOException {
        if (listener == null) listener = NOOP;
        if (skip == null) skip = new HashSet<>();
        listener.onPhase(Packer.PHASE_EXTRACT);

        Map<String, ArrayDeque<Entry>> byName = new HashMap<>();
        int total = 0;
        if (catalog != null) {
            for (Entry e : catalog) {
                if (e.directory) continue;
                total++;
                byName.computeIfAbsent(e.name, k -> new ArrayDeque<>()).add(e);
            }
        }

        ExtractResult result = new ExtractResult();
        byte[] buf = new byte[BUF];
        int index = 0;

        try (ZipInputStream zip = new ZipInputStream(opener.open())) {
            ZipEntry ze;
            while ((ze = zip.getNextEntry()) != null) {
                String rawName = ze.getName();
                boolean isDir = ze.isDirectory()
                        || rawName.endsWith("/") || rawName.endsWith("\\");
                String name = cleanName(rawName);
                if (name.isEmpty()) {
                    drainQuietly(zip, buf);
                    continue;
                }
                if (isDir) {
                    if (Packer.isSafeRelPath(name)) {
                        try { sink.mkdir(name); } catch (IOException ignored) { }
                    }
                    drainQuietly(zip, buf);
                    continue;
                }
                ArrayDeque<Entry> queue = byName.get(name);
                Entry cat = queue != null ? queue.poll() : null;
                long wantSize = cat != null ? cat.size : ze.getSize();
                long wantCrc = cat != null ? cat.crc : ze.getCrc();

                if (!Packer.isSafeRelPath(name)) {
                    result.failures.add(new Packer.FailedFile(name,
                            "has an unsafe name, so it was skipped"));
                    drainQuietly(zip, buf);
                    continue;
                }

                index++;
                listener.onFileStart(name, index, total);
                if (skip.contains(name)) {
                    drainQuietly(zip, buf);
                    result.skippedCount++;
                    listener.onFileDone(name);
                    continue;
                }
                boolean alreadyThere = false;
                if (conflictPolicy != Packer.CONFLICT_REPLACE) {
                    try {
                        alreadyThere = sink.exists(name);
                    } catch (IOException e) {
                        result.failures.add(new Packer.FailedFile(name,
                                "could not be checked at the destination"));
                        drainQuietly(zip, buf);
                        listener.onFileDone(name);
                        continue;
                    }
                }
                if (alreadyThere) {
                    int decision = conflictPolicy == Packer.CONFLICT_SKIP
                            ? Packer.CONFLICT_SKIP : listener.onConflict(name);
                    if (decision == Packer.CONFLICT_SKIP) {
                        drainQuietly(zip, buf);
                        result.conflictSkipped.add(name);
                        listener.onFileDone(name);
                        continue;
                    }
                    // Replace: fall through and write over it;
                    // the new copy is checked like any other file.
                }

                CRC32 crc = new CRC32();
                long count = 0;
                String failReason = null;
                try (OutputStream outStream = sink.create(name)) {
                    int n;
                    while ((n = zip.read(buf)) > 0) {
                        outStream.write(buf, 0, n);
                        crc.update(buf, 0, n);
                        count += n;
                        listener.onFileProgress(name, count,
                                wantSize >= 0 ? wantSize : count);
                    }
                } catch (ZipException e) {
                    failReason = reasonFor(e);
                } catch (IOException e) {
                    failReason = "could not be written to the folder";
                }
                if (failReason == null && wantSize >= 0 && count != wantSize) {
                    failReason = "did not check out — the ZIP may be damaged";
                }
                if (failReason == null && wantCrc >= 0 && crc.getValue() != wantCrc) {
                    failReason = "did not check out — the ZIP may be damaged";
                }
                if (failReason != null) {
                    try { sink.delete(name); } catch (IOException ignored) { }
                    result.failures.add(new Packer.FailedFile(name, failReason));
                    result.stoppedEarly = true;
                    result.stoppedAt = name;
                    listener.onFileDone(name);
                    break;
                }
                result.extractedCount++;
                listener.onFileVerified(name);
                listener.onFileDone(name);
            }
        }
        if (!result.stoppedEarly) {
            // Anything the catalog promised but the archive never
            // delivered (a truncated ZIP ends quietly) is a
            // failure, never a silent success.
            for (Map.Entry<String, ArrayDeque<Entry>> e : byName.entrySet()) {
                for (Entry missing : e.getValue()) {
                    if (Packer.isSafeRelPath(missing.name)) {
                        result.failures.add(new Packer.FailedFile(missing.name,
                                "is missing from the ZIP — it may be damaged"));
                    }
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String reasonFor(ZipException e) {
        String m = e.getMessage();
        if (m != null && m.toLowerCase(java.util.Locale.US).contains("method")) {
            return "uses a kind of squeezing this app cannot open";
        }
        return "did not check out — the ZIP may be damaged";
    }

    /** ZIP names use forward slashes; some tools write backslashes.
     *  Directory entries lose their trailing slash so every part of
     *  the app names a folder the same way. */
    private static String cleanName(String name) {
        if (name == null) return "";
        String clean = name.replace('\\', '/');
        while (clean.startsWith("/")) clean = clean.substring(1);
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        return clean;
    }

    private static void drainQuietly(ZipInputStream zip, byte[] buf) {
        try {
            while (zip.read(buf) > 0) {
                // discard
            }
        } catch (IOException ignored) {
            // Skipping is best-effort; the next entry is read fresh.
        }
    }

    private static byte[] readAt(SeekableByteChannel ch, long pos, int len)
            throws IOException {
        byte[] out = new byte[len];
        ByteBuffer bb = ByteBuffer.wrap(out);
        ch.position(pos);
        while (bb.hasRemaining()) {
            int n = ch.read(bb);
            if (n < 0) throw new IOException("The file ended sooner than expected.");
        }
        return out;
    }

    private static int u16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static long u32(byte[] b, int off) {
        return (b[off] & 0xFFL) | ((b[off + 1] & 0xFFL) << 8)
                | ((b[off + 2] & 0xFFL) << 16) | ((b[off + 3] & 0xFFL) << 24);
    }

    private static long u64(byte[] b, int off) {
        long v = 0;
        for (int i = 7; i >= 0; i--) {
            v = (v << 8) | (b[off + i] & 0xFFL);
        }
        return v;
    }
}
