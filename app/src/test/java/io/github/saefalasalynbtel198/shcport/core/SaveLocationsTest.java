package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** 0.9.2: saves are found in Wine's real user folder, the private copy and the import (not only "steamuser"). */
public class SaveLocationsTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File dir(File base, String rel) {
        File d = new File(base, rel);
        assertTrue(d.mkdirs() || d.isDirectory());
        return d;
    }

    private static void save(File d, String name) throws Exception { Files.write(new File(d, name).toPath(), new byte[] {1, 2, 3}); }

    @Test
    public void findsSavesOfTheRealWineUser() throws Exception {
        File prefix = tmp.newFolder("prefix"), priv = tmp.newFolder("game-private"), imported = tmp.newFolder("game");
        dir(prefix, "drive_c/users/Public/Documents");
        File wine = dir(prefix, "drive_c/users/wine/Documents/Stronghold Crusader/Saves");   // as on the phone
        save(wine, "castle.sav");
        save(wine, "notes.txt");
        List<File> found = SaveLocations.saves(prefix, priv, imported);
        assertEquals(1, found.size());
        assertEquals("castle.sav", found.get(0).getName());
        assertEquals(wine, SaveLocations.importTarget(prefix, priv, imported));
    }

    @Test
    public void privateCopyImportAndAnyCaseAreSearched() throws Exception {
        File prefix = tmp.newFolder("prefix"), priv = tmp.newFolder("game-private"), imported = tmp.newFolder("game");
        File a = dir(prefix, "drive_c/users/u0_a254/My Documents/stronghold crusader/SAVES");
        File b = dir(priv, "saves");
        File c = dir(imported, "Saves");
        save(a, "one.SAV");
        save(b, "two.sav");
        save(c, "three.sav");
        List<File> dirs = SaveLocations.existing(prefix, priv, imported);
        assertEquals(3, dirs.size());
        assertEquals(3, SaveLocations.saves(prefix, priv, imported).size());
    }

    @Test
    public void importTargetPrefersAFolderWithSavesAndNeverGuesses() throws Exception {
        File prefix = tmp.newFolder("prefix"), priv = tmp.newFolder("game-private"), imported = tmp.newFolder("game");
        assertNull(SaveLocations.importTarget(prefix, priv, imported));      // the game has not saved yet
        dir(prefix, "drive_c/users/wine/Documents/Stronghold Crusader/Saves");   // empty
        File b = dir(priv, "saves");
        save(b, "two.sav");
        assertEquals(b, SaveLocations.importTarget(prefix, priv, imported));
        assertTrue(SaveLocations.isSave("X.Sav"));
        assertTrue(!SaveLocations.isSave("x.sav.bak"));
        assertEquals(0, SaveLocations.saves(null, null, null).size());
    }
}
