package io.github.saefalasalynbtel198.shcport.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Where the game's save files can be (0.9.2 fix). Before 0.9.2 the app looked only in
 * {@code drive_c/users/steamuser/Documents/Stronghold Crusader/Saves} and in the imported folder's {@code saves}; but
 * Wine names the user folder after the process's user (on the phone {@code drive_c/users/wine}, seen in the 0.9.0
 * device report) and the game runs from the private copy (D:), so Export saves could find none of the saves the game
 * actually wrote. This class looks in every place the game can write to:
 * <ul>
 * <li>{@code <prefix>/drive_c/users/<any user except Public>/(Documents|My Documents)/Stronghold Crusader/Saves};</li>
 * <li>{@code <private copy>/saves} (the game's own folder as Wine sees it, D:\saves);</li>
 * <li>{@code <imported folder>/saves} (saves brought along with the import).</li>
 * </ul>
 * Folder names are matched without regard to case, like Windows does. Read only; pure java.io.
 */
public final class SaveLocations {
    private SaveLocations() {}

    static final String[] DOCUMENTS = {"Documents", "My Documents"};
    static final String GAME_FOLDER = "Stronghold Crusader";
    static final String SAVES = "Saves";

    /** Existing folders that may hold save files, most likely first, without duplicates. */
    public static List<File> existing(File prefixDir, File privateGameDir, File importedGameDir) {
        List<File> out = new ArrayList<>();
        for (File user : users(prefixDir)) {
            for (String docs : DOCUMENTS) {
                add(out, child(child(child(user, docs), GAME_FOLDER), SAVES));
            }
        }
        add(out, child(privateGameDir, SAVES));
        add(out, child(importedGameDir, SAVES));
        return out;
    }

    /** True for a save file name (*.sav, any case). */
    public static boolean isSave(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".sav");
    }

    /** Every save file in the existing folders. */
    public static List<File> saves(File prefixDir, File privateGameDir, File importedGameDir) {
        List<File> out = new ArrayList<>();
        for (File d : existing(prefixDir, privateGameDir, importedGameDir)) {
            File[] files = d.listFiles();
            if (files == null) continue;
            Arrays.sort(files);
            for (File f : files) if (f.isFile() && isSave(f.getName())) out.add(f);
        }
        return out;
    }

    /**
     * Where imported saves go: the first existing save folder (the game uses it), or null when the game has not
     * written a save yet (then nobody can tell which folder this game version reads, so nothing is guessed).
     */
    public static File importTarget(File prefixDir, File privateGameDir, File importedGameDir) {
        // a folder that already holds saves wins over an empty one
        for (File d : existing(prefixDir, privateGameDir, importedGameDir)) {
            File[] f = d.listFiles((dir, n) -> isSave(n));
            if (f != null && f.length > 0) return d;
        }
        List<File> e = existing(prefixDir, privateGameDir, importedGameDir);
        return e.isEmpty() ? null : e.get(0);
    }

    /** Wine's user folders (drive_c/users/*) except "Public", sorted by name. */
    static List<File> users(File prefixDir) {
        List<File> out = new ArrayList<>();
        if (prefixDir == null) return out;
        File[] all = new File(prefixDir, "drive_c/users").listFiles(File::isDirectory);
        if (all == null) return out;
        Arrays.sort(all);
        for (File u : all) if (!u.getName().equalsIgnoreCase("Public")) out.add(u);
        return out;
    }

    /** The child of dir named like name (exact name first, otherwise any case), or null. */
    static File child(File dir, String name) {
        if (dir == null || !dir.isDirectory()) return null;
        File exact = new File(dir, name);
        if (exact.isDirectory()) return exact;
        String[] names = dir.list();
        if (names == null) return null;
        Arrays.sort(names);
        for (String n : names) if (n.equalsIgnoreCase(name) && new File(dir, n).isDirectory()) return new File(dir, n);
        return null;
    }

    private static void add(List<File> out, File d) {
        if (d == null || !d.isDirectory()) return;
        for (File o : out) if (o.getAbsolutePath().equals(d.getAbsolutePath())) return;
        out.add(d);
    }
}
