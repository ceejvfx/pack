import com.cjd.ziijhaypack.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Regression proofs for the v0.8 audit fixes. */
public class AuditTestMain {
    static int checks = 0;
    static void ok(boolean cond, String what) {
        checks++;
        if (!cond) throw new AssertionError("FAILED: " + what);
        System.out.println("ok - " + what);
    }

    static byte[] zipOf(String manifestJson, Map<String, byte[]> files) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.putNextEntry(new ZipEntry(PackManifest.ENTRY_NAME));
            z.write(manifestJson.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    static String manifest(String kind, String pkg, String filesJson) {
        return "{\"app\":\"Pack by CJVFX\",\"version\":1,\"kind\":\"" + kind
                + "\",\"package\":\"" + pkg + "\",\"sourceName\":\"Game\",\"files\":["
                + filesJson + "]}";
    }

    static String fileRec(String path, byte[] data) throws Exception {
        java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest(data)) hex.append(String.format("%02x", b));
        CRC32 crc = new CRC32(); crc.update(data);
        return "{\"path\":\"" + path + "\",\"size\":" + data.length
                + ",\"sha256\":\"" + hex + "\",\"crc\":" + crc.getValue()
                + ",\"method\":\"stored\"}";
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("pack-audit");
        Packer packer = new Packer();

        // 1. Traversal package name in a crafted pack is refused.
        byte[] evil = zipOf(manifest("obb", "../../Download",
                fileRec("a.bin", new byte[]{1, 2, 3})),
                Map.of("a.bin", new byte[]{1, 2, 3}));
        boolean refused = false;
        try { packer.readManifest(() -> new ByteArrayInputStream(evil)); }
        catch (Exception e) { refused = true; }
        ok(refused, "crafted pack with ../ package name refused");

        // 2. Duplicate manifest paths refused.
        byte[] dup = zipOf(manifest("folder", "",
                fileRec("a.bin", new byte[]{1}) + "," + fileRec("a.bin", new byte[]{1})),
                Map.of("a.bin", new byte[]{1}));
        refused = false;
        try { packer.readManifest(() -> new ByteArrayInputStream(dup)); }
        catch (Exception e) { refused = true; }
        ok(refused, "duplicate manifest paths refused");

        // 3. Restore reports a manifest file missing from the archive.
        byte[] missing = zipOf(manifest("folder", "",
                fileRec("a.bin", new byte[]{1}) + "," + fileRec("b.bin", new byte[]{2})),
                Map.of("a.bin", new byte[]{1}));
        PackManifest m = packer.readManifest(() -> new ByteArrayInputStream(missing));
        Path dest = tmp.resolve("dest"); Files.createDirectories(dest);
        Packer.RestoreResult rr = packer.restore(
                () -> new ByteArrayInputStream(missing), m,
                new FilePackSink(dest.toFile()), Set.of(), null);
        ok(!rr.success() && rr.failures.size() == 1
                && rr.failures.get(0).path.equals("b.bin"),
                "restore names manifest file missing from archive");

        // 4. Analyze refuses an unsafe name instead of silently skipping it.
        Path src = tmp.resolve("src"); Files.createDirectories(src);
        Files.write(src.resolve("good.txt"), new byte[]{9});
        Files.write(src.resolve("bad\\name.txt"), new byte[]{9});
        refused = false;
        try {
            packer.analyze(new FilePackSource(src.toFile()), "folder", "", "src", null);
        } catch (IOException e) { refused = e.getMessage().contains("bad"); }
        ok(refused, "analyze refuses backslash file name instead of skipping it");

        // 5. Symlink cycle is refused, not an endless walk / crash.
        Path cyc = tmp.resolve("cyc"); Files.createDirectories(cyc.resolve("sub"));
        Files.write(cyc.resolve("sub/f.txt"), new byte[]{1});
        Files.createSymbolicLink(cyc.resolve("sub/loop"), cyc);
        refused = false;
        try { new FilePackSource(cyc.toFile()).list(); }
        catch (IOException e) { refused = true; }
        ok(refused, "symlink cycle refused");

        // 6. Foreign ZIP: catalog promises a file the archive lacks.
        ByteArrayOutputStream zb = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(zb)) {
            z.putNextEntry(new ZipEntry("a.txt")); z.write(new byte[]{65}); z.closeEntry();
        }
        byte[] zipBytes = zb.toByteArray();
        List<ForeignZip.Entry> catalog = new ArrayList<>();
        CRC32 crc = new CRC32(); crc.update(new byte[]{65});
        catalog.add(new ForeignZip.Entry("a.txt", 1, crc.getValue(), false));
        catalog.add(new ForeignZip.Entry("ghost.txt", 1, crc.getValue(), false));
        Path exDest = tmp.resolve("ex"); Files.createDirectories(exDest);
        ForeignZip.ExtractResult er = ForeignZip.extract(
                () -> new ByteArrayInputStream(zipBytes), catalog,
                new FilePackSink(exDest.toFile()), Set.of(), null);
        ok(!er.success() && er.failures.stream()
                .anyMatch(f -> f.path.equals("ghost.txt")),
                "extract names catalog file missing from ZIP");

        // 7. Split index with a traversal part name is refused.
        String sha64 = "a".repeat(64);
        String idxText = "Pack by CJVFX split pack\nname: Foo\nbase: Foo.zippack\n"
                + "total: 3\npart: ../../evil 3 " + sha64 + "\n";
        ok(SplitPack.Index.parse(idxText) == null,
                "split index with traversal part refused");
        String goodIdx = "Pack by CJVFX split pack\nname: Foo\nbase: Foo.zippack\n"
                + "total: 3\npart: Foo.zippack.001 3 " + sha64 + "\n";
        ok(SplitPack.Index.parse(goodIdx) != null, "well-formed split index accepted");

        // 8. Deeply nested JSON fails cleanly, no stack overflow.
        refused = false;
        try { MiniJson.parse("[".repeat(500) + "]".repeat(500)); }
        catch (IllegalArgumentException e) { refused = true; }
        ok(refused, "deeply nested JSON refused cleanly");

        // 9. Priv delete never empties a non-empty folder.
        Path keep = tmp.resolve("keep"); Files.createDirectories(keep);
        Files.write(keep.resolve("precious.txt"), new byte[]{1});
        boolean deleteRefused = false;
        try { new FileBackend().delete(keep.toString()); }
        catch (IOException e) { deleteRefused = true; }
        ok(deleteRefused && Files.exists(keep.resolve("precious.txt")),
                "delete refuses to empty a folder");

        System.out.println("AuditTestMain: " + checks + " checks passed");
    }
}
