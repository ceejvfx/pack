package com.cjd.ziijhaypack;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A pack source backed by a {@link PrivBackend} rooted at one
 * absolute folder — for example a game's folder inside
 * Android/obb, reached as root or through Shizuku, where a normal
 * app may not even look on newer Android.
 */
public final class PrivPackSource implements Packer.Source {

    private final PrivBackend backend;
    private final String rootPath;

    public PrivPackSource(PrivBackend backend, String rootPath) {
        this.backend = backend;
        this.rootPath = stripTrailingSlash(rootPath);
    }

    static String join(String root, String relPath) {
        if (relPath == null || relPath.isEmpty()) return root;
        return root + "/" + relPath;
    }

    static String stripTrailingSlash(String path) {
        String p = path;
        while (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p;
    }

    @Override
    public List<Packer.SourceFile> list() throws IOException {
        List<Packer.SourceFile> out = new ArrayList<>();
        walk(rootPath, "", out);
        return out;
    }

    private void walk(String absDir, String prefix, List<Packer.SourceFile> out)
            throws IOException {
        for (PrivProtocol.Node node : backend.list(absDir)) {
            // A name with a slash in it would corrupt the pack's
            // relative paths; keep them simple and safe.
            String name = node.name.replace('/', '_').replace('\\', '_');
            if (name.isEmpty() || name.equals(".") || name.equals("..")) continue;
            String rel = prefix.isEmpty() ? name : prefix + "/" + name;
            if (node.directory) {
                out.add(new Packer.SourceFile(rel, 0, true, node.lastModified));
                walk(join(absDir, node.name), rel, out);
            } else {
                out.add(new Packer.SourceFile(rel, node.size, false, node.lastModified));
            }
        }
    }

    @Override
    public InputStream open(String relPath) throws IOException {
        return backend.openRead(join(rootPath, relPath));
    }
}
