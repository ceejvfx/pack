package com.cjd.ziijhaypack;

import java.io.IOException;
import java.io.OutputStream;

/**
 * The restore side of {@link CombinedSource}: a sink that routes
 * every path by its first folder — "obb/…" goes to the obb sink,
 * "data/…" to the data sink — with that first folder stripped, so
 * a pack made from a game's two folders lands back in both.
 *
 * The two sinks are built exactly like single-folder restore
 * sinks (rooted at the kind's folder, e.g. Android/obb itself):
 * the paths they receive still carry the game's package folder,
 * e.g. "com.example.game/main.obb".
 */
public final class SplitSink implements Packer.RestoreSink {

    private final Packer.RestoreSink obbSink;
    private final Packer.RestoreSink dataSink;

    public SplitSink(Packer.RestoreSink obbSink, Packer.RestoreSink dataSink) {
        this.obbSink = obbSink;
        this.dataSink = dataSink;
    }

    /** The sink for a path, or null when its first folder is
     *  neither "obb" nor "data". */
    private Packer.RestoreSink route(String relPath) {
        if (relPath.startsWith("obb/")) return obbSink;
        if (relPath.startsWith("data/")) return dataSink;
        return null;
    }

    private static String rest(String relPath) {
        int slash = relPath.indexOf('/');
        return slash < 0 ? "" : relPath.substring(slash + 1);
    }

    @Override
    public OutputStream create(String relPath) throws IOException {
        Packer.RestoreSink sink = route(relPath);
        if (sink == null || rest(relPath).isEmpty()) {
            throw new IOException("A file does not say which game folder it belongs to: "
                    + relPath);
        }
        return sink.create(rest(relPath));
    }

    @Override
    public void mkdir(String relPath) throws IOException {
        Packer.RestoreSink sink = route(relPath);
        if (sink == null) return;
        String rest = rest(relPath);
        if (!rest.isEmpty()) sink.mkdir(rest);
    }

    @Override
    public void delete(String relPath) throws IOException {
        Packer.RestoreSink sink = route(relPath);
        if (sink == null) return;
        String rest = rest(relPath);
        if (!rest.isEmpty()) sink.delete(rest);
    }

    @Override
    public boolean exists(String relPath) throws IOException {
        Packer.RestoreSink sink = route(relPath);
        if (sink == null) return false;
        String rest = rest(relPath);
        return !rest.isEmpty() && sink.exists(rest);
    }
}
