package io.github.saefalasalynbtel198.shcport.core;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Box64 translation cache folder of the DynaCache experiment (0.9.1): size, size limit and clearing. Box64 itself
 * lets the cache grow without limit, so before each launch the app trims it: when it is over the limit, the least
 * recently written files are deleted until it is at most three quarters of the limit. Only regular files directly in
 * a folder named {@link #FOLDER_NAME} are ever deleted (symbolic links and sub-folders are left alone), so a wrong
 * path can never remove the game copy, the runtime or saves.
 */
public final class TranslationCache {
    private TranslationCache() {}

    public static final String FOLDER_NAME = "box64-cache";
    public static final int[] LIMITS_MB = {128, 256, 512, 1024};
    public static final int DEFAULT_LIMIT_MB = 512;

    public static int validLimitMb(int mb) {
        for (int l : LIMITS_MB) if (l == mb) return mb;
        return DEFAULT_LIMIT_MB;
    }

    private static List<File> files(File dir) {
        List<File> out = new ArrayList<>();
        if (dir == null || !FOLDER_NAME.equals(dir.getName())) return out;
        File[] all = dir.listFiles();
        if (all == null) return out;
        for (File f : all) if (Files.isRegularFile(f.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) out.add(f);
        return out;
    }

    public static long sizeBytes(File dir) {
        long n = 0;
        for (File f : files(dir)) n += f.length();
        return n;
    }

    public static int fileCount(File dir) { return files(dir).size(); }

    public static String summary(File dir) {
        return String.format(Locale.ROOT, "%d file(s), %.1f MB", fileCount(dir), sizeBytes(dir) / 1048576.0);
    }

    /** Trims the cache to the limit (see the class comment); returns what was done, for the session log. */
    public static String enforceLimit(File dir, long limitBytes) {
        List<File> fs = files(dir);
        long size = 0;
        for (File f : fs) size += f.length();
        if (size <= limitBytes) return "within the limit (" + summary(dir) + ")";
        fs.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long target = limitBytes / 4 * 3;
        int removed = 0;
        for (File f : fs) {
            if (size <= target) break;
            long len = f.length();
            if (f.delete()) {
                size -= len;
                removed++;
            }
        }
        return "over the limit: removed " + removed + " oldest file(s), now " + summary(dir);
    }

    /** Deletes every cache file; returns the number deleted. */
    public static int clear(File dir) {
        int n = 0;
        for (File f : files(dir)) if (f.delete()) n++;
        return n;
    }
}
