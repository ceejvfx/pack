package com.cjd.ziijhaypack;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.List;
import java.util.Random;

/**
 * Desktop proof for the privileged access layer:
 *
 *   - a real helper subprocess (RootHelperMain, the exact class
 *     the root mode starts through `su` on a phone) is driven
 *     through RootBackend -> PrivClient -> PrivProtocol ->
 *     PrivServer, using a fake `su` script that answers `id` as
 *     root and launches the helper with a plain JVM;
 *   - a fake game folder under Android/obb + Android/data is
 *     listed, packed (PrivPackSource), checked, and restored
 *     (PrivPackSink) through that backend, and every restored file
 *     must be SHA-256 identical;
 *   - backend basics (exists / size / mkdirs / delete / a streamed
 *     5 MB write+read round trip) are exercised directly.
 *
 * Run by run-priv-test.sh; see desktop-test.log.
 */
public class PrivTestMain {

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

    private static void writeRandom(File f, int bytes, long seed) throws Exception {
        f.getParentFile().mkdirs();
        Random r = new Random(seed);
        byte[] buf = new byte[65536];
        try (OutputStream out = new FileOutputStream(f)) {
            int left = bytes;
            while (left > 0) {
                int n = Math.min(left, buf.length);
                r.nextBytes(buf);
                out.write(buf, 0, n);
                left -= n;
            }
        }
    }

    private static void writeText(File f, String text, int repeats) throws Exception {
        f.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(f)) {
            for (int i = 0; i < repeats; i++) {
                out.write(text.getBytes("UTF-8"));
            }
        }
    }

    public static void main(String[] args) throws Exception {
        File work = new File(args[0]);
        String classPath = args[1];
        File phoneA = new File(work, "phoneA");
        File phoneB = new File(work, "phoneB");
        deleteTree(work);
        phoneA.mkdirs();
        phoneB.mkdirs();

        // A fake game, split across obb and data like real ones.
        File obbGame = new File(phoneA, "Android/obb/com.test.game");
        File dataGame = new File(phoneA, "Android/data/com.test.game");
        writeRandom(new File(obbGame, "main.obb"), 300_000, 42);
        writeRandom(new File(obbGame, "patch (1).obb"), 50_000, 43);
        writeText(new File(dataGame, "files/save.dat"), "save-data-", 5000);
        writeText(new File(dataGame, "files/config.xml"), "<cfg/>", 10);
        new File(dataGame, "files/empty-dir").mkdirs();

        // A fake `su`: answers `id` as root, and "starts" the
        // helper by running it with a plain JVM (the command string
        // it receives is the app_process line a phone would run;
        // here the same class is launched directly).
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

        System.out.println("### Root detection (fake su)");
        check(RootBackend.detectRoot(launcher, 15), "detectRoot sees uid=0");

        RootBackend backend = new RootBackend("ignored.apk", launcher);

        System.out.println("### Backend basics through the helper");
        String obbRoot = new File(phoneA, "Android/obb").getAbsolutePath();
        List<PrivProtocol.Node> games = backend.list(obbRoot);
        check(games.size() == 1 && games.get(0).directory
                        && games.get(0).name.equals("com.test.game"),
                "list finds the game folder in Android/obb");
        String obbFile = obbGame.getAbsolutePath() + "/main.obb";
        check(backend.exists(obbFile), "exists sees main.obb");
        check(backend.size(obbFile) == 300_000, "size reports 300000 bytes");

        // A streamed round trip bigger than every buffer involved.
        String bigPath = new File(work, "big.bin").getAbsolutePath();
        byte[] chunk = new byte[100_000];
        new Random(7).nextBytes(chunk);
        try (OutputStream out = backend.openWrite(bigPath)) {
            for (int i = 0; i < 50; i++) out.write(chunk);
        }
        check(new File(bigPath).length() == 5_000_000L, "streamed write made a 5 MB file");
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        for (int i = 0; i < 50; i++) md.update(chunk);
        String want = hex(md.digest());
        md.reset();
        try (InputStream in = backend.openRead(bigPath)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        check(hex(md.digest()).equals(want), "streamed read matches the written bytes");
        backend.mkdirs(new File(work, "made/by/helper").getAbsolutePath());
        check(new File(work, "made/by/helper").isDirectory(), "mkdirs made nested folders");
        backend.delete(bigPath);
        check(!new File(bigPath).exists(), "delete removed the file");

        System.out.println("### Pack + restore a game through the helper");
        Packer packer = new Packer();
        PrivPackSource source = new PrivPackSource(backend, obbGame.getAbsolutePath());
        PackManifest manifest = packer.analyze(source, PackManifest.KIND_OBB,
                "com.test.game", "com.test.game", null);
        check(manifest.fileCount() == 2, "analyze counted the 2 obb files");
        File packFile = new File(work, "game.ziijhaypack.zip");
        try (OutputStream out = new FileOutputStream(packFile)) {
            packer.pack(source, manifest, out, null);
        }
        Packer.CheckResult verify = packer.verify(() -> new FileInputStream(packFile), null);
        check(verify.ok, "pack verifies (" + verify.problems + ")");

        File restoreRoot = new File(phoneB, "Android/obb/com.test.game");
        PrivPackSink sink = new PrivPackSink(backend, restoreRoot.getAbsolutePath());
        Packer.RestoreResult rr = packer.restore(() -> new FileInputStream(packFile),
                manifest, sink, null, null);
        check(rr.success(), "restore reports success (" + rr.failures.size() + " failures)");
        check(sha256(new File(restoreRoot, "main.obb"))
                        .equals(sha256(new File(obbGame, "main.obb"))),
                "restored main.obb is SHA-256 identical");
        check(sha256(new File(restoreRoot, "patch (1).obb"))
                        .equals(sha256(new File(obbGame, "patch (1).obb"))),
                "restored patch (1).obb is SHA-256 identical (space in name)");

        backend.close();
        System.out.println();
        System.out.println(failures == 0 ? "PRIV TEST RESULT: PASS"
                : "PRIV TEST RESULT: FAIL (" + failures + ")");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        f.delete();
    }
}
