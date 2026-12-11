package com.cjd.ziijhaypack;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Vector;

/**
 * Split packs: one pack written as several part files, for the
 * places a single huge file cannot go (chat and upload size
 * limits). The pack itself is unchanged — it is still one ZIP
 * stream — the stream is simply cut at exact byte boundaries:
 *
 *   Foo.zippack.001, Foo.zippack.002, …   the parts, in order
 *   Foo.parts.txt                          a tiny plain-text index
 *
 * The index names every part with its size and SHA-256, so a
 * restore can check that ALL parts are present and undamaged
 * before a single file is written back — a missing or damaged
 * part stops everything, with the part named. The pack's own
 * manifest is the ZIP's first entry, so it always lives in the
 * first part; reading the parts as one joined stream reaches it
 * (and everything else) exactly like a single file.
 *
 * Pure Java: the parts can live anywhere the {@link PartFactory}
 * / {@link PartOpener} pair can reach — plain files here, the
 * app's storage routes on Android.
 */
public final class SplitPack {

    private SplitPack() {
    }

    // ------------------------------------------------------------------
    // Names
    // ------------------------------------------------------------------

    /** "Foo" -> "Foo.zippack" (the base the part numbers hang off). */
    public static String splitBase(String name) {
        return name + ".zippack";
    }

    /** "Foo" -> "Foo.parts.txt" (the index file's name). */
    public static String indexFileName(String name) {
        return name + ".parts.txt";
    }

    /** Part {@code index} (1-based) of a split base. */
    public static String partFileName(String base, int index) {
        return base + "." + String.format("%03d", index);
    }

    /** True for names like "Foo.zippack.001". */
    public static boolean isPartFileName(String fileName) {
        return partIndexOf(fileName) > 0;
    }

    /** True for names like "Foo.parts.txt". */
    public static boolean isIndexFileName(String fileName) {
        return fileName != null && fileName.endsWith(".parts.txt")
                && fileName.length() > ".parts.txt".length();
    }

