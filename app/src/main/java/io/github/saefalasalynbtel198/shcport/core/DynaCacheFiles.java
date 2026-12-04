package io.github.saefalasalynbtel198.shcport.core;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Completeness check of Box64 translation cache files (0.9.2 fix for the 0.9.1 cache experiment).
 *
 * <p>Why: Box64 0.3.8 (src/tools/env.c, ReadDynaCache) checks a cache file's signature, versions, page size and the
 * size of the program file it belongs to, then maps the cached code blocks straight from the file without checking
 * that the file really contains them. A file cut short (the game process killed while Box64 was writing it, the app
 * killed, storage full) would make Box64 map pages beyond the end of the file and crash the game at the first access
 * (SIGBUS) at every launch. The app therefore checks every cache file before a launch and removes the incomplete ones;
 * Box64 simply translates that code again.
 *
 * <p>File layout written by Box64 0.3.8 on arm64 (little-endian, LP64), DynaCacheHeader_t of 96 bytes:
 * <pre>
 *  0 char sign[10] "DynaCache\0" | 16 u64 versions | 24 cpuext | 32 dynarec_settings | 40 pagesize | 48 codesize
 * 56 map_addr | 64 map_len | 72 file_length | 80 u32 filename_length | 84 u32 nblocks | 88 u32 nLockAddresses
 * 92 u32 nUnalignedAddresses | 96 filename + '\0' | nblocks × DynaCacheBlock_t {ptr block, size_t size, size_t free}
 * (24 bytes) | (nLock + nUnaligned) × 8 | padding to pagesize | the blocks' bytes, block after block
 * </pre>
 * Only completeness and plausibility are checked here; versions and the program file are Box64's own checks.
 */
public final class DynaCacheFiles {
    private DynaCacheFiles() {}

    static final int HEADER = 96, BLOCK_ENTRY = 24;
    static final byte[] SIGN = {'D', 'y', 'n', 'a', 'C', 'a', 'c', 'h', 'e', 0};
    /** Box64 names its cache files "<program>-<hash>-<hash>.box64". */
    public static final String SUFFIX = ".box64";

    /** Null if the file is complete and plausible, otherwise why not. */
    public static String problem(File f) {
        long[] expected = new long[1];
        String why = check(f, expected);
        if (why == null && expected[0] > f.length()) return "cut short (" + f.length() + " of " + expected[0] + " bytes)";
        return why;
    }

    /** The length Box64 wrote for this file according to its own header, or -1 if the header is not plausible. */
    public static long expectedLength(File f) {
        long[] expected = new long[1];
        return check(f, expected) == null ? expected[0] : -1;
    }

    private static String check(File f, long[] expected) {
        long len = f.length();
        if (len < HEADER) return "shorter than the header (" + len + " bytes)";
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] h = new byte[HEADER];
            raf.readFully(h);
            for (int i = 0; i < SIGN.length; i++) if (h[i] != SIGN[i]) return "not a DynaCache file";
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            long pagesize = b.getLong(40);
            long nameLen = b.getInt(80) & 0xffffffffL;
            long nblocks = b.getInt(84) & 0xffffffffL;
            long nLock = b.getInt(88) & 0xffffffffL;
            long nUnaligned = b.getInt(92) & 0xffffffffL;
            if (pagesize < 4096 || pagesize > (1 << 20) || Long.bitCount(pagesize) != 1) return "implausible page size " + pagesize;
            if (nameLen == 0 || nameLen > 4096) return "implausible file name length " + nameLen;
            if (nblocks > (1 << 20) || nLock > (1 << 24) || nUnaligned > (1 << 24)) return "implausible counts";
            long head = HEADER + nameLen + 1 + nblocks * BLOCK_ENTRY + (nLock + nUnaligned) * 8;
            if (head > len) return "cut short inside the header (" + len + " of at least " + head + " bytes)";
            long aligned = (head + pagesize - 1) / pagesize * pagesize;
            long total = aligned;
            byte[] entries = new byte[(int) (nblocks * BLOCK_ENTRY)];
            raf.seek(HEADER + nameLen + 1);
            raf.readFully(entries);
            ByteBuffer e = ByteBuffer.wrap(entries).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < nblocks; i++) {
                long size = e.getLong(i * BLOCK_ENTRY + 8);
                if (size < 0 || size > (1L << 32)) return "implausible block size " + size;
                total += size;
            }
            expected[0] = total;
            return null;
        } catch (IOException ex) {
            return "unreadable: " + ex.getMessage();
        }
    }

    /**
     * Removes incomplete cache files directly in a translation cache folder (named {@link TranslationCache#FOLDER_NAME};
     * any other folder is left alone). Returns one line per removed file; empty when all are fine.
     */
    public static List<String> removeIncomplete(File dir) {
        List<String> out = new ArrayList<>();
        if (dir == null || !TranslationCache.FOLDER_NAME.equals(dir.getName())) return out;
        File[] all = dir.listFiles((d, n) -> n.endsWith(SUFFIX));
        if (all == null) return out;
        for (File f : all) {
            if (!java.nio.file.Files.isRegularFile(f.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            String why = problem(f);
            if (why != null && f.delete()) out.add(f.getName() + ": " + why);
        }
        return out;
    }
}
