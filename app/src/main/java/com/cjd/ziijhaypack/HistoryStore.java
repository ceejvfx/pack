package com.cjd.ziijhaypack;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A simple list of finished jobs, shown in the History tab:
 * what was packed or restored, when, and how it ended.
 *
 * Android-only (uses org.json from the framework).
 */
public final class HistoryStore {

    private static final String FILE_NAME = "history.json";
    private static final int MAX_ITEMS = 100;

    public static final class Item {
        public String type;      // "pack" or "restore"
        public String name;      // game name or pack name
        public long when;        // epoch ms
        public boolean ok;
        public String detail;    // e.g. "2.4 MB · saved 49%" or "5 files put back"

        public Item() {
        }

        public Item(String type, String name, boolean ok, String detail) {
            this.type = type;
            this.name = name;
            this.when = System.currentTimeMillis();
            this.ok = ok;
            this.detail = detail;
        }
    }

    // The list, kept in memory after the first read: the History
    // tab used to re-read and re-parse the file on the UI thread
    // every time it was shown. add() and clear() (called by the
    // job service and the screens, same process) keep it current.
    private static List<Item> cached;

    private HistoryStore() {
    }

    private static File file(Context ctx) {
        return new File(ctx.getFilesDir(), FILE_NAME);
    }

    public static synchronized void add(Context ctx, Item item) {
        List<Item> items = load(ctx);
        items.add(0, item);
        while (items.size() > MAX_ITEMS) items.remove(items.size() - 1);
        save(ctx, items);
        cached = new ArrayList<>(items);
    }

    public static synchronized void clear(Context ctx) {
        File f = file(ctx);
        if (f.exists()) f.delete();
        cached = new ArrayList<>();
    }

    public static synchronized List<Item> load(Context ctx) {
        if (cached != null) return new ArrayList<>(cached);
        List<Item> out = loadFromDisk(ctx);
        cached = new ArrayList<>(out);
        return out;
    }

    private static List<Item> loadFromDisk(Context ctx) {
        List<Item> out = new ArrayList<>();
        try {
            File f = file(ctx);
            if (!f.exists()) return out;
            byte[] bytes;
            try (InputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                bytes = bos.toByteArray();
            }
            JSONArray arr = new JSONArray(new String(bytes, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Item it = new Item();
                it.type = o.optString("type", "pack");
                it.name = o.optString("name", "");
                it.when = o.optLong("when", 0);
                it.ok = o.optBoolean("ok", false);
                it.detail = o.optString("detail", "");
                out.add(it);
            }
        } catch (Exception ignored) {
            // A damaged history file just means an empty History tab.
        }
        return out;
    }

    private static void save(Context ctx, List<Item> items) {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("type", it.type);
                o.put("name", it.name);
                o.put("when", it.when);
                o.put("ok", it.ok);
                o.put("detail", it.detail);
                arr.put(o);
            }
            byte[] bytes = arr.toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream out = new FileOutputStream(file(ctx))) {
                out.write(bytes);
            }
        } catch (Exception ignored) {
        }
    }
}
