package io.github.saefalasalynbtel198.shcport.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

import io.github.saefalasalynbtel198.shcport.core.SaveLocations;

/** Lists, exports and imports save games (*.sav) through the Storage Access Framework. */
public final class SaveManager {

    private final Context context;
    private final AppPaths paths;

    public SaveManager(Context context, AppPaths paths) {
        this.context = context.getApplicationContext();
        this.paths = paths;
    }

    /**
     * Folder new saves are imported into: the save folder the game already uses (0.9.2: found among every Wine user,
     * the private copy and the import), or null when the game has not written a save yet.
     */
    public File primarySaveDir() {
        return SaveLocations.importTarget(paths.prefixDir(), paths.privateGameDir(), paths.gameDir());
    }

    public List<File> listSaves() {
        return SaveLocations.saves(paths.prefixDir(), paths.privateGameDir(), paths.gameDir());
    }

    static boolean isSave(String name) {
        return SaveLocations.isSave(name);
    }

    /** Copies every save file into the chosen folder. Returns the number of files written. */
    public int exportTo(Uri treeUri) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri));
        int count = 0;
        for (File f : listSaves()) {
            Uri doc = DocumentsContract.createDocument(resolver, parent, "application/octet-stream", f.getName());
            if (doc == null) throw new IOException("Cannot create " + f.getName());
            try (InputStream in = new FileInputStream(f); OutputStream out = resolver.openOutputStream(doc)) {
                if (out == null) throw new IOException("Cannot write " + f.getName());
                copy(in, out);
            }
            count++;
        }
        return count;
    }

    /** Copies *.sav files from the chosen folder into {@link #primarySaveDir()}. Existing files are kept. */
    public int importFrom(Uri treeUri) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        File dest = primarySaveDir();
        if (dest == null) throw new IOException("the game has not saved yet, so its save folder is unknown: start the game, save once, then import");
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri));
        int count = 0;
        try (Cursor c = resolver.query(children, new String[] {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c == null) throw new IOException("Cannot list the selected folder");
            while (c.moveToNext()) {
                String name = c.getString(1);
                if (!GameImporter.isSafeName(name) || !isSave(name)) continue;
                File out = new File(dest, name);
                if (out.exists()) out = new File(dest, "imported-" + System.currentTimeMillis() + "-" + name);
                Uri doc = DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0));
                try (InputStream in = resolver.openInputStream(doc); OutputStream os = new FileOutputStream(out)) {
                    if (in == null) throw new IOException("Cannot read " + name);
                    copy(in, os);
                }
                count++;
            }
        }
        return count;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
}
