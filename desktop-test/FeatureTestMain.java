import com.cjd.ziijhaypack.FilePackSink;
import com.cjd.ziijhaypack.FilePackSource;
import com.cjd.ziijhaypack.PackManifest;
import com.cjd.ziijhaypack.Packer;
import com.cjd.ziijhaypack.SplitPack;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

/**
 * Desktop proof for the seven added features, at the level the
 * engine can prove on its own:
 *   1. version-guard data: a manifest carrying the pack name and
 *      the game's version survives the JSON round trip, and an
 *      old pack (without them) still reads with plain defaults.
 *   2. verify-only: a tampered pack is caught by Packer.verify —
 *      the exact call the "Check a pack" job runs — and checking
 *      writes nothing anywhere.
 *   3. backup before restore: the service's composition — pack
 *      the destination as it stands, check it, then restore —
 *      leaves a backup that itself restores the old files.
 *   4. split packs: a pack written through SplitOutputStream
 *      restores byte-identical from the joined parts; a missing
 *      part and a damaged part are both named by the pre-check.
 *   5. batch: a queue of games packed one after another, where
 *      the middle game fails and the queue still finishes.
 *   6. fast style: with fast mode on, every file is STORED, even
 *      one that squeezes to almost nothing in the normal style.
 *
 * Usage: java FeatureTestMain <work-dir>
 */
public class FeatureTestMain {

    private static int checks = 0;

    public static void main(String[] args) throws Exception {
        File work = new File(args[0]);
        deleteTree(work);
        work.mkdirs();

        testVersionRoundTrip();
        testVerifyOnlyCatchesTamper(new File(work, "verify"));
        testBackupBeforeRestore(new File(work, "backup"));
        testSplitPack(new File(work, "split"));
        testBatchQueue(new File(work, "batch"));
        testFastMode(new File(work, "fast"));

        System.out.println("FEATURE PROOF: ALL " + checks + " CHECKS PASSED");
    }

    // ------------------------------------------------------------------
    // 1. Version guard data + pack name, through the manifest JSON
    // ------------------------------------------------------------------

    private static void testVersionRoundTrip() {
        PackManifest m = new PackManifest();
        m.kind = PackManifest.KIND_OBB;
        m.packageName = "com.example.game";
        m.sourceName = "Example Game";
        m.packName = "Example Game — 2.4.1";
        m.gameVersionName = "2.4.1";
        m.gameVersionCode = 241;
        m.files.add(new PackManifest.FileRec("main.obb", false));

        PackManifest back = PackManifest.fromJson(m.toJson());
        check("Example Game — 2.4.1".equals(back.packName),
                "pack name survives the round trip");
        check("2.4.1".equals(back.gameVersionName) && back.gameVersionCode == 241,
                "game version survives the round trip");
        check("Example Game — 2.4.1".equals(back.displayName()),
                "displayName prefers the pack name");

        // A pack made before these fields existed: no packName,
        // no gameVersion keys at all.
        String oldJson = "{\"app\":\"Pack by CJVFX\",\"version\":1,\"created\":1,"
                + "\"kind\":\"obb\",\"package\":\"com.example.game\","
                + "\"sourceName\":\"Example Game\",\"files\":[]}";
        PackManifest old = PackManifest.fromJson(oldJson);
        check(old.packName.isEmpty() && old.gameVersionName.isEmpty()
                        && old.gameVersionCode == -1,
                "old packs read with empty name/version defaults");
        check("Example Game".equals(old.displayName()),
                "old packs fall back to the source name");
        System.out.println("version guard data: OK");
    }

    // ------------------------------------------------------------------
    // 2. Verify-only catches a tampered file, and writes nothing
    // ------------------------------------------------------------------

