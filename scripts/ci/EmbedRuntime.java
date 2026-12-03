import io.github.saefalasalynbtel198.shcport.core.RuntimeIndex;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * CI: puts the verified runtime package into the APK's generated assets (0.8.0), unchanged:
 *   EmbedRuntime <runtime.zip> <expected sha256> <expected size> <assets dir>
 * writes &lt;assets&gt;/runtime/shc-runtime.zip (byte-identical copy) and &lt;assets&gt;/runtime/shc-runtime.index (sizes
 * and SHA-256 of every file, made by the app's own code). Fails unless the zip is exactly the pinned one, every
 * entry reads back with a correct CRC and its manifest is valid.
 */
public final class EmbedRuntime {
    public static void main(String[] a) throws Exception {
        File zip = new File(a[0]);
        String sha = a[1];
        long size = Long.parseLong(a[2]);
        if (zip.length() != size) throw new IllegalStateException("runtime package is " + zip.length() + " bytes, expected " + size);
        String index = RuntimeIndex.fromZip(zip, "shc-runtime.zip", sha);
        RuntimeIndex idx = RuntimeIndex.parse(index);
        File dir = new File(a[3], "runtime");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("cannot create " + dir);
        File out = new File(dir, "shc-runtime.zip");
        Files.copy(zip.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!RuntimeIndex.sha256(out).equals(sha)) throw new IllegalStateException("copy differs from the verified package");
        Files.write(new File(dir, "shc-runtime.index").toPath(), index.getBytes(StandardCharsets.UTF_8));
        System.out.println("embedded " + idx.describe());
    }
}
