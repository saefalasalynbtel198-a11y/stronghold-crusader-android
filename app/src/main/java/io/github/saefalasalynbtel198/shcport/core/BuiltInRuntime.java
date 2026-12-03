package io.github.saefalasalynbtel198.shcport.core;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Prepares the runtime package built into the APK (0.8.0) in the app's private storage, and tells whether a
 * prepared runtime can be used. Pure Java (no Android), so the whole life cycle is unit-tested.
 *
 * <p>Preparation, never touching anything outside {@code runtime}, {@code runtime.staging} and
 * {@code runtime.previous} under the internal root (the game copy, Wine prefix and settings live elsewhere):
 * <ol>
 * <li>recover from an interrupted earlier attempt ({@link #recover});</li>
 * <li>check free space (the unpacked size is known from the index);</li>
 * <li>verify the SHA-256 of the whole embedded payload before writing anything;</li>
 * <li>extract it into {@code runtime.staging}: every path checked (no absolute paths, "..", or escapes), every
 * file's size and SHA-256 compared with the index, unknown, duplicate or missing files rejected;</li>
 * <li>configure with the existing code: manifest symlinks and executable bits ({@link RuntimeArchive#applyManifest}),
 * Box64's ELF interpreter pointed at the packaged glibc loader at its final path ({@link ElfInterp});</li>
 * <li>activate by renames: {@code runtime} → {@code runtime.previous}, {@code runtime.staging} → {@code runtime};</li>
 * <li>run the self-checks on the activated runtime; on failure restore the previous runtime;</li>
 * <li>write the marker {@value #MARKER} (atomically), the only thing that makes the runtime "ready";</li>
 * <li>delete {@code runtime.previous}.</li>
 * </ol>
 */
public final class BuiltInRuntime {
    public static final String MARKER = ".shc-runtime-ready";
    static final long SPACE_MARGIN = 64L << 20;

    public enum Stage {
        CHECKING("Checking storage…"), VERIFYING_PAYLOAD("Verifying the built-in runtime package…"),
        EXTRACTING("Extracting runtime files…"), CONFIGURING("Configuring runtime…"),
        CHECKING_RUNTIME("Running runtime checks…"), ACTIVATING("Activating runtime…"), READY("Runtime ready.");

        public final String message;

        Stage(String message) { this.message = message; }
    }

    public interface Progress {
        void update(Stage stage, String detail, int percent);
    }

    /** Opens the embedded payload (a fresh stream each time). */
    public interface Source {
        InputStream open() throws IOException;
    }

    /** Runs the runtime's own checks on the activated runtime; returns a summary, throws if a required check fails. */
    public interface SelfCheck {
        String run(RuntimeLayout runtime) throws IOException;
    }

    /** Free bytes in the internal storage. */
    public interface FreeSpace {
        long bytes();
    }

    private final File internalRoot;
    private final File target, staging, previous;

    public BuiltInRuntime(File internalRoot) {
        this.internalRoot = internalRoot;
        this.target = new File(internalRoot, "runtime");
        this.staging = new File(internalRoot, "runtime.staging");
        this.previous = new File(internalRoot, "runtime.previous");
    }

    public File target() { return target; }

    // ------------------------------------------------------------------------------------------------- status

    /**
     * READY: the built-in runtime, verified and checked. UNCHECKED: verified but its checks were skipped (debug test
     * on a non-arm64 emulator; it cannot run there). OTHER_RUNTIME: a runtime installed by hand, left alone.
     */
    public enum State { READY, UNCHECKED, OTHER_RUNTIME, NEEDS_PREPARATION }

    public static final class Status {
        public final State state;
        public final String detail;
        public final Marker marker;

        Status(State state, String detail, Marker marker) {
            this.state = state;
            this.detail = detail;
            this.marker = marker;
        }

        @Override
        public String toString() { return state + ": " + detail; }
    }

    /**
     * Quick check for every app start (no hashing): the marker must name the embedded payload, and the key files
     * must be there with the sizes the index lists. A runtime installed by hand (Runtime → Install…) is left alone.
     */
    public Status status(RuntimeIndex embedded) {
        RuntimeLayout rt = new RuntimeLayout(target);
        Marker m = Marker.read(new File(target, MARKER));
        if (!target.isDirectory()) return new Status(State.NEEDS_PREPARATION, "not installed", null);
        if (m == null) {
            if (rt.looksInstalled()) return new Status(State.NEEDS_PREPARATION, "a runtime without a ready marker (unverified or interrupted)", null);
            return new Status(State.NEEDS_PREPARATION, "incomplete runtime folder", null);
        }
        if (m.source.equals("manual")) {
            return rt.looksInstalled() ? new Status(State.OTHER_RUNTIME, "runtime " + m.version + " installed by hand", m)
                    : new Status(State.NEEDS_PREPARATION, "the hand-installed runtime is incomplete", m);
        }
        if (embedded == null) return new Status(State.OTHER_RUNTIME, "runtime " + m.version + " (this app has no built-in runtime)", m);
        if (!m.payloadSha256.equals(embedded.payloadSha256)) {
            return new Status(State.NEEDS_PREPARATION, "installed runtime " + m.version + " differs from the built-in " + embedded.version, m);
        }
        String problem = keyFilesProblem(rt, embedded);
        if (problem != null) return new Status(State.NEEDS_PREPARATION, problem, m);
        if (m.checks.startsWith("skipped")) return new Status(State.UNCHECKED, "runtime " + m.version + " extracted and verified; " + m.checks, m);
        if (!m.checks.equals("passed")) return new Status(State.NEEDS_PREPARATION, "runtime checks did not pass", m);
        return new Status(State.READY, "runtime " + m.version + " ready (" + m.files + " files verified at installation)", m);
    }

    private static String keyFilesProblem(RuntimeLayout rt, RuntimeIndex idx) {
        String[] key = {"lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", "bin/box64", "wine/bin/wine", "x11/Xvfb", "cnc-ddraw/ddraw.dll",
                "win/shc-gui-smoke.exe", "RUNTIME_VERSION"};
        for (String k : key) {
            RuntimeIndex.Entry e = idx.files.get(k);
            if (e == null) continue;                    // not in this runtime (a test runtime)
            File f = new File(rt.root, k);
            if (!f.isFile()) return "missing " + k;
            if (f.length() != e.size) return "changed size: " + k;
        }
        return null;
    }

    // -------------------------------------------------------------------------------------------- preparation

    /**
     * Cleans up after an interrupted attempt. A staging folder is removed. A previous runtime is put back when the
     * new one was not finished (no ready marker), and removed when it was. Never touches anything else.
     */
    public List<String> recover() throws IOException {
        List<String> done = new ArrayList<>();
        if (exists(staging)) {
            deleteTree(staging);
            done.add("removed an unfinished extraction");
        }
        if (exists(previous)) {
            boolean currentReady = Marker.read(new File(target, MARKER)) != null;
            if (!exists(target)) {
                rename(previous, target);
                done.add("restored the previous runtime (activation was interrupted)");
            } else if (currentReady) {
                deleteTree(previous);
                done.add("removed the replaced runtime");
            } else {
                deleteTree(target);
                rename(previous, target);
                done.add("restored the previous runtime (the new one was not finished)");
            }
        }
        return done;
    }

    /** Prepares the embedded runtime; returns the marker written. Blocking; call from a background thread. */
    public Marker prepare(Source source, RuntimeIndex idx, FreeSpace free, SelfCheck check, Progress progress) throws IOException {
        progress.update(Stage.CHECKING, "", 0);
        recover();
        long need = idx.totalBytes + SPACE_MARGIN;
        long have = free.bytes();
        if (have >= 0 && have < need) {
            throw new IOException(String.format(Locale.ROOT, "Not enough free storage: the runtime needs about %d MB, %d MB are free. "
                    + "Free some space and tap Retry.", (need + (1 << 20) - 1) >> 20, have >> 20));
        }

        // 1. the whole payload, before anything is written
        progress.update(Stage.VERIFYING_PAYLOAD, "", 1);
        MessageDigest md = RuntimeIndex.digest();
        long size = 0;
        byte[] buf = new byte[1 << 17];
        try (InputStream in = source.open()) {
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
                size += n;
                if (idx.payloadSize > 0 && (size & ((8 << 20) - 1)) < n) {
                    progress.update(Stage.VERIFYING_PAYLOAD, (size >> 20) + " MB", 1 + (int) (14 * size / idx.payloadSize));
                }
            }
        }
        String sha = RuntimeIndex.hex(md.digest());
        if (size != idx.payloadSize || !sha.equals(idx.payloadSha256)) {
            throw new IOException("The built-in runtime package is damaged (SHA-256 " + sha + ", " + size + " bytes; expected "
                    + idx.payloadSha256 + ", " + idx.payloadSize + " bytes). Reinstall the app.");
        }

        // 2. extraction with per-file verification
        try {
            RuntimeArchive.Manifest manifest = extractVerified(source, staging, idx, progress);
            // 3. configuration, as the manual installer does
            progress.update(Stage.CONFIGURING, "symlinks and executable files", 86);
            RuntimeArchive.applyManifest(staging, manifest);
            RuntimeLayout finalLayout = new RuntimeLayout(target);
            File box64 = new File(staging, "bin/box64");
            String patchedSha = "";
            if (box64.isFile() && ElfInterp.read(box64).startsWith(ElfInterp.PLACEHOLDER_PREFIX)) {
                progress.update(Stage.CONFIGURING, "linking Box64 to the packaged glibc loader", 87);
                ElfInterp.patch(box64, finalLayout.loader().getPath());
                if (!ElfInterp.read(box64).equals(finalLayout.loader().getPath())) throw new IOException("Box64 loader link did not take");
                patchedSha = RuntimeIndex.sha256(box64);
            }
            for (String x : manifest.executables) {
                if (!new File(staging, x).canExecute()) throw new IOException("Not executable after configuration: " + x);
            }
            for (Map.Entry<String, String> l : manifest.symlinks.entrySet()) {
                Path link = new File(staging, l.getKey()).toPath();
                if (!Files.isSymbolicLink(link) || !Files.readSymbolicLink(link).toString().equals(l.getValue())) {
                    throw new IOException("Symlink not created as listed: " + l.getKey());
                }
            }

            // 4. activation (renames), checks on the final path, marker
            progress.update(Stage.ACTIVATING, "", 88);
            if (exists(previous)) deleteTree(previous);
            boolean hadOld = exists(target);
            if (hadOld) rename(target, previous);
            try {
                rename(staging, target);
            } catch (IOException e) {
                if (hadOld) rename(previous, target);
                throw e;
            }
            String checks;
            try {
                progress.update(Stage.CHECKING_RUNTIME, "", 90);
                checks = check.run(finalLayout);
            } catch (IOException | RuntimeException e) {
                deleteTree(target);
                if (hadOld) rename(previous, target);
                throw new IOException("Runtime checks failed: " + e.getMessage()
                        + (hadOld ? " (the previous runtime was kept)" : ""), e);
            }
            Marker m = new Marker(idx.version, idx.payloadSha256, idx.files.size(), idx.totalBytes, patchedSha,
                    checks == null ? "passed" : checks.startsWith("skipped") ? checks : "passed", "embedded",
                    System.currentTimeMillis());
            m.write(new File(target, MARKER));
            if (exists(previous)) deleteTree(previous);
            progress.update(Stage.READY, idx.version, 100);
            return m;
        } finally {
            if (exists(staging)) {
                try {
                    deleteTree(staging);
                } catch (IOException ignored) {
                    // removed by recover() next time
                }
            }
        }
    }

    /** Streams the payload into {@code dest}; every file checked against the index. Returns the runtime manifest. */
    RuntimeArchive.Manifest extractVerified(Source source, File dest, RuntimeIndex idx, Progress progress) throws IOException {
        if (exists(dest)) deleteTree(dest);
        if (!dest.mkdirs()) throw new IOException("Cannot create " + dest);
        File root = dest.getCanonicalFile();
        Set<String> seen = new HashSet<>();
        RuntimeArchive.Manifest manifest = null;
        long written = 0;
        int lastPct = -1;
        byte[] buf = new byte[1 << 17];
        try (ZipInputStream zin = new ZipInputStream(source.open())) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String name = e.getName();
                if (name.endsWith("/")) {
                    File d = RuntimeArchive.inside(root, RuntimeArchive.checkRelative(name.substring(0, name.length() - 1)));
                    if (!d.isDirectory() && !d.mkdirs()) throw new IOException("Cannot create " + d);
                    continue;
                }
                String rel = RuntimeArchive.checkRelative(name);
                RuntimeIndex.Entry want = idx.files.get(rel);
                if (want == null) throw new IOException("Unexpected file in the runtime package: " + rel);
                if (!seen.add(rel)) throw new IOException("Duplicate file in the runtime package: " + rel);
                MessageDigest md = RuntimeIndex.digest();
                long size = 0;
                boolean isManifest = rel.equals(RuntimeArchive.MANIFEST_NAME);
                ByteArrayOutputStream manifestBytes = isManifest ? new ByteArrayOutputStream() : null;
                File out = isManifest ? null : RuntimeArchive.inside(root, rel);
                if (out != null) {
                    File parent = out.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create " + parent);
                    if (out.exists() || Files.isSymbolicLink(out.toPath())) throw new IOException("Path written twice: " + rel);
                }
                try (OutputStream os = out == null ? null : new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) {      // ZipInputStream also checks each entry's CRC
                        size += n;
                        if (size > want.size) throw new IOException("File larger than listed: " + rel);
                        md.update(buf, 0, n);
                        if (os != null) os.write(buf, 0, n);
                        else {
                            manifestBytes.write(buf, 0, n);
                            if (manifestBytes.size() > (4 << 20)) throw new IOException("Manifest too large");
                        }
                    }
                }
                String sha = RuntimeIndex.hex(md.digest());
                if (size != want.size || !sha.equals(want.sha256)) {
                    throw new IOException("File does not match the runtime index: " + rel + " (" + size + " bytes, SHA-256 " + sha + ")");
                }
                if (isManifest) manifest = RuntimeArchive.Manifest.parse(new String(manifestBytes.toByteArray(), StandardCharsets.UTF_8));
                written += size;
                int pct = idx.totalBytes > 0 ? (int) (70 * written / idx.totalBytes) : 70;
                if (pct != lastPct) {
                    lastPct = pct;
                    progress.update(Stage.EXTRACTING, (written >> 20) + " of " + (idx.totalBytes >> 20) + " MB", 15 + pct);
                }
            }
        }
        if (seen.size() != idx.files.size()) {
            List<String> missing = new ArrayList<>();
            for (String p : idx.files.keySet()) if (!seen.contains(p)) missing.add(p);
            throw new IOException("Runtime package incomplete: " + missing.size() + " file(s) missing, e.g. " + missing.get(0));
        }
        if (manifest == null) throw new IOException("Runtime manifest missing");
        if (!manifest.version.equals(idx.version)) throw new IOException("Runtime manifest version " + manifest.version + " ≠ index " + idx.version);
        for (String l : manifest.symlinks.keySet()) if (idx.files.containsKey(l)) throw new IOException("Entry is also declared as symlink: " + l);
        return manifest;
    }

    // ---------------------------------------------------------------------------------------- full verification

    /**
     * Re-checks every file of the installed runtime against the index (sizes, SHA-256; Box64 against the hash
     * recorded after its loader link), the symlinks and the executable bits. Returns the problems (empty = OK).
     * Slow (reads everything); for Diagnostics.
     */
    public List<String> verifyInstalled(RuntimeIndex idx, Progress progress) throws IOException {
        List<String> problems = new ArrayList<>();
        Marker m = Marker.read(new File(target, MARKER));
        if (m == null) problems.add("no ready marker");
        long done = 0;
        int last = -1;
        for (Map.Entry<String, RuntimeIndex.Entry> en : idx.files.entrySet()) {
            String rel = en.getKey();
            if (rel.equals(RuntimeArchive.MANIFEST_NAME)) continue;
            File f = new File(target, rel);
            if (!f.isFile()) {
                problems.add("missing: " + rel);
                continue;
            }
            String want = rel.equals("bin/box64") && m != null && !m.box64Sha256.isEmpty() ? m.box64Sha256 : en.getValue().sha256;
            if (f.length() != en.getValue().size) problems.add("size differs: " + rel);
            else if (!RuntimeIndex.sha256(f).equals(want)) problems.add("content differs: " + rel);
            done += en.getValue().size;
            int pct = idx.totalBytes > 0 ? (int) (100 * done / idx.totalBytes) : 100;
            if (pct != last && progress != null) {
                last = pct;
                progress.update(Stage.CHECKING_RUNTIME, "verified " + (done >> 20) + " MB", pct);
            }
            if (problems.size() > 50) break;
        }
        return problems;
    }

    // ------------------------------------------------------------------------------------------------- marker

    /** The ready marker: written last, only after verification, activation and the runtime checks. */
    public static final class Marker {
        public final String version, payloadSha256, box64Sha256, checks, source;
        public final int files;
        public final long bytes, installedMs;

        public Marker(String version, String payloadSha256, int files, long bytes, String box64Sha256, String checks, String source,
                      long installedMs) {
            this.version = version;
            this.payloadSha256 = payloadSha256;
            this.files = files;
            this.bytes = bytes;
            this.box64Sha256 = box64Sha256 == null ? "" : box64Sha256;
            this.checks = checks;
            this.source = source;
            this.installedMs = installedMs;
        }

        String text() {
            return "format\t1\nversion\t" + version + "\npayload\t" + payloadSha256 + "\nfiles\t" + files + "\t" + bytes
                    + "\nbox64\t" + box64Sha256 + "\nchecks\t" + checks + "\nsource\t" + source + "\ninstalled\t" + installedMs + "\n";
        }

        /** Written to a temporary file and renamed, so a marker is never half written. */
        public void write(File f) throws IOException {
            File tmp = new File(f.getPath() + ".tmp");
            try (OutputStream o = new FileOutputStream(tmp)) {
                o.write(text().getBytes(StandardCharsets.UTF_8));
                o.flush();
                if (o instanceof FileOutputStream) ((FileOutputStream) o).getFD().sync();
            }
            if (!tmp.renameTo(f)) throw new IOException("Cannot write " + f);
        }

        /** null if missing or unreadable. */
        public static Marker read(File f) {
            if (!f.isFile()) return null;
            try {
                Map<String, String[]> v = new LinkedHashMap<>();
                BufferedReader r = new BufferedReader(new StringReader(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t", -1);
                    v.put(p[0], p);
                }
                if (!"1".equals(v.get("format")[1])) return null;
                String[] files = v.get("files");
                return new Marker(v.get("version")[1], v.get("payload")[1], Integer.parseInt(files[1]), Long.parseLong(files[2]),
                        v.get("box64")[1], v.get("checks")[1], v.get("source")[1], Long.parseLong(v.get("installed")[1]));
            } catch (Exception e) {
                return null;
            }
        }

        public String describe() {
            return String.format(Locale.ROOT, "runtime %s (%s), payload SHA-256 %s, %d files, %d MB, checks %s", version, source,
                    payloadSha256, files, bytes >> 20, checks);
        }
    }

    // -------------------------------------------------------------------------------------------------- files

    private static boolean exists(File f) {
        return f.exists() || Files.isSymbolicLink(f.toPath());
    }

    private static void rename(File from, File to) throws IOException {
        if (!from.renameTo(to)) throw new IOException("Cannot rename " + from.getName() + " to " + to.getName());
    }

    /** Deletes a tree without following symlinks (a link is removed, never its target). */
    private void deleteTree(File f) throws IOException {
        File parent = f.getAbsoluteFile().getParentFile();
        if (parent == null || !parent.getCanonicalPath().equals(internalRoot.getCanonicalPath())) {
            throw new IOException("Refusing to delete outside the app's storage: " + f);
        }
        deleteNoFollow(f.toPath());
    }

    private static void deleteNoFollow(Path p) throws IOException {
        if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            try (java.util.stream.Stream<Path> s = Files.list(p)) {
                for (Path c : (Iterable<Path>) s::iterator) deleteNoFollow(c);
            }
        }
        Files.deleteIfExists(p);
    }
}