    /** The 1-based part number of "Foo.zippack.007", or -1. */
    public static int partIndexOf(String fileName) {
        if (fileName == null) return -1;
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot + 4 != fileName.length()) return -1;
        String tail = fileName.substring(dot + 1);
        for (int i = 0; i < tail.length(); i++) {
            if (!Character.isDigit(tail.charAt(i))) return -1;
        }
        if (!fileName.substring(0, dot).endsWith(".zippack")) return -1;
        try {
            return Integer.parseInt(tail);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "Foo.zippack.007" -> "Foo"; "Foo.parts.txt" -> "Foo". */
    public static String nameOf(String fileName) {
        if (isIndexFileName(fileName)) {
            return fileName.substring(0, fileName.length() - ".parts.txt".length());
        }
        int idx = partIndexOf(fileName);
        if (idx > 0) {
            String base = fileName.substring(0, fileName.lastIndexOf('.'));
            return base.substring(0, base.length() - ".zippack".length());
        }
        return null;
    }

    // ------------------------------------------------------------------
    // The index
    // ------------------------------------------------------------------

    public static final class PartInfo {
        public final String name;
        public final long size;
        public final String sha256;

        public PartInfo(String name, long size, String sha256) {
            this.name = name;
            this.size = size;
            this.sha256 = sha256;
        }
    }

    /** The contents of the .parts.txt index file. */
    public static final class Index {
        public String name = "";       // the pack's plain name ("Foo")
        public String base = "";       // "Foo.zippack"
        public long totalBytes;        // the whole pack, all parts together
        public final List<PartInfo> parts = new ArrayList<>();

        public String toText() {
            StringBuilder b = new StringBuilder();
            b.append("Pack by CJVFX split pack\n");
            b.append("name: ").append(name).append('\n');
            b.append("base: ").append(base).append('\n');
            b.append("total: ").append(totalBytes).append('\n');
            for (PartInfo p : parts) {
                b.append("part: ").append(p.name).append(' ')
                        .append(p.size).append(' ').append(p.sha256).append('\n');
            }
            return b.toString();
        }

        public static Index parse(String text) {
            if (text == null) return null;
            Index idx = new Index();
            boolean header = false;
            for (String line : text.split("\n")) {
                line = line.trim();
                if (line.equals("Pack by CJVFX split pack")) {
                    header = true;
                } else if (line.startsWith("name: ")) {
                    idx.name = line.substring(6).trim();
                } else if (line.startsWith("base: ")) {
                    idx.base = line.substring(6).trim();
                } else if (line.startsWith("total: ")) {
                    idx.totalBytes = parseLong(line.substring(7).trim(), 0);
                } else if (line.startsWith("part: ")) {
                    String[] tok = line.substring(6).trim().split(" ");
                    if (tok.length == 3) {
                        idx.parts.add(new PartInfo(tok[0],
                                parseLong(tok[1], -1), tok[2]));
                    }
                }
            }
            if (!header || idx.parts.isEmpty() || idx.base.isEmpty()) return null;
            // The index can come from anyone: part names must be
            // exactly this pack's parts, in order, with real sizes
            // and fingerprints — never paths out of the folder.
            if (!idx.base.equals(splitBase(idx.name))) return null;
            long sum = 0;
            for (int i = 0; i < idx.parts.size(); i++) {
                PartInfo part = idx.parts.get(i);
                if (!part.name.equals(partFileName(idx.base, i + 1))
                        || part.size < 0 || !isSha256(part.sha256)) {
                    return null;
                }
                sum += part.size;
            }
            if (idx.totalBytes != sum) return null;
            return idx;
        }

        private static boolean isSha256(String s) {
            if (s == null || s.length() != 64) return false;
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
            }
            return true;
        }

        private static long parseLong(String s, long fallback) {
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }

    // ------------------------------------------------------------------
    // Writing: one stream in, part files out
    // ------------------------------------------------------------------

    /** Opens the stream for one part file, by name. */
    public interface PartFactory {
        OutputStream open(String partName) throws IOException;
    }

    /** Opens one part file for reading, by name. */
    public interface PartOpener {
        InputStream open(String partName) throws IOException;

        boolean exists(String partName);
    }

    /**
     * An OutputStream that cuts the byte stream into parts of at
     * most {@code partSize} bytes. Hashes and sizes are collected
     * as the bytes go past; after {@link #close()}, {@link
     * #toIndex(String)} describes exactly what was written.
     */
    public static final class SplitOutputStream extends OutputStream {
        private final PartFactory factory;
        private final String base;
        private final long partSize;
        private final List<PartInfo> done = new ArrayList<>();
        private OutputStream current;
        private MessageDigest digest;
        private long currentSize;
        private int currentIndex;
        private long total;
        private boolean closed;

        public SplitOutputStream(PartFactory factory, String base, long partSize)
                throws IOException {
            if (partSize <= 0) throw new IllegalArgumentException("part size");
            this.factory = factory;
            this.base = base;
            this.partSize = partSize;
            openNext();
        }

        private void openNext() throws IOException {
            currentIndex++;
            current = factory.open(partFileName(base, currentIndex));
            digest = newSha256();
            currentSize = 0;
        }

        private void closeCurrent() throws IOException {
            if (current == null) return;
            current.close();
            current = null;
            done.add(new PartInfo(partFileName(base, currentIndex),
                    currentSize, toHex(digest.digest())));
        }

        @Override
        public void write(int b) throws IOException {
            if (currentSize == partSize) {
                closeCurrent();
                openNext();
            }
            current.write(b);
            digest.update((byte) b);
            currentSize++;
            total++;
        }

        @Override
        public void write(byte[] buf, int off, int len) throws IOException {
            int remaining = len;
            int pos = off;
            while (remaining > 0) {
                if (currentSize == partSize) {
                    closeCurrent();
                    openNext();
                }
                int n = (int) Math.min(remaining, partSize - currentSize);
                current.write(buf, pos, n);
                digest.update(buf, pos, n);
                currentSize += n;
                total += n;
                pos += n;
                remaining -= n;
            }
        }

        @Override
        public void flush() throws IOException {
            if (current != null) current.flush();
        }

        @Override
        public void close() throws IOException {
            if (closed) return;
            closed = true;
            closeCurrent();
        }

        /** The index of what was written; call after close(). */
        public Index toIndex(String name) {
            Index idx = new Index();
            idx.name = name;
            idx.base = base;
            idx.totalBytes = total;
            idx.parts.addAll(done);
            return idx;
        }

        /** Names of the parts written so far, in order. */
        public List<String> partNames() {
            List<String> out = new ArrayList<>();
            for (PartInfo p : done) out.add(p.name);
            if (current != null) out.add(partFileName(base, currentIndex));
            return out;
        }
    }

    // ------------------------------------------------------------------
    // Reading: the parts as one stream, and checking them first
    // ------------------------------------------------------------------

    /** One stream over all the parts, in order. */
    public static InputStream join(Index index, PartOpener opener) throws IOException {
        Vector<InputStream> streams = new Vector<>();
        try {
            for (PartInfo p : index.parts) {
                streams.add(opener.open(p.name));
            }
        } catch (IOException e) {
            for (InputStream s : streams) {
                try { s.close(); } catch (IOException ignored) { }
            }
            throw e;
        }
        return new SequenceInputStream(Collections.enumeration(streams));
    }

    /**
     * Checks every part against the index BEFORE anything is
     * restored: present, the right size, and matching its SHA-256.
     * Returns plain-word problems, one per bad part ("Foo.zippack.002
     * is missing", "Foo.zippack.003 does not match its check");
     * an empty list means every part is here and whole. The
     * listener hears about each part as it is checked, so the
     * check itself can show progress.
     */
    public static List<String> checkParts(Index index, PartOpener opener,
                                          Packer.Listener listener) throws IOException {
        List<String> problems = new ArrayList<>();
        byte[] buf = new byte[64 * 1024];
        int total = index.parts.size();
        int i = 0;
        for (PartInfo p : index.parts) {
            i++;
            if (listener != null) listener.onFileStart(p.name, i, total);
            if (!opener.exists(p.name)) {
                problems.add(p.name + " is missing");
                if (listener != null) listener.onFileDone(p.name);
                continue;
            }
            MessageDigest sha = newSha256();
            long count = 0;
            try (InputStream in = opener.open(p.name)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    sha.update(buf, 0, n);
                    count += n;
                    if (listener != null) {
                        listener.onFileProgress(p.name, count, p.size);
                    }
                }
            } catch (IOException e) {
                problems.add(p.name + " could not be opened");
                if (listener != null) listener.onFileDone(p.name);
                continue;
            }
            if (count != p.size || !toHex(sha.digest()).equals(p.sha256)) {
                problems.add(p.name + " does not match its check");
            }
            if (listener != null) listener.onFileDone(p.name);
        }
        return problems;
    }

