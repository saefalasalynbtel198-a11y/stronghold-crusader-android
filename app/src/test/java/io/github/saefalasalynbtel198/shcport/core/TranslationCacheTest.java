package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

/** Box64 translation cache folder: size limit, clearing, and that nothing outside the cache is ever deleted (0.9.1). */
public class TranslationCacheTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static File file(File dir, String name, int kib, long modified) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), new byte[kib * 1024]);
        assertTrue(f.setLastModified(modified));
        return f;
    }

    @Test
    public void limitRemovesOldestFilesDownToThreeQuarters() throws Exception {
        File dir = tmp.newFolder(TranslationCache.FOLDER_NAME);
        File a = file(dir, "a", 400, 1_000_000L), b = file(dir, "b", 400, 2_000_000L), c = file(dir, "c", 400, 3_000_000L);
        assertEquals(1200 * 1024, TranslationCache.sizeBytes(dir));
        assertTrue(TranslationCache.enforceLimit(dir, 2000 * 1024).startsWith("within the limit"));
        assertEquals(3, TranslationCache.fileCount(dir));
        // limit 1000 KiB: over it, trimmed to at most 750 KiB by removing the oldest first
        String r = TranslationCache.enforceLimit(dir, 1000 * 1024);
        assertTrue(r, r.startsWith("over the limit: removed 2 oldest"));
        assertFalse(a.exists());
        assertFalse(b.exists());
        assertTrue(c.exists());
    }

    @Test
    public void clearDeletesOnlyFilesInTheCacheFolder() throws Exception {
        File dir = tmp.newFolder(TranslationCache.FOLDER_NAME);
        file(dir, "x", 1, 1000);
        file(dir, "y", 1, 1000);
        File sub = new File(dir, "sub");
        assertTrue(sub.mkdir());
        File inner = file(sub, "keep", 1, 1000);
        assertEquals(2, TranslationCache.clear(dir));
        assertTrue(inner.exists());                // sub-folders are left alone
        assertEquals(0, TranslationCache.fileCount(dir));
    }

    @Test
    public void refusesAnyOtherFolder() throws Exception {
        File other = tmp.newFolder("game-private");
        File f = file(other, "Stronghold Crusader.exe", 1, 1000);
        assertEquals(0, TranslationCache.clear(other));
        assertTrue(TranslationCache.enforceLimit(other, 0).startsWith("within the limit"));
        assertTrue(f.exists());
        assertEquals(0, TranslationCache.sizeBytes(new File(tmp.getRoot(), "missing")));
    }

    @Test
    public void limits() {
        assertEquals(512, TranslationCache.validLimitMb(512));
        assertEquals(128, TranslationCache.validLimitMb(128));
        assertEquals(TranslationCache.DEFAULT_LIMIT_MB, TranslationCache.validLimitMb(77));
        assertEquals("0 file(s), 0.0 MB", TranslationCache.summary(new File(tmp.getRoot(), TranslationCache.FOLDER_NAME)));
    }
}
