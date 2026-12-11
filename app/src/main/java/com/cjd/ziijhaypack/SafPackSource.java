package com.cjd.ziijhaypack;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A pack source backed by a folder the user allowed through the
 * system folder picker — most importantly a game's folder inside
 * Android/obb or Android/data, which Android 11+ only opens through
 * grants like this one.
 *
 * Android-only.
 */
public final class SafPackSource implements Packer.Source {

    private final ContentResolver resolver;
    private final Uri treeUri;
    private final String rootDocId;
    private final Map<String, String> docIds = new HashMap<>();

    public SafPackSource(ContentResolver resolver, Uri treeUri, String rootDocId) {
        this.resolver = resolver;
        this.treeUri = treeUri;
        this.rootDocId = rootDocId;
    }

    @Override
    public List<Packer.SourceFile> list() throws IOException {
        docIds.clear();
        List<Packer.SourceFile> out = new ArrayList<>();
        walk(rootDocId, "", out);
        return out;
    }

    private void walk(String parentDocId, String prefix, List<Packer.SourceFile> out)
            throws IOException {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        try (Cursor c = resolver.query(children,
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED},
                null, null, null)) {
            if (c == null) throw new IOException("A folder could not be read.");
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                if (name == null || name.isEmpty()) continue;
                // A display name may itself contain a slash on some
                // phones; keep the pack's paths simple and safe.
                name = name.replace('/', '_').replace('\\', '_');
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0 : Math.max(0, c.getLong(3));
                long mtime = c.isNull(4) ? 0 : c.getLong(4);
                String rel = prefix.isEmpty() ? name : prefix + "/" + name;
                boolean isDir = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                docIds.put(rel, docId);
                out.add(new Packer.SourceFile(rel, size, isDir, mtime));
                if (isDir) {
                    walk(docId, rel, out);
                }
            }
        }
    }

    @Override
    public InputStream open(String relPath) throws IOException {
        String docId = docIds.get(relPath);
        if (docId == null) {
            throw new IOException("A file could not be found again: " + relPath);
        }
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
        InputStream in = resolver.openInputStream(uri);
        if (in == null) throw new IOException("A file could not be opened: " + relPath);
        return in;
    }
}
