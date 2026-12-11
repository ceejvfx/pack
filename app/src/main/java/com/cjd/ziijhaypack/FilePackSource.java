package com.cjd.ziijhaypack;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A pack source backed by a real folder on disk (java.io.File).
 * Used by the desktop proof and, on Android, when the user has
 * allowed All Files Access and picks a folder by its real path.
 */
public final class FilePackSource implements Packer.Source {

    private final File root;

    public FilePackSource(File root) {
        this.root = root;
    }

    public File root() {
        return root;
    }

    @Override
    public List<Packer.SourceFile> list() throws IOException {
        if (!root.isDirectory()) {
            throw new IOException("The folder could not be found.");
        }
        List<Packer.SourceFile> out = new ArrayList<>();
        walk(root, "", out, new java.util.HashSet<>(), 0);
        return out;
    }

    private void walk(File dir, String prefix, List<Packer.SourceFile> out,
                      java.util.Set<String> visitedDirs, int depth) throws IOException {
        if (depth > 64) {
            throw new IOException("A folder is nested too deeply to pack safely: "
                    + prefix);
        }
        String canonical;
        try {
            canonical = dir.getCanonicalPath();
        } catch (IOException e) {
            canonical = dir.getAbsolutePath();
        }
        if (!visitedDirs.add(canonical)) {
            // A linked folder pointing back at itself would
            // otherwise walk forever (and crash the app).
            throw new IOException("A folder links back into itself, so it "
                    + "cannot be packed safely: " + prefix);
        }
        File[] children = dir.listFiles();
        if (children == null) {
            // Never silently leave a folder's files out of a pack
            // that will be called complete.
            throw new IOException("A folder could not be read: "
                    + (prefix.isEmpty() ? dir.getName() : prefix));
        }
        for (File child : children) {
            String rel = prefix.isEmpty() ? child.getName() : prefix + "/" + child.getName();
            if (child.isDirectory()) {
                out.add(new Packer.SourceFile(rel, 0, true, child.lastModified()));
                walk(child, rel, out, visitedDirs, depth + 1);
            } else if (child.isFile()) {
                out.add(new Packer.SourceFile(rel, child.length(), false, child.lastModified()));
            }
        }
    }

    @Override
    public InputStream open(String relPath) throws IOException {
        return new FileInputStream(new File(root, relPath.replace('/', File.separatorChar)));
    }
}
