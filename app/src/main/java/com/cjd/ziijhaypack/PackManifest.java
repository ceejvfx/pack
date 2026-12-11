package com.cjd.ziijhaypack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The list that travels inside every pack: what the pack is, where
 * its files belong, and a check value (SHA-256) for every file.
 *
 * It is stored in the archive as "ziijhaypack-manifest.json" so any
 * copy of Pack by CJVFX can open the pack, know where the files go,
 * and prove nothing was damaged on the way.
 *
 * kind is one of:
 *   "obb"    files belong in Android/obb/<package>
 *   "data"   files belong in Android/data/<package>
 *   "folder" files belong in a folder the user picks
 *   "both"   the game had files in obb AND data; every path in
 *            the list starts with "obb/<package>/" or
 *            "data/<package>/" so each file knows its half
 *            (see CombinedSource and SplitSink)
 */
public final class PackManifest {

    public static final String APP_NAME = "Pack by CJVFX";
    public static final int FORMAT_VERSION = 1;
    public static final String ENTRY_NAME = "ziijhaypack-manifest.json";

    public static final String KIND_OBB = "obb";
    public static final String KIND_DATA = "data";
    public static final String KIND_FOLDER = "folder";
    public static final String KIND_BOTH = "both";

    public static final String METHOD_STORED = "stored";
    public static final String METHOD_DEFLATED = "deflated";

    /** One file (or folder) inside the pack. */
    public static final class FileRec {
        public String path;          // relative, forward slashes
        public long size;            // bytes, 0 for folders
        public String sha256 = "";   // lowercase hex, "" for folders
        public long crc;             // CRC32, used when writing STORED entries
        public String method = METHOD_STORED;
        public boolean directory;

        public FileRec() {
        }

        public FileRec(String path, boolean directory) {
            this.path = path;
            this.directory = directory;
        }
    }

    public long createdEpochMs;
    public String kind = KIND_FOLDER;
    public String packageName = "";  // e.g. com.example.game ("" for folder packs)
    public String sourceName = "";   // folder name the files came from
    /** The friendly name the user gave the pack (item: pack name +
     *  label). Shown in pack lists; "" in packs made before it
     *  existed, where {@link #sourceName} is the fallback. */
    public String packName = "";
    /** The game version the files were packed from (game packs
     *  only): the installed app's versionName / versionCode at
     *  pack time. Restore compares them against the game that is
     *  installed NOW and warns when they differ — game files from
     *  one version often do not fit another. "" / -1 when the
     *  pack is not a game pack or was made before this existed. */
    public String gameVersionName = "";
    public long gameVersionCode = -1;
    public final List<FileRec> files = new ArrayList<>();

    /** The name to show for this pack: the user's own name for
     *  it when there is one, else the folder it came from. */
    public String displayName() {
        if (packName != null && !packName.trim().isEmpty()) return packName;
        return sourceName != null ? sourceName : "";
    }

    public int fileCount() {
        int n = 0;
        for (FileRec f : files) if (!f.directory) n++;
        return n;
    }

    public long totalBytes() {
        long t = 0;
        for (FileRec f : files) if (!f.directory) t += f.size;
        return t;
    }

    public FileRec find(String path) {
        for (FileRec f : files) {
            if (f.path.equals(path)) return f;
        }
        return null;
    }

    /** Where this pack's files belong, in plain words. */
    public String targetDescription() {
        switch (kind) {
            case KIND_OBB: return "Android/obb/" + packageName;
            case KIND_DATA: return "Android/data/" + packageName;
            case KIND_BOTH: return "Android/obb/" + packageName
                    + " and Android/data/" + packageName;
            default: return "the folder you choose";
        }
    }

    // ------------------------------------------------------------------
    // JSON
    // ------------------------------------------------------------------

    public String toJson() {
        StringBuilder b = new StringBuilder();
        b.append("{\n");
        b.append("  \"app\": ").append(MiniJson.quote(APP_NAME)).append(",\n");
        b.append("  \"version\": ").append(FORMAT_VERSION).append(",\n");
        b.append("  \"created\": ").append(createdEpochMs).append(",\n");
        b.append("  \"kind\": ").append(MiniJson.quote(kind)).append(",\n");
        b.append("  \"package\": ").append(MiniJson.quote(packageName)).append(",\n");
        b.append("  \"sourceName\": ").append(MiniJson.quote(sourceName)).append(",\n");
        if (packName != null && !packName.isEmpty()) {
            b.append("  \"packName\": ").append(MiniJson.quote(packName)).append(",\n");
        }
        if (gameVersionName != null && !gameVersionName.isEmpty()) {
            b.append("  \"gameVersion\": ").append(MiniJson.quote(gameVersionName)).append(",\n");
            b.append("  \"gameVersionCode\": ").append(gameVersionCode).append(",\n");
        }
        b.append("  \"files\": [");
        for (int i = 0; i < files.size(); i++) {
            FileRec f = files.get(i);
            if (i > 0) b.append(",");
            b.append("\n    {");
            b.append("\"path\": ").append(MiniJson.quote(f.path));
            b.append(", \"size\": ").append(f.size);
            if (f.directory) {
                b.append(", \"dir\": true");
            } else {
                b.append(", \"sha256\": ").append(MiniJson.quote(f.sha256));
                b.append(", \"crc\": ").append(f.crc);
                b.append(", \"method\": ").append(MiniJson.quote(f.method));
            }
            b.append("}");
        }
        b.append("\n  ]\n}");
        return b.toString();
    }

    public static PackManifest fromJson(String json) {
        Object root = MiniJson.parse(json);
        Map<String, Object> o = MiniJson.asObject(root);
        if (o == null) throw new IllegalArgumentException("Pack list is not an object");
        String app = MiniJson.asString(o.get("app"), "");
        if (!APP_NAME.equals(app)) {
            throw new IllegalArgumentException("Not a Pack by CJVFX list");
        }
        PackManifest m = new PackManifest();
        m.createdEpochMs = MiniJson.asLong(o.get("created"), 0);
        m.kind = MiniJson.asString(o.get("kind"), KIND_FOLDER);
        m.packageName = MiniJson.asString(o.get("package"), "");
        m.sourceName = MiniJson.asString(o.get("sourceName"), "");
        m.packName = MiniJson.asString(o.get("packName"), "");
        m.gameVersionName = MiniJson.asString(o.get("gameVersion"), "");
        m.gameVersionCode = MiniJson.asLong(o.get("gameVersionCode"), -1);
        List<Object> arr = MiniJson.asArray(o.get("files"));
        if (arr != null) {
            for (Object item : arr) {
                Map<String, Object> fo = MiniJson.asObject(item);
                if (fo == null) continue;
                FileRec f = new FileRec();
                f.path = MiniJson.asString(fo.get("path"), "");
                f.size = MiniJson.asLong(fo.get("size"), 0);
                f.directory = MiniJson.asBool(fo.get("dir"), false);
                f.sha256 = MiniJson.asString(fo.get("sha256"), "");
                f.crc = MiniJson.asLong(fo.get("crc"), 0);
                f.method = MiniJson.asString(fo.get("method"), METHOD_STORED);
                if (!f.path.isEmpty()) m.files.add(f);
            }
        }
        return m;
    }
}
