package com.cjd.ziijhaypack;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A pack source made of TWO folders, for a game that keeps files
 * in both Android/obb and Android/data: the two are packed into
 * one archive. Every path from the first folder is prefixed
 * "obb/&lt;package&gt;/" and every path from the second with
 * "data/&lt;package&gt;/", so the pack's list says plainly which
 * half each file came from — and {@link SplitSink} can route the
 * files back to the matching folder on restore.
 *
 * Pure Java: the two halves can be any {@link Packer.Source}
 * (plain folders, picker grants, the root / Shizuku helper).
 */
public final class CombinedSource implements Packer.Source {

    private final Packer.Source first;
    private final String firstPrefix;
    private final Packer.Source second;
    private final String secondPrefix;

    public CombinedSource(Packer.Source first, String firstPrefix,
                          Packer.Source second, String secondPrefix) {
        this.first = first;
        this.firstPrefix = firstPrefix;
        this.second = second;
        this.secondPrefix = secondPrefix;
    }

    /** The game combination: its obb folder and its data folder. */
    public static CombinedSource of(Packer.Source obbSource, Packer.Source dataSource,
                                    String packageName) {
        return new CombinedSource(obbSource, "obb/" + packageName + "/",
                dataSource, "data/" + packageName + "/");
    }

    @Override
    public List<Packer.SourceFile> list() throws IOException {
        List<Packer.SourceFile> out = new ArrayList<>();
        addAll(first, firstPrefix, out);
        addAll(second, secondPrefix, out);
        return out;
    }

    private static void addAll(Packer.Source source, String prefix,
                               List<Packer.SourceFile> out) throws IOException {
        for (Packer.SourceFile f : source.list()) {
            out.add(new Packer.SourceFile(prefix + f.relPath, f.size,
                    f.directory, f.lastModified));
        }
    }

    @Override
    public InputStream open(String relPath) throws IOException {
        if (relPath.startsWith(firstPrefix)) {
            return first.open(relPath.substring(firstPrefix.length()));
        }
        if (relPath.startsWith(secondPrefix)) {
            return second.open(relPath.substring(secondPrefix.length()));
        }
        throw new IOException("A file is not in either game folder: " + relPath);
    }
}
