package com.cjd.ziijhaypack;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Desktop proof for the two new things in this build:
 *
 *   1. Extract mode (ForeignZip): a ZIP made with a plain
 *      ZipOutputStream — NOT by this app — is catalogued two
 *      ways (central directory + streaming) with identical
 *      results, listed grouped by folder (ZipGroups), and
 *      extracted to a plain folder with every file SHA-256
 *      identical; the same ZIP is then extracted through the
 *      privileged backend (fake-su RootBackend + PrivPackSink,
 *      the exact path root/Shizuku game folders use on a phone)
 *      with identical results. A ZIP with one damaged file must
 *      stop at that file, keep the earlier files, and never
 *      write the later ones.
 *
 *   2. Packing a game that has files in obb AND data
 *      (CombinedSource + SplitSink): one pack whose paths carry
 *      their half ("obb/<pkg>/…" / "data/<pkg>/…"), restored
 *      into both roots with every file SHA-256 identical.
 */
public class ExtractTestMain {

    private static int failures = 0;

    private static void check(boolean cond, String label) {
        System.out.println((cond ? "  OK   " : "  FAIL ") + label);
        if (!cond) failures++;
    }

    private static String sha256(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest(bytes)) sb.append(String.format("%02x", b));
        return sb.toString();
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

    private static byte[] randomBytes(int n, long seed) {
        byte[] b = new byte[n];
        new Random(seed).nextBytes(b);
        return b;
    }

