package com.cjd.ziijhaypack;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Saved details of an unfinished job, so a pack or restore that was
 * stopped (app closed, phone restarted) can be continued later
 * instead of starting over.
 *
 * Pack jobs: the analysis (every file's size, SHA-256 and chosen
 * method) is saved, together with a snapshot of the source folder
 * (path, size and change time per file). On resume the snapshot is
 * compared; if anything changed, the folder is read again instead
 * of trusting old numbers.
 *
 * Restore jobs: the pack's manifest is saved together with the set
 * of files already written AND verified, so a resume only writes
 * what is still missing.
 *
 * Extract jobs (a foreign ZIP, see ForeignZip): the ZIP's catalog
 * rides in the manifest field, and the same set of written AND
 * verified files is saved, so a stopped extraction continues where
 * it left off.
 *
 * Android-only (uses org.json from the framework).
 */
public final class PackJobState {

    public static final int MODE_PACK = 1;
    public static final int MODE_RESTORE = 2;
    public static final int MODE_EXTRACT = 3;
    public static final int MODE_VERIFY = 4;

    public int mode;

    // Where things come from / go to.
    public String sourceKind = "";       // "path", "saf-tree", "pack-uri", "zip-uri", "zip-path"
    public String sourceRef = "";        // file path, tree URI string, or pack file URI string
    public String sourceRef2 = "";       // pack jobs packing obb AND data: the second folder
    public String destKind = "";         // "path" or "saf-tree"
    public String destRef = "";
    public String destRef2 = "";         // restores of a "both" pack: the second root (data)
    public String destRootLabel = "";    // display text for the destination
    public String destFileName = "";     // pack jobs: output file name
    public String destInnerPath = "";    // restore jobs: subfolder inside the tree (e.g. package name)
    public String title = "";            // game name or pack name
    public String kind = "";             // pack jobs: PackManifest KIND_* of the source
    public String packageName = "";      // pack jobs: the game's package name, "" for folder packs

    // Pack jobs: the saved analysis + source snapshot.
    public PackManifest manifest;
    public List<Packer.SourceFile> snapshot = new ArrayList<>();

    // Restore jobs: paths already written and verified.
    public Set<String> donePaths = new HashSet<>();

    // Restore/extract jobs: what to do when a file is already at
    // the destination (Packer.CONFLICT_*), picked on the confirm
    // card. Under "Ask me", the answers are saved here too — the
    // per-file decisions and any "Replace all" / "Skip all"
    // standing decision — so a resumed job never asks about the
    // same file twice.
    public int conflictPolicy = Packer.CONFLICT_REPLACE;
    public int conflictAll = -1;    // standing decision, -1 = none yet
    public Map<String, Integer> conflictDecisions = new HashMap<>();

    // The seven-feature additions.
    // Pack jobs: the user's own name for the pack ("" = use the
    // source's name); written into the manifest and the file name.
    public String packName = "";
    // Pack jobs: "Fast" style — store everything, never squeeze.
    public boolean fastPack = false;
    // Pack jobs: split the pack into parts of at most this many
    // bytes (0 = one file). Only applies to a plain path folder
    // destination; with a picked folder the pack is written whole.
    public long splitPartBytes = 0;
    // Restore jobs: pack the current destination files into a
    // safety pack before anything is overwritten. On by default.
    public boolean backupFirst = true;
    // The game version recorded at pack time / read back from the
    // pack being restored, for the version guard.
    public String gameVersionName = "";
    public long gameVersionCode = -1;
    // Split packs, on the read side: the parts this job reads, in
    // order, as references in sourceKind's terms (plain paths, or
    // document URIs when splitRefsAreUris). Sizes and SHA-256s
    // mirror the parts index, for the check before anything runs.
    public List<String> splitPartRefs = new ArrayList<>();
    public List<Long> splitPartSizes = new ArrayList<>();
    public List<String> splitPartSha256 = new ArrayList<>();
    public boolean splitRefsAreUris = false;

    public long savedAt;

    private PackJobState() {
    }

    public static PackJobState newPack(String sourceKind, String sourceRef,
                                       String destKind, String destRef,
                                       String destRootLabel, String destFileName,
                                       String title, String kind, String packageName) {
        PackJobState s = new PackJobState();
        s.mode = MODE_PACK;
        s.kind = kind != null ? kind : "";
        s.packageName = packageName != null ? packageName : "";
        s.sourceKind = sourceKind;
        s.sourceRef = sourceRef;
        s.destKind = destKind;
        s.destRef = destRef;
        s.destRootLabel = destRootLabel;
        s.destFileName = destFileName;
        s.title = title;
        s.savedAt = System.currentTimeMillis();
        return s;
    }

