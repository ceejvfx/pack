package com.cjd.ziijhaypack;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * A restore target backed by a real folder on disk (java.io.File).
 * Used by the desktop proof and, on Android, for restore targets
 * picked by real path (All Files Access).
 */
public final class FilePackSink implements Packer.RestoreSink {

    private final File root;

    public FilePackSink(File root) {
        this.root = root;
    }

    private File fileFor(String relPath) {
        return new File(root, relPath.replace('/', File.separatorChar));
    }

    @Override
    public OutputStream create(String relPath) throws IOException {
        File f = fileFor(relPath);
        File parent = f.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("A folder could not be made for: " + relPath);
        }
        return new FileOutputStream(f);
    }

    @Override
    public void mkdir(String relPath) throws IOException {
        File f = fileFor(relPath);
        if (!f.exists() && !f.mkdirs() && !f.isDirectory()) {
            throw new IOException("A folder could not be made: " + relPath);
        }
    }

    @Override
    public void delete(String relPath) throws IOException {
        File f = fileFor(relPath);
        if (f.exists() && !f.delete()) {
            throw new IOException("A damaged file could not be removed: " + relPath);
        }
    }

    @Override
    public boolean exists(String relPath) {
        return fileFor(relPath).isFile();
    }
}