    private static void testVerifyOnlyCatchesTamper(File dir) throws Exception {
        File src = new File(dir, "src");
        // The marker, followed by noise that cannot be squeezed:
        // the file is STORED, so its bytes sit plainly in the
        // archive where the test can flip one.
        byte[] markerBytes = "TAMPER-TARGET-".getBytes(StandardCharsets.UTF_8);
        byte[] noise = randomBytes(8192, 42);
        byte[] content = new byte[markerBytes.length + noise.length];
        System.arraycopy(markerBytes, 0, content, 0, markerBytes.length);
        System.arraycopy(noise, 0, content, markerBytes.length, noise.length);
        write(new File(src, "data.bin"), content);
        write(new File(src, "notes.txt"), "hello".repeat(100)
                .getBytes(StandardCharsets.UTF_8));

        Packer packer = new Packer();
        PackManifest manifest = packer.analyze(new FilePackSource(src),
                PackManifest.KIND_FOLDER, "", "src", null);
        // The marker file must be STORED so its bytes sit plainly
        // in the archive, ready to be flipped.
        for (PackManifest.FileRec f : manifest.files) {
            if (f.path.equals("data.bin")) {
                check(PackManifest.METHOD_STORED.equals(f.method),
                        "the tamper target is stored as-is");
            }
        }
        File packFile = new File(dir, "pack.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(packFile)) {
            packer.pack(new FilePackSource(src), manifest, out, null);
        }
        Packer.ArchiveOpener opener = () -> new FileInputStream(packFile);

        Packer.CheckResult good = packer.verify(opener, null);
        check(good.ok && good.checkedFiles == 2, "untouched pack checks out");

        // Flip one byte of the stored file's content in the archive.
        byte[] bytes = Files.readAllBytes(packFile.toPath());
        byte[] marker = "TAMPER-TARGET".getBytes(StandardCharsets.UTF_8);
        int at = indexOf(bytes, marker);
        check(at > 0, "stored content found in the archive");
        bytes[at + 3] ^= 0xFF;
        Files.write(packFile.toPath(), bytes);

        Packer.CheckResult bad = packer.verify(opener, null);
        check(!bad.ok, "tampered pack fails the check");
        boolean named = false;
        for (String p : bad.problems) {
            if (p.startsWith("data.bin")) named = true;
        }
        check(named, "the tampered file is named: " + bad.problems);
        // Verify-only wrote nothing: the folder holds exactly the
        // source folder and the pack, nothing else.
        String[] entries = dir.list();
        check(entries != null && entries.length == 2,
                "checking created no files (found "
                        + (entries == null ? 0 : entries.length) + ")");
        System.out.println("verify-only: OK");
    }

    // ------------------------------------------------------------------
    // 3. Backup before restore, composed the way the service does it
    // ------------------------------------------------------------------

    private static void testBackupBeforeRestore(File dir) throws Exception {
        Packer packer = new Packer();
        // The game's files, version 1 — this is what the pack holds.
        File v1 = new File(dir, "v1");
        write(new File(v1, "save.dat"), "SAVE-V1".repeat(50)
                .getBytes(StandardCharsets.UTF_8));
        write(new File(v1, "level.bin"), randomBytes(5000, 7));
        PackManifest m1 = packer.analyze(new FilePackSource(v1),
                PackManifest.KIND_DATA, "com.example.game", "Game", null);
        File packFile = new File(dir, "game.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(packFile)) {
            packer.pack(new FilePackSource(v1), m1, out, null);
        }
        Packer.ArchiveOpener opener = () -> new FileInputStream(packFile);

        // The destination as it stands now: version 2 files.
        File dest = new File(dir, "dest");
        write(new File(dest, "save.dat"), "SAVE-V2".repeat(50)
                .getBytes(StandardCharsets.UTF_8));
        write(new File(dest, "level.bin"), randomBytes(9000, 9));
        write(new File(dest, "extra.txt"), "only in v2"
                .getBytes(StandardCharsets.UTF_8));

        // The backup step: pack the destination as it stands,
        // and check the backup before anything is overwritten.
        PackManifest bm = packer.analyze(new FilePackSource(dest),
                PackManifest.KIND_DATA, "com.example.game", "Game", null);
        bm.packName = "Game backup";
        File backupFile = new File(dir, "Game backup.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(backupFile)) {
            packer.pack(new FilePackSource(dest), bm, out, null);
        }
        Packer.CheckResult backupCheck = packer.verify(
                () -> new FileInputStream(backupFile), null);
        check(backupCheck.ok, "the safety backup checks out before restoring");

        // The restore itself, over the version 2 files.
        Packer.RestoreResult rr = packer.restore(opener, m1,
                new FilePackSink(dest), new HashSet<>(), null,
                Packer.CONFLICT_REPLACE);
        check(rr.failures.isEmpty() && rr.restoredCount == 2,
                "restore over the backed-up files works");
        check(sha256(new File(dest, "save.dat")).equals(
                        sha256(new File(v1, "save.dat"))),
                "destination now holds version 1 again");

        // And the backup is a real pack: restoring IT brings the
        // version 2 files back, byte for byte.
        File back = new File(dir, "back");
        back.mkdirs();
        PackManifest bmRead = packer.readManifest(
                () -> new FileInputStream(backupFile));
        Packer.RestoreResult br = packer.restore(
                () -> new FileInputStream(backupFile), bmRead,
                new FilePackSink(back), new HashSet<>(), null);
        check(br.failures.isEmpty() && br.restoredCount == 3,
                "the backup itself restores");
        check(sha256(new File(back, "save.dat")).equals(
                        sha256(new File(dest, "save.dat"))) == false,
                "backup holds v2, not the restored v1");
        check(new String(Files.readAllBytes(new File(back, "save.dat").toPath()),
                StandardCharsets.UTF_8).startsWith("SAVE-V2"),
                "backup content really is version 2");
        System.out.println("backup before restore: OK");
    }

