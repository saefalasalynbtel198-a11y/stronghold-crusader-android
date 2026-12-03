import io.github.saefalasalynbtel198.shcport.core.ElfInterp;
import io.github.saefalasalynbtel198.shcport.core.RuntimeArchive;
import io.github.saefalasalynbtel198.shcport.core.RuntimeLayout;

import java.io.File;

/**
 * CI helper: extracts a runtime package with the app's own extractor (core/RuntimeArchive.java).
 * With a third argument "patch-interp" it also sets Box64's ELF interpreter to the packaged loader,
 * exactly as the app's installer does (core/ElfInterp.java), so Box64 can be executed directly.
 */
public final class ExtractRuntime {
    public static void main(String[] args) throws Exception {
        File target = new File(args[1]);
        if (args.length > 3 && "builtin".equals(args[2])) {
            // 0.8.0: the app's built-in runtime path (index, payload SHA-256, per-file verification, staged activation)
            File zip = new File(args[0]);
            String index = io.github.saefalasalynbtel198.shcport.core.RuntimeIndex.fromZip(zip, "shc-runtime.zip", args[3]);
            io.github.saefalasalynbtel198.shcport.core.RuntimeIndex idx = io.github.saefalasalynbtel198.shcport.core.RuntimeIndex.parse(index);
            if (!target.getName().equals("runtime")) throw new IllegalArgumentException("target must be <dir>/runtime");
            io.github.saefalasalynbtel198.shcport.core.BuiltInRuntime b =
                    new io.github.saefalasalynbtel198.shcport.core.BuiltInRuntime(target.getAbsoluteFile().getParentFile());
            long t0 = System.currentTimeMillis();
            io.github.saefalasalynbtel198.shcport.core.BuiltInRuntime.Marker m = b.prepare(() -> new java.io.FileInputStream(zip), idx,
                    () -> -1, r -> "skipped (CI: the steps that follow run this runtime)", (st, d, p) -> { });
            System.out.println("built-in path: " + idx.describe());
            System.out.println("prepared in " + (System.currentTimeMillis() - t0) + " ms: " + m.describe());
            java.util.List<String> problems = b.verifyInstalled(idx, null);
            System.out.println("full verification: " + (problems.isEmpty() ? "all " + idx.files.size() + " files match" : problems));
            if (!problems.isEmpty()) System.exit(1);
            System.out.println("box64 PT_INTERP = " + ElfInterp.read(new RuntimeLayout(target).box64()));
            return;
        }
        RuntimeArchive.Manifest m = RuntimeArchive.extract(new File(args[0]), target, null);
        System.out.println("extracted runtime " + m.version + ": " + m.executables.size()
                + " executables, " + m.symlinks.size() + " symlinks");
        if (args.length > 2 && "patch-interp".equals(args[2])) {
            RuntimeLayout rt = new RuntimeLayout(target);
            ElfInterp.patch(rt.box64(), rt.loader().getPath());
            System.out.println("box64 PT_INTERP = " + ElfInterp.read(rt.box64()));
        }
    }
}
