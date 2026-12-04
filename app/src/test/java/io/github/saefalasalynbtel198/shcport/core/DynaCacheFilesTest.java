package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** 0.9.2: Box64 translation cache files cut short are found and removed before a launch (layout of Box64 0.3.8). */
public class DynaCacheFilesTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** A file laid out as Box64 0.3.8 writes it: header, name, block table, addresses, page padding, blocks. */
    static byte[] cacheFile(String name, long[] blocks, int locks, int unaligned, int page) {
        byte[] nm = name.getBytes(StandardCharsets.UTF_8);
        int head = 96 + nm.length + 1 + blocks.length * 24 + (locks + unaligned) * 8;
        int aligned = (head + page - 1) / page * page;
        long total = aligned;
        for (long b : blocks) total += b;
        ByteBuffer bb = ByteBuffer.allocate((int) total).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("DynaCache".getBytes(StandardCharsets.US_ASCII)).put((byte) 0);
        bb.putLong(40, page).putLong(72, 123456);
        bb.putInt(80, nm.length).putInt(84, blocks.length).putInt(88, locks).putInt(92, unaligned);
        bb.position(96);
        bb.put(nm).put((byte) 0);
        for (long b : blocks) bb.putLong(0x7f0000L).putLong(b).putLong(0);
        return bb.array();
    }

    @Test
    public void completeFileIsKeptAndItsLengthIsExact() throws Exception {
        File dir = tmp.newFolder(TranslationCache.FOLDER_NAME);
        byte[] data = cacheFile("/rt/wine/lib/wine/x86_64-unix/ntdll.so", new long[] {65536, 131072}, 1, 2, 4096);
        File f = new File(dir, "ntdll.so-1-2.box64");
        Files.write(f.toPath(), data);
        assertNull(DynaCacheFiles.problem(f));
        assertEquals(data.length, DynaCacheFiles.expectedLength(f));
        assertTrue(DynaCacheFiles.removeIncomplete(dir).isEmpty());
        assertTrue(f.exists());
    }

    @Test
    public void filesCutShortOrForeignAreRemoved() throws Exception {
        File dir = tmp.newFolder(TranslationCache.FOLDER_NAME);
        byte[] data = cacheFile("/rt/x.dll", new long[] {16384}, 0, 0, 16384);   // 16 KB pages too
        File cut = new File(dir, "cut.box64"), head = new File(dir, "head.box64"), junk = new File(dir, "junk.box64");
        Files.write(cut.toPath(), data);
        try (RandomAccessFile r = new RandomAccessFile(cut, "rw")) { r.setLength(data.length - 1); }
        Files.write(head.toPath(), java.util.Arrays.copyOf(data, 100));
        Files.write(junk.toPath(), new byte[200]);
        File other = new File(dir, "readme.txt");
        Files.write(other.toPath(), new byte[10]);
        assertTrue(DynaCacheFiles.problem(cut).startsWith("cut short"));
        assertTrue(DynaCacheFiles.problem(head).startsWith("cut short inside the header"));
        assertEquals("not a DynaCache file", DynaCacheFiles.problem(junk));
        List<String> removed = DynaCacheFiles.removeIncomplete(dir);
        assertEquals(3, removed.size());
        assertTrue(other.exists());                // only *.box64 files are judged
    }

    @Test
    public void onlyTheCacheFolderIsTouched() throws Exception {
        File dir = tmp.newFolder("game-private");
        File f = new File(dir, "x.box64");
        Files.write(f.toPath(), new byte[5]);
        assertTrue(DynaCacheFiles.removeIncomplete(dir).isEmpty());
        assertTrue(f.exists());
    }
}