    // ------------------------------------------------------------------
    // 4. Split packs: join restores identical; the pre-check names
    //    a missing part and a damaged part
    // ------------------------------------------------------------------

    private static void testSplitPack(File dir) throws Exception {
        File src = new File(dir, "src");
        write(new File(src, "big.bin"), randomBytes(100_000, 3));
        write(new File(src, "small.txt"), "abc".repeat(500)
                .getBytes(StandardCharsets.UTF_8));

        Packer packer = new Packer();
        PackManifest manifest = packer.analyze(new FilePackSource(src),
                PackManifest.KIND_FOLDER, "", "Split Game", null);
        manifest.packName = "Split Game";

        File partsDir = new File(dir, "parts");
        partsDir.mkdirs();
        SplitPack.SplitOutputStream splitOut = new SplitPack.SplitOutputStream(
                new SplitPack.FilePartFactory(partsDir),
                SplitPack.splitBase("Split_Game"), 16 * 1024);
        packer.pack(new FilePackSource(src), manifest, splitOut, null);
        splitOut.close();
        SplitPack.Index index = splitOut.toIndex("Split_Game");
        check(index.parts.size() >= 4,
                "the pack was cut into several parts (" + index.parts.size() + ")");
        SplitPack.writeIndex(new File(partsDir,
                SplitPack.indexFileName("Split_Game")), index);

        SplitPack.Index readBack = SplitPack.readIndex(new File(partsDir,
                SplitPack.indexFileName("Split_Game")));
        check(readBack != null && readBack.parts.size() == index.parts.size()
                        && readBack.totalBytes == index.totalBytes,
                "the parts index reads back");

        SplitPack.PartOpener parts = new SplitPack.FilePartOpener(partsDir);
        List<String> problems = SplitPack.checkParts(readBack, parts, null);
        check(problems.isEmpty(), "all parts check out: " + problems);

        // Restore from the joined parts: byte-identical.
        File dest = new File(dir, "dest");
        dest.mkdirs();
        Packer.ArchiveOpener joined = () -> SplitPack.join(readBack, parts);
        PackManifest m2 = packer.readManifest(joined);
        check(m2 != null && "Split Game".equals(m2.packName),
                "the manifest is reachable from the first part");
        Packer.RestoreResult rr = packer.restore(joined, m2,
                new FilePackSink(dest), new HashSet<>(), null);
        check(rr.failures.isEmpty() && rr.restoredCount == 2,
                "split pack restores");
        check(sha256(new File(dest, "big.bin")).equals(
                        sha256(new File(src, "big.bin"))),
                "joined restore is byte-identical");

        // A missing part is named by the pre-check.
        File part2 = new File(partsDir, index.parts.get(1).name);
        File part2Away = new File(dir, "part2.away");
        Files.move(part2.toPath(), part2Away.toPath());
        List<String> missingProblems = SplitPack.checkParts(readBack, parts, null);
        check(missingProblems.size() == 1
                        && missingProblems.get(0).contains(index.parts.get(1).name)
                        && missingProblems.get(0).contains("missing"),
                "missing part is named: " + missingProblems);
        Files.move(part2Away.toPath(), part2.toPath());

        // A damaged part is named too.
        byte[] partBytes = Files.readAllBytes(part2.toPath());
        partBytes[10] ^= 0xFF;
        Files.write(part2.toPath(), partBytes);
        List<String> damagedProblems = SplitPack.checkParts(readBack, parts, null);
        check(damagedProblems.size() == 1
                        && damagedProblems.get(0).contains(index.parts.get(1).name),
                "damaged part is named: " + damagedProblems);
        System.out.println("split packs: OK");
    }