    /** SHA-256 (lowercase hex) of everything a stream holds. */
    public static String sha256Hex(InputStream in) throws IOException {
        MessageDigest sha = newSha256();
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) sha.update(buf, 0, n);
        return toHex(sha.digest());
    }

    // ------------------------------------------------------------------
    // Plain-file parts (the desktop proof, and path folders on Android)
    // ------------------------------------------------------------------

    public static final class FilePartFactory implements PartFactory {
        private final File dir;

        public FilePartFactory(File dir) {
            this.dir = dir;
        }

        @Override
        public OutputStream open(String partName) throws IOException {
            if (!dir.exists()) dir.mkdirs();
            return new FileOutputStream(new File(dir, partName));
        }
    }

    public static final class FilePartOpener implements PartOpener {
        private final File dir;

        public FilePartOpener(File dir) {
            this.dir = dir;
        }

        @Override
        public InputStream open(String partName) throws IOException {
            return new FileInputStream(new File(dir, partName));
        }

        @Override
        public boolean exists(String partName) {
            return new File(dir, partName).isFile();
        }
    }

    /** Reads an index file; null when it is missing or unreadable. */
    public static Index readIndex(File indexFile) {
        try (InputStream in = new FileInputStream(indexFile)) {
            StringBuilder b = new StringBuilder();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                b.append(new String(buf, 0, n, StandardCharsets.UTF_8));
            }
            return Index.parse(b.toString());
        } catch (IOException e) {
            return null;
        }
    }

    /** Writes an index file next to its parts. */
    public static void writeIndex(File indexFile, Index index) throws IOException {
        File parent = indexFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(indexFile)) {
            out.write(index.toText().getBytes(StandardCharsets.UTF_8));
        }
    }

    /**
     * All the part files of one split pack inside a folder,
     * found from any one of them (a part, or the index file):
     * ordered by part number. Empty when the folder does not
     * hold them (any more).
     */
    public static List<File> findPartFiles(File anySibling) {
        List<File> out = new ArrayList<>();
        if (anySibling == null) return out;
        String name = nameOf(anySibling.getName());
        if (name == null) return out;
        File dir = anySibling.getParentFile();
        if (dir == null) return out;
        String base = splitBase(name);
        for (int i = 1; ; i++) {
            File part = new File(dir, partFileName(base, i));
            if (!part.isFile()) break;
            out.add(part);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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