    public static PackJobState newRestore(String packUri, String destKind, String destRef,
                                          String destRootLabel, String destInnerPath,
                                          String title, PackManifest manifest) {
        PackJobState s = new PackJobState();
        s.mode = MODE_RESTORE;
        s.sourceKind = "pack-uri";
        s.sourceRef = packUri;
        s.destKind = destKind;
        s.destRef = destRef;
        s.destRootLabel = destRootLabel;
        s.destInnerPath = destInnerPath;
        s.title = title;
        s.manifest = manifest;
        s.savedAt = System.currentTimeMillis();
        return s;
    }

    /**
     * An extract job: a foreign ZIP (picked by URI, or by real path
     * from the in-app browser) taken out into one destination. The
     * "manifest" of an extract job is not a pack list — it is the
     * ZIP's catalog (path, size and CRC32 per file), saved so the
     * job can resume and the progress screens know the files.
     */
    public static PackJobState newExtract(String zipKind, String zipRef,
                                          String destKind, String destRef,
                                          String destRootLabel, String destInnerPath,
                                          String title) {
        PackJobState s = new PackJobState();
        s.mode = MODE_EXTRACT;
        s.sourceKind = zipKind;
        s.sourceRef = zipRef;
        s.destKind = destKind;
        s.destRef = destRef;
        s.destRootLabel = destRootLabel;
        s.destInnerPath = destInnerPath;
        s.title = title;
        s.savedAt = System.currentTimeMillis();
        return s;
    }

    /**
     * A verify-only job ("Check a pack"): the pack is opened and
     * every file's SHA-256 is compared against the manifest,
     * without writing anything anywhere. The manifest rides along
     * so the progress screens know the files, exactly like a
     * restore job — only the destination is never used.
     */
    public static PackJobState newVerify(String packUri, String title,
                                         PackManifest manifest) {
        PackJobState s = new PackJobState();
        s.mode = MODE_VERIFY;
        s.sourceKind = "pack-uri";
        s.sourceRef = packUri;
        s.title = title;
        s.manifest = manifest;
        s.savedAt = System.currentTimeMillis();
        return s;
    }

    public void setAnalysis(PackManifest m, List<Packer.SourceFile> srcSnapshot) {
        manifest = m;
        snapshot = srcSnapshot != null ? srcSnapshot : new ArrayList<>();
        savedAt = System.currentTimeMillis();
    }

    public void addDone(String path) {
        donePaths.add(path);
        savedAt = System.currentTimeMillis();
    }