    // ------------------------------------------------------------------
    // 5. Batch: three games in a queue; the middle one fails and
    //    the queue still finishes (the service's per-game outcome
    //    composition, at engine level)
    // ------------------------------------------------------------------

    private static void testBatchQueue(File dir) throws Exception {
        File g1 = new File(dir, "g1");
        write(new File(g1, "a.bin"), randomBytes(3000, 1));
        File g2 = new File(dir, "g2");
        write(new File(g2, "b.bin"), randomBytes(3000, 2));
        // A file with the manifest's own name makes analyze()
        // refuse the game — the batch's failure case.
        write(new File(g2, PackManifest.ENTRY_NAME), "{}"
                .getBytes(StandardCharsets.UTF_8));
        File g3 = new File(dir, "g3");
        write(new File(g3, "c.bin"), randomBytes(3000, 3));

        File outDir = new File(dir, "packs");
        outDir.mkdirs();
        List<String> summary = new ArrayList<>();
        int done = 0;
        for (File game : new File[]{g1, g2, g3}) {
            try {
                Packer packer = new Packer();
                PackManifest m = packer.analyze(new FilePackSource(game),
                        PackManifest.KIND_FOLDER, "", game.getName(), null);
                File packFile = new File(outDir, game.getName() + ".ziijhaypack.zip");
                try (OutputStream out = new FileOutputStream(packFile)) {
                    packer.pack(new FilePackSource(game), m, out, null);
                }
                Packer.CheckResult check = packer.verify(
                        () -> new FileInputStream(packFile), null);
                if (!check.ok) throw new IOException("check failed");
                summary.add(game.getName() + " — packed");
                done++;
            } catch (Exception e) {
                summary.add(game.getName() + " — could not be packed: "
                        + e.getMessage());
            }
        }
        check(summary.size() == 3, "every game got a summary line");
        check(done == 2, "two of three games packed");
        check(summary.get(0).contains("packed") && summary.get(2).contains("packed"),
                "the games around the failure still packed");
        check(summary.get(1).contains("could not be packed"),
                "the failed game is reported, not hidden");
        System.out.println("batch queue: OK");
    }

    // ------------------------------------------------------------------
    // 6. Fast style stores everything
    // ------------------------------------------------------------------

    private static void testFastMode(File dir) throws Exception {
        File src = new File(dir, "src");
        // Text that squeezes to almost nothing in the normal style.
        write(new File(src, "text.txt"), "the same words ".repeat(4000)
                .getBytes(StandardCharsets.UTF_8));
        write(new File(src, "rand.bin"), randomBytes(4000, 5));

        Packer normal = new Packer();
        PackManifest nm = normal.analyze(new FilePackSource(src),
                PackManifest.KIND_FOLDER, "", "src", null);
        boolean normalSqueezed = false;
        for (PackManifest.FileRec f : nm.files) {
            if (f.path.equals("text.txt")
                    && PackManifest.METHOD_DEFLATED.equals(f.method)) {
                normalSqueezed = true;
            }
        }
        check(normalSqueezed, "normal style squeezes the text file");

        Packer fast = new Packer();
        fast.setFastMode(true);
        PackManifest fm = fast.analyze(new FilePackSource(src),
                PackManifest.KIND_FOLDER, "", "src", null);
        for (PackManifest.FileRec f : fm.files) {
            check(PackManifest.METHOD_STORED.equals(f.method),
                    "fast style stores " + f.path + " as-is");
        }
        File packFile = new File(dir, "fast.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(packFile)) {
            fast.pack(new FilePackSource(src), fm, out, null);
        }
        Packer.CheckResult check = fast.verify(
                () -> new FileInputStream(packFile), null);
        check(check.ok, "a fast pack still checks out");
        System.out.println("fast style: OK");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("FAILED: " + what);
    }

    private static void write(File file, byte[] bytes) throws IOException {
        file.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
    }

    private static byte[] randomBytes(int n, int seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static String sha256(File file) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) sha.update(buf, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) deleteTree(c);
        }
        f.delete();
    }
}
