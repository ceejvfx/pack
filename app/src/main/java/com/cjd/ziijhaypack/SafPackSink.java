package com.cjd.ziijhaypack;

import android.content.ContentResolver;
import android.net.Uri;

import java.io.IOException;
import java.io.OutputStream;

/**
 * A restore target backed by a folder the user allowed through the
 * system folder picker — for example the Android/obb folder, so a
 * pack can be put back exactly where the game expects it.
 *
 * Android-only.
 */
public final class SafPackSink implements Packer.RestoreSink {

    private final ContentResolver resolver;
    private final SafTree tree;
    private final String rootDocId;

    public SafPackSink(ContentResolver resolver, SafTree tree, String rootDocId) {
        this.resolver = resolver;
        this.tree = tree;
        this.rootDocId = rootDocId;
    }

    private String parentOf(String relPath) throws IOException {
        int slash = relPath.lastIndexOf('/');
        if (slash < 0) return rootDocId;
        String[] segs = relPath.substring(0, slash).split("/");
        return tree.ensurePathFrom(rootDocId, segs);
    }

    private String leafOf(String relPath) {
        int slash = relPath.lastIndexOf('/');
        return slash < 0 ? relPath : relPath.substring(slash + 1);
    }

    @Override
    public OutputStream create(String relPath) throws IOException {
        String parent = parentOf(relPath);
        Uri uri = tree.createFile(parent, leafOf(relPath));
        OutputStream out = resolver.openOutputStream(uri, "w");
        if (out == null) throw new IOException("A file could not be made: " + relPath);
        return out;
    }

    @Override
    public void mkdir(String relPath) throws IOException {
        tree.ensurePathFrom(rootDocId, relPath.split("/"));
    }

    @Override
    public void delete(String relPath) throws IOException {
        int slash = relPath.lastIndexOf('/');
        String parent = slash < 0 ? rootDocId
                : tree.resolvePathFrom(rootDocId,
                        relPath.substring(0, slash).split("/"));
        if (parent != null) {
            tree.deleteChild(parent, leafOf(relPath));
        }
    }

    @Override
    public boolean exists(String relPath) throws IOException {
        int slash = relPath.lastIndexOf('/');
        String parent = slash < 0 ? rootDocId
                : tree.resolvePathFrom(rootDocId,
                        relPath.substring(0, slash).split("/"));
        return parent != null && tree.findChild(parent, leafOf(relPath)) != null;
    }
}