    /** True when the saved analysis still matches the source folder. */
    public boolean snapshotMatches(List<Packer.SourceFile> current) {
        if (manifest == null || current == null) return false;
        if (current.size() != snapshot.size()) return false;
        for (int i = 0; i < current.size(); i++) {
            Packer.SourceFile a = current.get(i);
            Packer.SourceFile b = snapshot.get(i);
            if (!a.relPath.equals(b.relPath) || a.size != b.size
                    || a.lastModified != b.lastModified) {
                return false;
            }
        }
        return true;
    }

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("mode", mode);
            o.put("sourceKind", sourceKind);
            o.put("sourceRef", sourceRef);
            o.put("sourceRef2", sourceRef2);
            o.put("destKind", destKind);
            o.put("destRef", destRef);
            o.put("destRef2", destRef2);
            o.put("destRootLabel", destRootLabel);
            o.put("destFileName", destFileName);
            o.put("destInnerPath", destInnerPath);
            o.put("title", title);
            o.put("kind", kind);
            o.put("packageName", packageName);
            o.put("savedAt", savedAt);
            if (manifest != null) o.put("manifest", new JSONObject(manifest.toJson()));
            JSONArray snap = new JSONArray();
            for (Packer.SourceFile f : snapshot) {
                JSONObject fo = new JSONObject();
                fo.put("path", f.relPath);
                fo.put("size", f.size);
                fo.put("modified", f.lastModified);
                snap.put(fo);
            }
            o.put("snapshot", snap);
            JSONArray done = new JSONArray();
            for (String p : donePaths) done.put(p);
            o.put("donePaths", done);
            o.put("conflictPolicy", conflictPolicy);
            o.put("conflictAll", conflictAll);
            JSONObject decisions = new JSONObject();
            for (Map.Entry<String, Integer> e : conflictDecisions.entrySet()) {
                decisions.put(e.getKey(), e.getValue().intValue());
            }
            o.put("conflictDecisions", decisions);
            o.put("packName", packName != null ? packName : "");
            o.put("fastPack", fastPack);
            o.put("splitPartBytes", splitPartBytes);
            o.put("backupFirst", backupFirst);
            o.put("gameVersionName", gameVersionName != null ? gameVersionName : "");
            o.put("gameVersionCode", gameVersionCode);
            if (splitPartRefs != null && !splitPartRefs.isEmpty()) {
                JSONArray refs = new JSONArray();
                JSONArray sizes = new JSONArray();
                JSONArray shas = new JSONArray();
                for (int i = 0; i < splitPartRefs.size(); i++) {
                    refs.put(splitPartRefs.get(i));
                    sizes.put(i < splitPartSizes.size() ? splitPartSizes.get(i) : 0L);
                    shas.put(i < splitPartSha256.size() ? splitPartSha256.get(i) : "");
                }
                o.put("splitRefs", refs);
                o.put("splitSizes", sizes);
                o.put("splitShas", shas);
                o.put("splitUris", splitRefsAreUris);
            }
            return o.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    public static PackJobState fromJson(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(json);
            PackJobState s = new PackJobState();
            s.mode = o.optInt("mode", 0);
            if (s.mode != MODE_PACK && s.mode != MODE_RESTORE
                    && s.mode != MODE_EXTRACT && s.mode != MODE_VERIFY) return null;
            s.sourceKind = o.optString("sourceKind", "");
            s.sourceRef = o.optString("sourceRef", "");
            s.sourceRef2 = o.optString("sourceRef2", "");
            s.destKind = o.optString("destKind", "");
            s.destRef = o.optString("destRef", "");
            s.destRef2 = o.optString("destRef2", "");
            s.destRootLabel = o.optString("destRootLabel", "");
            s.destFileName = o.optString("destFileName", "");
            s.destInnerPath = o.optString("destInnerPath", "");
            s.title = o.optString("title", "");
            s.kind = o.optString("kind", "");
            s.packageName = o.optString("packageName", "");
            s.savedAt = o.optLong("savedAt", 0);
            if (o.has("manifest")) {
                s.manifest = PackManifest.fromJson(o.getJSONObject("manifest").toString());
            }
            JSONArray snap = o.optJSONArray("snapshot");
            if (snap != null) {
                for (int i = 0; i < snap.length(); i++) {
                    JSONObject fo = snap.getJSONObject(i);
                    s.snapshot.add(new Packer.SourceFile(
                            fo.optString("path", ""), fo.optLong("size", 0),
                            false, fo.optLong("modified", 0)));
                }
            }
            JSONArray done = o.optJSONArray("donePaths");
            if (done != null) {
                for (int i = 0; i < done.length(); i++) s.donePaths.add(done.getString(i));
            }
            s.conflictPolicy = o.optInt("conflictPolicy", Packer.CONFLICT_REPLACE);
            if (s.conflictPolicy != Packer.CONFLICT_REPLACE
                    && s.conflictPolicy != Packer.CONFLICT_SKIP
                    && s.conflictPolicy != Packer.CONFLICT_ASK) {
                s.conflictPolicy = Packer.CONFLICT_REPLACE;
            }
            s.conflictAll = o.optInt("conflictAll", -1);
            if (s.conflictAll != Packer.CONFLICT_REPLACE
                    && s.conflictAll != Packer.CONFLICT_SKIP) {
                s.conflictAll = -1;
            }
            JSONObject decisions = o.optJSONObject("conflictDecisions");
            if (decisions != null) {
                Iterator<String> keys = decisions.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    int value = decisions.optInt(key, -1);
                    if (value == Packer.CONFLICT_REPLACE
                            || value == Packer.CONFLICT_SKIP) {
                        s.conflictDecisions.put(key, value);
                    }
                }
            }
            s.packName = o.optString("packName", "");
            s.fastPack = o.optBoolean("fastPack", false);
            s.splitPartBytes = o.optLong("splitPartBytes", 0);
            s.backupFirst = o.optBoolean("backupFirst", true);
            s.gameVersionName = o.optString("gameVersionName", "");
            s.gameVersionCode = o.optLong("gameVersionCode", -1);
            JSONArray splitRefs = o.optJSONArray("splitRefs");
            if (splitRefs != null) {
                JSONArray splitSizes = o.optJSONArray("splitSizes");
                JSONArray splitShas = o.optJSONArray("splitShas");
                for (int i = 0; i < splitRefs.length(); i++) {
                    s.splitPartRefs.add(splitRefs.optString(i, ""));
                    s.splitPartSizes.add(splitSizes != null ? splitSizes.optLong(i, 0) : 0L);
                    s.splitPartSha256.add(splitShas != null ? splitShas.optString(i, "") : "");
                }
                s.splitRefsAreUris = o.optBoolean("splitUris", false);
            }
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Persistence in the app's preferences.
    // ------------------------------------------------------------------

