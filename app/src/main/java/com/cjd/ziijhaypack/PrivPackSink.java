package com.cjd.ziijhaypack;

import java.io.IOException;
import java.io.OutputStream;

/**
 * A restore target backed by a {@link PrivBackend} rooted at one
 * absolute folder — for example Android/obb itself (with the game's
 * package folder as the inner path), reached as root or through
 * Shizuku, so a pack can be put back exactly where the game
 * expects it even on newer Android.
 */
public final class PrivPackSink implements Packer.RestoreSink {

    private final PrivBackend backend;
    private final String rootPath;

    public PrivPackSink(PrivBackend backend, String rootPath) {
        this.backend = backend;
        this.rootPath = PrivPackSource.stripTrailingSlash(rootPath);
    }

    @Override
    public OutputStream create(String relPath) throws IOException {
        return backend.openWrite(PrivPackSource.join(rootPath, relPath));
    }

    @Override
    public void mkdir(String relPath) throws IOException {
        backend.mkdirs(PrivPackSource.join(rootPath, relPath));
    }

    @Override
    public void delete(String relPath) throws IOException {
        backend.delete(PrivPackSource.join(rootPath, relPath));
    }

    @Override
    public boolean exists(String relPath) throws IOException {
        return backend.exists(PrivPackSource.join(rootPath, relPath));
    }
}
