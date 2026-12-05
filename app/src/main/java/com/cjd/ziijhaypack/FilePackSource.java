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
        walk(root, "", out);
        return out;
    }

    private void walk(File dir, String prefix, List<Packer.SourceFile> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = prefix.isEmpty() ? child.getName() : prefix + "/" + child.getName();
            if (child.isDirectory()) {
                out.add(new Packer.SourceFile(rel, 0, true, child.lastModified()));
                walk(child, rel, out);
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