    public static final String PREFS = "ziijhaypack";
    private static final String KEY_JOB = "job_state";

    // The parsed state, kept in memory. Parsing the saved JSON on
    // the UI thread was a real freeze: a big game's manifest can
    // hold thousands of files, and the resume cards re-parsed it
    // on every return to the app. The disk is read once; after
    // that, load() and peek() serve the memory copy, and save()
    // and clearSaved() keep it current (the job service and the
    // screens share this process, so they share the cache too).
    private static volatile PackJobState cached;
    private static volatile boolean cacheWarm;

    /** The saved job as already read into memory, or null when
     *  there is none — or when it has not been read yet. Never
     *  touches the disk, so it is safe on the UI thread. */
    public static PackJobState peek() {
        return cacheWarm ? cached : null;
    }

    /** True once the saved job has been read into memory. */
    public static boolean isWarm() {
        return cacheWarm;
    }

    public void save(Context ctx) {
        savedAt = System.currentTimeMillis();
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putString(KEY_JOB, toJson()).apply();
        cached = this;
        cacheWarm = true;
    }

    public static PackJobState load(Context ctx) {
        if (cacheWarm) return cached;
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        PackJobState s = fromJson(p.getString(KEY_JOB, null));
        cached = s;
        cacheWarm = true;
        return s;
    }

    public static void clearSaved(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().remove(KEY_JOB).apply();
        cached = null;
        cacheWarm = true;
    }

    // ------------------------------------------------------------------
    // The batch queue: several pack jobs waiting their turn.
    // The job that is RUNNING stays the ordinary saved job above;
    // the queue holds only the ones behind it, so pausing,
    // resuming and the resume cards all keep working as before.
    // ------------------------------------------------------------------

    private static final String KEY_BATCH = "batch_queue";
    private static final String KEY_BATCH_TOTAL = "batch_total";
    private static final String KEY_BATCH_PENDING = "batch_pending";

    /** Saves the pack jobs still waiting in a batch (none = clears). */
    public static void saveBatchQueue(Context ctx, List<PackJobState> jobs) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (jobs == null || jobs.isEmpty()) {
            p.edit().remove(KEY_BATCH).remove(KEY_BATCH_PENDING).apply();
            return;
        }
        JSONArray a = new JSONArray();
        for (PackJobState j : jobs) {
            try {
                a.put(new JSONObject(j.toJson()));
            } catch (JSONException ignored) {
            }
        }
        // The pending count rides as its own tiny value, so the
        // resume cards can mention the batch without parsing the
        // queue (each queued job can carry a huge manifest).
        p.edit().putString(KEY_BATCH, a.toString())
                .putInt(KEY_BATCH_PENDING, jobs.size()).apply();
    }

    /** How many batch jobs are still waiting (not counting the
     *  running/saved one). Reads one int — safe on the UI thread. */
    public static int batchPendingCount(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_BATCH_PENDING, 0);
    }

    /** The waiting batch jobs (not including the running one). */
    public static List<PackJobState> loadBatchQueue(Context ctx) {
        List<PackJobState> out = new ArrayList<>();
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_BATCH, null);
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) {
                    PackJobState j = fromJson(o.toString());
                    if (j != null) out.add(j);
                }
            }
        } catch (Exception ignored) {
            // A damaged queue is simply no queue.
        }
        return out;
    }

    public static void clearBatchQueue(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY_BATCH).remove(KEY_BATCH_TOTAL)
                .remove(KEY_BATCH_PENDING).apply();
    }

    /** How many games the whole batch holds (for "Game 2 of 5"). */
    public static void saveBatchTotal(Context ctx, int total) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_BATCH_TOTAL, total).apply();
    }

    public static int loadBatchTotal(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_BATCH_TOTAL, 0);
    }
}
