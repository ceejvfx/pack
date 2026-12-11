import com.cjd.ziijhaypack.FilePackSink;
import com.cjd.ziijhaypack.FilePackSource;
import com.cjd.ziijhaypack.PackManifest;
import com.cjd.ziijhaypack.Packer;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Desktop proof for the Pack by CJVFX core:
 *   pack a fake game folder -> check the pack -> restore it ->
 *   every restored file must be SHA-256 identical to the original,
 *   the manifest must be present and correct, and the file full of
 *   random bytes (already compressed, like real game data) must have
 *   been STORED, not squeezed.
 */
public class TestMain {

    private static int failures = 0;

    private static void check(boolean cond, String label) {
        System.out.println((cond ? "  OK   " : "  FAIL ") + label);
        if (!cond) failures++;
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        File base = new File(args[0]);
        File gameDir = new File(base, "originals/game");
        File packFile = new File(base, "test.pack.zip");
        File restoreDir = new File(base, "restored");
        deleteRec(restoreDir);
        if (packFile.exists()) packFile.delete();

        Packer packer = new Packer();
        Packer.Listener log = new Packer.Listener() {
            @Override public void onPhase(int phase) {
                String name = switch (phase) {
                    case Packer.PHASE_READ -> "READ";
                    case Packer.PHASE_WRITE -> "WRITE";
                    case Packer.PHASE_CHECK -> "CHECK";
                    default -> "RESTORE";
                };
                System.out.println("-- phase: " + name);
            }
            @Override public void onFileStart(String path, int index, int total) {
                System.out.println("[" + index + "/" + total + "] " + path);
            }
            @Override public void onFileProgress(String path, long done, long total) { }
            @Override public void onFileDone(String path) { }
        };

        // ---- Pack -------------------------------------------------
        System.out.println("### Pack");
        FilePackSource source = new FilePackSource(gameDir);
        PackManifest manifest = packer.analyze(source, PackManifest.KIND_OBB,
                "com.test.game", "com.test.game", log);
        Packer.PackResult packResult;
        try (FileOutputStream out = new FileOutputStream(packFile)) {
            packResult = packer.pack(source, manifest, out, log);
        }
        System.out.println("Files packed   : " + packResult.fileCount
                + " (deflated " + packResult.deflatedCount
                + ", stored " + packResult.storedCount + ")");
        System.out.println("Original total : " + packResult.totalOriginalBytes + " bytes");
        System.out.println("Packed entries : " + packResult.totalPackedBytes + " bytes");
        System.out.println("Archive file   : " + packFile.length() + " bytes");
        System.out.println("Saved          : " + packResult.savedPercent() + "%");
        check(packFile.isFile() && packFile.length() > 0, "pack file exists and is not empty");
        check(packResult.savedPercent() > 20, "the pack is meaningfully smaller overall");

        // ---- Manifest inside the pack ------------------------------
        System.out.println("### Manifest");
        Packer.ArchiveOpener opener = () -> new FileInputStream(packFile);
        PackManifest readBack = packer.readManifest(opener);
        check(readBack != null, "manifest can be read back from the pack");
        if (readBack != null) {
            check("obb".equals(readBack.kind), "kind is obb");
            check("com.test.game".equals(readBack.packageName), "package name recorded");
            check(readBack.fileCount() == manifest.fileCount(), "file count matches");
            boolean hashesOk = true;
            for (PackManifest.FileRec rec : readBack.files) {
                if (rec.directory) continue;
                File orig = new File(gameDir, rec.path.replace('/', File.separatorChar));
                if (!sha256(orig).equals(rec.sha256)) {
                    hashesOk = false;
                    System.out.println("    hash mismatch in manifest for " + rec.path);
                }
            }
            check(hashesOk, "every manifest hash matches the original file");
            PackManifest.FileRec obb = readBack.find("main.obb");
            check(obb != null && PackManifest.METHOD_STORED.equals(obb.method),
                    "main.obb (random bytes) was STORED, not squeezed");
            PackManifest.FileRec text = readBack.find("data/text_big.txt");
            check(text != null && PackManifest.METHOD_DEFLATED.equals(text.method),
                    "data/text_big.txt (repetitive text) was DEFLATED");
        }

        // The real zip entries must agree with the manifest.
        try (ZipFile zip = new ZipFile(packFile)) {
            ZipEntry obbEntry = zip.getEntry("main.obb");
            check(obbEntry != null && obbEntry.getMethod() == ZipEntry.STORED,
                    "zip entry main.obb really is STORED");
            ZipEntry textEntry = zip.getEntry("data/text_big.txt");
            check(textEntry != null && textEntry.getMethod() == ZipEntry.DEFLATED,
                    "zip entry data/text_big.txt really is DEFLATED");
            check(zip.getEntry(PackManifest.ENTRY_NAME) != null, "manifest entry is in the zip");
            int entries = 0;
            Enumeration<? extends ZipEntry> e = zip.entries();
            while (e.hasMoreElements()) { e.nextElement(); entries++; }
            System.out.println("Zip entries    : " + entries);
        }

        // ---- Verify -------------------------------------------------
        System.out.println("### Verify");
        Packer.CheckResult checkResult = packer.verify(opener, log);
        check(checkResult.ok, "verify passes (" + checkResult.problems + ")");
        check(checkResult.checkedFiles == manifest.fileCount(),
                "verify checked every file");

        // ---- Restore -------------------------------------------------
        System.out.println("### Restore");
        Packer.RestoreResult restore = packer.restore(opener, readBack,
                new FilePackSink(restoreDir), new HashSet<>(), log);
        check(restore.success(), "restore reports success (" + restore.failures.size()
                + " failures)");
        check(restore.restoredCount == manifest.fileCount(), "every file restored");

        boolean identical = true;
        for (PackManifest.FileRec rec : manifest.files) {
            File restored = new File(restoreDir, rec.path.replace('/', File.separatorChar));
            if (rec.directory) {
                if (!restored.isDirectory()) {
                    identical = false;
                    System.out.println("    missing folder after restore: " + rec.path);
                }
                continue;
            }
            File orig = new File(gameDir, rec.path.replace('/', File.separatorChar));
            if (!restored.isFile() || !sha256(orig).equals(sha256(restored))) {
                identical = false;
                System.out.println("    restored file differs: " + rec.path);
            }
        }
        check(identical, "every restored file is SHA-256 identical to the original");
        check(new File(restoreDir, "data/empty_dir").isDirectory(),
                "the empty folder survived the round trip");

        // ---- Restore onto a file that is already there --------------
        System.out.println("### Restore when a file is already there");
        byte[] olderBytes = "an older, different config".getBytes(StandardCharsets.UTF_8);
        File packConfig = new File(gameDir, "data/config.xml");

        // (a) "Replace all": the copy in place is overwritten by
        // the pack's copy, and ends up SHA-256 identical to it.
        File replaceDir = new File(base, "restored-replace");
        deleteRec(replaceDir);
        File diffA = new File(replaceDir, "data/config.xml");
        writeBytes(diffA, olderBytes);
        check(!sha256(diffA).equals(sha256(packConfig)),
                "setup: the file in place really differs from the pack's");
        Packer.RestoreResult repA = packer.restore(opener, readBack,
                new FilePackSink(replaceDir), new HashSet<>(), log,
                Packer.CONFLICT_REPLACE);
        check(repA.success(), "replace: restore reports success");
        check(repA.conflictSkipped.isEmpty(), "replace: nothing is skipped");
        check(repA.restoredCount == manifest.fileCount(),
                "replace: every file was restored");
        check(sha256(diffA).equals(sha256(packConfig)),
                "replace: the differing file now matches the pack (SHA-256)");

        // (b) "Skip all": the copy in place is left exactly as it
        // was, the skip is recorded by name, and the restore
        // still counts as a success — a skip is not a failure,
        // and the skipped file was NOT verified.
        File skipDir = new File(base, "restored-skip");
        deleteRec(skipDir);
        File diffB = new File(skipDir, "data/config.xml");
        writeBytes(diffB, olderBytes);
        String diffBSha = sha256(diffB);
        Packer.RestoreResult repB = packer.restore(opener, readBack,
                new FilePackSink(skipDir), new HashSet<>(), log,
                Packer.CONFLICT_SKIP);
        check(repB.success(), "skip: restore still reports success");
        check(repB.conflictSkipped.equals(List.of("data/config.xml")),
                "skip: the skipped file is recorded by name " + repB.conflictSkipped);
        check(repB.restoredCount == manifest.fileCount() - 1,
                "skip: every other file was restored");
        check(sha256(diffB).equals(diffBSha) && !diffBSha.equals(sha256(packConfig)),
                "skip: the differing file is untouched");

        // (c) "Ask me": the listener is asked per conflicting
        // file, and its answer rules that file only.
        File askDir = new File(base, "restored-ask");
        deleteRec(askDir);
        File diffC = new File(askDir, "data/config.xml");
        File diffReadme = new File(askDir, "readme.txt");
        writeBytes(diffC, olderBytes);
        writeBytes(diffReadme, olderBytes);
        List<String> asked = new ArrayList<>();
        Packer.Listener decider = new Packer.Listener() {
            @Override public void onPhase(int phase) { }
            @Override public void onFileStart(String path, int index, int total) { }
            @Override public void onFileProgress(String path, long done, long total) { }
            @Override public void onFileDone(String path) { }
            @Override public int onConflict(String relPath) {
                asked.add(relPath);
                return "data/config.xml".equals(relPath)
                        ? Packer.CONFLICT_SKIP : Packer.CONFLICT_REPLACE;
            }
        };
        Packer.RestoreResult repC = packer.restore(opener, readBack,
                new FilePackSink(askDir), new HashSet<>(), decider,
                Packer.CONFLICT_ASK);
        check(repC.success(), "ask: restore reports success");
        check(asked.size() == 2 && asked.contains("data/config.xml")
                        && asked.contains("readme.txt"),
                "ask: the listener was asked about exactly the 2 files in place " + asked);
        check(repC.conflictSkipped.equals(List.of("data/config.xml")),
                "ask: only the file answered 'skip' was skipped");
        check(sha256(diffC).equals(diffBSha),
                "ask: the skipped file is untouched");
        check(sha256(diffReadme).equals(sha256(new File(gameDir, "readme.txt"))),
                "ask: the file answered 'replace' now matches the pack (SHA-256)");

        System.out.println();
        System.out.println(failures == 0 ? "TEST RESULT: PASS" : "TEST RESULT: FAIL ("
                + failures + " checks failed)");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void deleteRec(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        f.delete();
    }

    private static void writeBytes(File f, byte[] bytes) throws Exception {
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
        }
    }
}