    private static byte[] textBytes(String text, int repeats) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        for (int i = 0; i < repeats; i++) {
            byte[] t = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            bos.write(t, 0, t.length);
        }
        return bos.toByteArray();
    }

    private static void addEntry(ZipOutputStream zos, String name, byte[] data,
                                 boolean stored) throws Exception {
        ZipEntry e = new ZipEntry(name);
        if (stored) {
            CRC32 crc = new CRC32();
            crc.update(data);
            e.setMethod(ZipEntry.STORED);
            e.setSize(data.length);
            e.setCompressedSize(data.length);
            e.setCrc(crc.getValue());
        } else {
            e.setMethod(ZipEntry.DEFLATED);
        }
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }

    public static void main(String[] args) throws Exception {
        File work = new File(args[0]);
        String classPath = args[1];
        deleteTree(work);
        work.mkdirs();

        // ---------------------------------------------------------
        // A foreign ZIP, built with a plain ZipOutputStream.
        // ---------------------------------------------------------
        Map<String, byte[]> originals = new LinkedHashMap<>();
        originals.put("readme.txt", textBytes("hello from someone else\n", 40));
        originals.put("game data/main.obb", randomBytes(300_000, 101));
        originals.put("game data/patch (1).obb", randomBytes(50_000, 102));
        originals.put("game data/files/save.dat", textBytes("save-data-", 5000));
        originals.put("big/blob.bin", randomBytes(400_000, 103));

        File zipFile = new File(work, "friend-share.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            addEntry(zos, "readme.txt", originals.get("readme.txt"), false);
            addEntry(zos, "game data/main.obb", originals.get("game data/main.obb"), true);
            addEntry(zos, "game data/patch (1).obb",
                    originals.get("game data/patch (1).obb"), false);
            addEntry(zos, "game data/files/save.dat",
                    originals.get("game data/files/save.dat"), false);
            zos.putNextEntry(new ZipEntry("empty folder/"));
            zos.closeEntry();
            addEntry(zos, "big/blob.bin", originals.get("big/blob.bin"), false);
        }

        System.out.println("### Catalog: central directory vs streaming");
        List<ForeignZip.Entry> byChannel;
        try (FileChannel ch = new FileInputStream(zipFile).getChannel()) {
            byChannel = ForeignZip.readCatalog(ch);
        }
        List<ForeignZip.Entry> byStream;
        try (InputStream in = new FileInputStream(zipFile)) {
            byStream = ForeignZip.readCatalog(in);
        }
        check(byChannel.size() == 6, "central directory lists 6 entries (5 files + 1 folder)");
        check(byStream.size() == byChannel.size(), "streaming lists the same number of entries");
        boolean catalogsAgree = byChannel.size() == byStream.size();
        if (catalogsAgree) {
            Map<String, ForeignZip.Entry> streamByName = new HashMap<>();
            for (ForeignZip.Entry e : byStream) streamByName.put(e.name, e);
            for (ForeignZip.Entry e : byChannel) {
                ForeignZip.Entry s = streamByName.get(e.name);
                if (s == null || s.size != e.size || s.crc != e.crc
                        || s.directory != e.directory) {
                    catalogsAgree = false;
                }
            }
        }
        check(catalogsAgree, "both catalogs agree on every name, size and CRC32");
        long wantTotal = 0;
        for (byte[] b : originals.values()) wantTotal += b.length;
        check(ForeignZip.totalBytes(byChannel) == wantTotal,
                "catalog total matches the true uncompressed size");
        check(ForeignZip.fileCount(byChannel) == 5, "catalog counts 5 files");

        System.out.println("### Grouped list (ZipGroups)");
        List<ZipGroups.Item> items = new ArrayList<>();
        for (ForeignZip.Entry e : byChannel) {
            if (!e.directory) items.add(new ZipGroups.Item(e.name, Math.max(e.size, 0)));
        }
        ZipGroups.Model model = ZipGroups.build(items);
        check(model.fileCount == 5, "grouped list counts 5 files");
        check(model.folders.size() == 4,
                "grouped list has 4 groups (3 folders + top level)");
        check(model.folders.get(model.folders.size() - 1).path.isEmpty(),
                "top-level files group comes last");
        check("big/blob.bin".equals(model.biggestName), "biggest file is big/blob.bin");
        check(ZipGroups.search(model, "save").size() == 1, "search finds save.dat");
        check(ZipGroups.search(model, "obb").size() == 2, "search finds both .obb files");

        System.out.println("### Extract to a plain folder");
        File outDir = new File(work, "plain-out");
        Packer.ArchiveOpener opener = () -> new FileInputStream(zipFile);
        ForeignZip.ExtractResult er = ForeignZip.extract(opener, byChannel,
                new FilePackSink(outDir), null, null);
        check(er.success(), "extract reports success (" + er.failures.size() + " failures)");
        check(er.extractedCount == 5, "5 files extracted");
        boolean allSame = true;
        for (Map.Entry<String, byte[]> o : originals.entrySet()) {
            File got = new File(outDir, o.getKey());
            if (!got.isFile() || !sha256(got).equals(sha256(o.getValue()))) allSame = false;
        }
        check(allSame, "every extracted file is SHA-256 identical");
        check(new File(outDir, "empty folder").isDirectory(), "empty folder was created");

        System.out.println("### Extract again with everything already out (resume skip)");
        Set<String> skipAll = new HashSet<>(originals.keySet());
        ForeignZip.ExtractResult er2 = ForeignZip.extract(opener, byChannel,
                new FilePackSink(outDir), skipAll, null);
        check(er2.success() && er2.skippedCount == 5 && er2.extractedCount == 0,
                "all 5 files skipped as already out and checked");

        System.out.println("### Extract onto files that are already there");
        // outDir still holds every extracted file, and the resume
        // set is empty here, so every file is a conflict.
        ForeignZip.ExtractResult erSkip = ForeignZip.extract(opener, byChannel,
                new FilePackSink(outDir), null, null, Packer.CONFLICT_SKIP);
        check(erSkip.success() && erSkip.extractedCount == 0
                        && erSkip.conflictSkipped.size() == 5,
                "skip policy: nothing rewritten, all 5 recorded as skipped ("
                        + erSkip.conflictSkipped.size() + ")");
        File victim = new File(outDir, "readme.txt");
        Files.write(victim.toPath(),
                "tampered".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        ForeignZip.ExtractResult erRep = ForeignZip.extract(opener, byChannel,
                new FilePackSink(outDir), null, null, Packer.CONFLICT_REPLACE);
        check(erRep.success() && erRep.extractedCount == 5
                        && erRep.conflictSkipped.isEmpty(),
                "replace policy: all 5 files written again");
        check(sha256(victim).equals(sha256(originals.get("readme.txt"))),
                "replace policy: the tampered file matches the ZIP again (SHA-256)");

        // ---------------------------------------------------------
        // The same ZIP through the privileged backend path.
        // ---------------------------------------------------------
        System.out.println("### Extract through the privileged backend (fake su)");
        File fakeSu = new File(work, "fakesu.sh");
        String script = "#!/bin/sh\n"
                + "if [ \"$2\" = \"id\" ]; then\n"
                + "  echo \"uid=0(root) gid=0(root) groups=0(root)\"\n"
                + "  exit 0\n"
                + "fi\n"
                + "exec java -cp '" + classPath + "' com.cjd.ziijhaypack.RootHelperMain\n";
        Files.write(fakeSu.toPath(), script.getBytes("UTF-8"));
        fakeSu.setExecutable(true);
        String[] launcher = {fakeSu.getAbsolutePath(), "-c"};
        check(RootBackend.detectRoot(launcher, 15), "detectRoot sees uid=0");
        RootBackend backend = new RootBackend("ignored.apk", launcher);
        File privOut = new File(work, "priv-out");
        ForeignZip.ExtractResult er3 = ForeignZip.extract(opener, byChannel,
                new PrivPackSink(backend, privOut.getAbsolutePath()), null, null);
        check(er3.success(), "privileged extract reports success");
        boolean privSame = true;
        for (Map.Entry<String, byte[]> o : originals.entrySet()) {
            File got = new File(privOut, o.getKey());
            if (!got.isFile() || !sha256(got).equals(sha256(o.getValue()))) privSame = false;
        }
        check(privSame, "every privileged-extracted file is SHA-256 identical");

        // ---------------------------------------------------------
        // A damaged ZIP stops at the bad file.
        // ---------------------------------------------------------
        System.out.println("### Damaged ZIP stops at the bad file");
        byte[] marker = "ZIIJHAY-MARKER-!".getBytes("UTF-8");
        byte[] badContent = new byte[2000];
        new Random(9).nextBytes(badContent);
        System.arraycopy(marker, 0, badContent, 0, marker.length);
        Map<String, byte[]> corruptOriginals = new LinkedHashMap<>();
        corruptOriginals.put("a/first.txt", textBytes("first file, fine\n", 20));
        corruptOriginals.put("b/bad.bin", badContent);
        corruptOriginals.put("c/never.txt", textBytes("never reached\n", 20));
        File corruptZip = new File(work, "damaged.zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(corruptZip))) {
            addEntry(zos, "a/first.txt", corruptOriginals.get("a/first.txt"), false);
            addEntry(zos, "b/bad.bin", badContent, true);
            addEntry(zos, "c/never.txt", corruptOriginals.get("c/never.txt"), false);
        }
        byte[] zipBytes = Files.readAllBytes(corruptZip.toPath());
        int markerAt = indexOf(zipBytes, marker);
        check(markerAt >= 0, "marker found in the ZIP bytes");
        zipBytes[markerAt + 100] ^= 0xFF;   // damage the stored file's data
        Files.write(corruptZip.toPath(), zipBytes);

        List<ForeignZip.Entry> corruptCatalog;
        try (FileChannel ch = new FileInputStream(corruptZip).getChannel()) {
            corruptCatalog = ForeignZip.readCatalog(ch);
        }
        File corruptOut = new File(work, "corrupt-out");
        ForeignZip.ExtractResult er4 = ForeignZip.extract(
                () -> new FileInputStream(corruptZip), corruptCatalog,
                new FilePackSink(corruptOut), null, null);
        check(er4.stoppedEarly, "extraction stopped early");
        check("b/bad.bin".equals(er4.stoppedAt), "it stopped at b/bad.bin");
        check(er4.failures.size() == 1, "exactly one failure recorded");
        File first = new File(corruptOut, "a/first.txt");
        check(first.isFile() && sha256(first).equals(sha256(corruptOriginals.get("a/first.txt"))),
                "the earlier file is in place and identical");
        check(!new File(corruptOut, "b/bad.bin").exists(), "the bad file was not left behind");
        check(!new File(corruptOut, "c/never.txt").exists(), "the later file was never written");

        // ---------------------------------------------------------
        // Pack a game that lives in obb AND data into one pack.
        // ---------------------------------------------------------
        System.out.println("### Pack obb + data into one pack, restore both halves");
        File phoneA = new File(work, "phoneA");
        File obbGame = new File(phoneA, "Android/obb/com.test.game");
        File dataGame = new File(phoneA, "Android/data/com.test.game");
        Map<String, byte[]> gameFiles = new LinkedHashMap<>();
        gameFiles.put("obb/com.test.game/main.obb", randomBytes(300_000, 42));
        gameFiles.put("obb/com.test.game/patch.obb", randomBytes(50_000, 43));
        gameFiles.put("data/com.test.game/files/save.dat", textBytes("save-data-", 5000));
        gameFiles.put("data/com.test.game/files/config.xml", textBytes("<cfg/>", 10));
        writeFile(new File(obbGame, "main.obb"), gameFiles.get("obb/com.test.game/main.obb"));
        writeFile(new File(obbGame, "patch.obb"), gameFiles.get("obb/com.test.game/patch.obb"));
        writeFile(new File(dataGame, "files/save.dat"),
                gameFiles.get("data/com.test.game/files/save.dat"));
        writeFile(new File(dataGame, "files/config.xml"),
                gameFiles.get("data/com.test.game/files/config.xml"));

        Packer packer = new Packer();
        CombinedSource combined = CombinedSource.of(
                new FilePackSource(obbGame), new FilePackSource(dataGame), "com.test.game");
        PackManifest manifest = packer.analyze(combined, PackManifest.KIND_BOTH,
                "com.test.game", "Test Game", null);
        check(PackManifest.KIND_BOTH.equals(manifest.kind), "manifest kind is \"both\"");
        check(manifest.fileCount() == 4, "combined manifest counts 4 files");
        File packFile = new File(work, "both.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(packFile)) {
            packer.pack(combined, manifest, out, null);
        }
        Packer.CheckResult verify = packer.verify(() -> new FileInputStream(packFile), null);
        check(verify.ok, "combined pack verifies (" + verify.problems + ")");

        File phoneB = new File(work, "phoneB");
        SplitSink split = new SplitSink(
                new FilePackSink(new File(phoneB, "Android/obb")),
                new FilePackSink(new File(phoneB, "Android/data")));
        Packer.RestoreResult rr = packer.restore(() -> new FileInputStream(packFile),
                manifest, split, null, null);
        check(rr.success(), "combined restore reports success ("
                + rr.failures.size() + " failures)");
        boolean gameSame = true;
        for (Map.Entry<String, byte[]> o : gameFiles.entrySet()) {
            File got = new File(phoneB, "Android/" + o.getKey());
            if (!got.isFile() || !sha256(got).equals(sha256(o.getValue()))) gameSame = false;
        }
        check(gameSame, "every restored file landed in its own half, SHA-256 identical");

        // ---------------------------------------------------------
        // The same game, but only ONE half packed — the scope
        // choice's "OBB only" (a single source, kind "obb").
        // ---------------------------------------------------------
        System.out.println("### Pack OBB only, restore it on its own");
        Packer.Source obbOnly = new FilePackSource(obbGame);
        PackManifest obbManifest = packer.analyze(obbOnly, PackManifest.KIND_OBB,
                "com.test.game", "Test Game", null);
        check(PackManifest.KIND_OBB.equals(obbManifest.kind),
                "single-kind manifest kind is \"obb\"");
        check(obbManifest.fileCount() == 2,
                "single-kind manifest counts only the 2 obb files");
        File obbPackFile = new File(work, "obb-only.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(obbPackFile)) {
            packer.pack(obbOnly, obbManifest, out, null);
        }
        Packer.CheckResult obbVerify = packer.verify(
                () -> new FileInputStream(obbPackFile), null);
        check(obbVerify.ok, "single-kind pack verifies (" + obbVerify.problems + ")");
        File phoneC = new File(work, "phoneC");
        Packer.RestoreResult orr = packer.restore(() -> new FileInputStream(obbPackFile),
                obbManifest, new FilePackSink(new File(phoneC, "Android/obb/com.test.game")),
                null, null);
        check(orr.success(), "single-kind restore reports success ("
                + orr.failures.size() + " failures)");
        boolean obbSame = true;
        for (String key : new String[]{"obb/com.test.game/main.obb",
                "obb/com.test.game/patch.obb"}) {
            File got = new File(phoneC, "Android/" + key);
            if (!got.isFile() || !sha256(got).equals(sha256(gameFiles.get(key)))) {
                obbSame = false;
            }
        }
        check(obbSame, "both obb files restored, SHA-256 identical");
        check(!new File(phoneC, "Android/data").exists(),
                "no data half was created by the OBB-only pack");

        backend.close();
        System.out.println();
        System.out.println(failures == 0 ? "EXTRACT TEST RESULT: PASS"
                : "EXTRACT TEST RESULT: FAIL (" + failures + ")");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void writeFile(File f, byte[] data) throws Exception {
        f.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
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
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }
}
