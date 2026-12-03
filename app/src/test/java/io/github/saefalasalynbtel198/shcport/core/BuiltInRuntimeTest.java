package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The built-in runtime's whole life cycle (0.8.0) with a small runtime package of the same shape as r6: first
 * preparation, reuse, damaged payload, missing/extra/changed files, unsafe paths, low storage, interruptions at
 * every stage, failed checks with rollback, a new built-in version, and the game copy, prefix and settings untouched.
 */
public class BuiltInRuntimeTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    static final String PLACEHOLDER = ElfInterp.PLACEHOLDER_PREFIX + "_______________________________________________";

    /** A minimal 64-bit ELF with a PT_INTERP segment holding the CI placeholder (like the packaged Box64). */
    static byte[] elf() {
        ByteBuffer b = ByteBuffer.allocate(120 + 256).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] {0x7f, 'E', 'L', 'F', 2, 1, 1});
        b.putLong(0x20, 64).putShort(0x36, (short) 56).putShort(0x38, (short) 1);
        b.putInt(64, 3).putLong(64 + 8, 120).putLong(64 + 32, 256);
        byte[] p = PLACEHOLDER.getBytes(StandardCharsets.UTF_8);
        b.position(120);
        b.put(p);
        return b.array();
    }

    static Map<String, byte[]> files(String version) {
        Map<String, byte[]> f = new LinkedHashMap<>();
        f.put(RuntimeArchive.MANIFEST_NAME, ("format\t1\nversion\t" + version + "\nx\tbin/box64\nx\twine/bin/wine\n"
                + "l\twine/bin/wine64\twine\n").getBytes(StandardCharsets.UTF_8));
        f.put("RUNTIME_VERSION", (version + "\n").getBytes(StandardCharsets.UTF_8));
        f.put("bin/box64", elf());
        f.put("lib/aarch64-linux-gnu/ld-linux-aarch64.so.1", "loader".getBytes(StandardCharsets.UTF_8));
        f.put("wine/bin/wine", "#!wine".getBytes(StandardCharsets.UTF_8));
        byte[] big = new byte[300_000];
        new java.util.Random(7).nextBytes(big);
        f.put("wine/lib/big.dll", big);
        f.put("x11/Xvfb", "xvfb".getBytes(StandardCharsets.UTF_8));
        return f;
    }

    static byte[] zip(Map<String, byte[]> files) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            z.putNextEntry(new ZipEntry("wine/"));
            z.closeEntry();
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    final class Fixture {
        final File internal;
        final File payload;
        final RuntimeIndex idx;
        final AtomicInteger opens = new AtomicInteger();
        final List<String> stages = new ArrayList<>();
        final BuiltInRuntime rt;

        Fixture(String version) throws IOException {
            internal = tmp.newFolder("files-" + version + "-" + System.nanoTime());
            payload = new File(tmp.getRoot(), "payload-" + version + "-" + System.nanoTime() + ".zip");
            Files.write(payload.toPath(), zip(files(version)));
            idx = RuntimeIndex.parse(RuntimeIndex.fromZip(payload, "shc-runtime-" + version + ".zip", RuntimeIndex.sha256(payload)));
            rt = new BuiltInRuntime(internal);
            // the user's data next to the runtime: game copy, Wine prefix with a save, settings
            write(new File(internal, "game/Stronghold Crusader.exe"), "game");
            write(new File(internal, "prefix/wine/drive_c/users/save.sav"), "save");
            write(new File(internal, "../shared_prefs/display.xml"), "<map/>");
        }

        BuiltInRuntime.Source source() {
            return () -> {
                opens.incrementAndGet();
                return new FileInputStream(payload);
            };
        }

        BuiltInRuntime.Marker prepare(BuiltInRuntime.SelfCheck check) throws IOException {
            return rt.prepare(source(), idx, () -> 10L << 30, check, (s, d, p) -> stages.add(s.name()));
        }

        void assertUserDataUntouched() throws IOException {
            assertEquals("game", read(new File(internal, "game/Stronghold Crusader.exe")));
            assertEquals("save", read(new File(internal, "prefix/wine/drive_c/users/save.sav")));
            assertEquals("<map/>", read(new File(internal, "../shared_prefs/display.xml")));
        }
    }

    static final BuiltInRuntime.SelfCheck PASS = rt -> {
        assertTrue("checks run on the activated runtime", rt.root.getName().equals("runtime"));
        assertTrue(rt.box64().canExecute());
        return "passed";
    };

    static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void firstLaunchPreparesAndThenReuses() throws IOException {
        Fixture fx = new Fixture("r6");
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, fx.rt.status(fx.idx).state);
        BuiltInRuntime.Marker m = fx.prepare(PASS);
        assertEquals("r6", m.version);
        assertEquals("passed", m.checks);
        assertEquals(fx.idx.files.size(), m.files);
        assertEquals(Arrays.asList("CHECKING", "VERIFYING_PAYLOAD"), fx.stages.subList(0, 2));
        assertTrue(fx.stages.contains("EXTRACTING"));
        assertTrue(fx.stages.contains("CONFIGURING"));
        assertTrue(fx.stages.contains("CHECKING_RUNTIME"));
        assertEquals("READY", fx.stages.get(fx.stages.size() - 1));
        File root = fx.rt.target();
        // layout as the manual installer makes it: files, symlink, executable bits, Box64 linked to the loader
        assertTrue(new File(root, "wine/lib/big.dll").isFile());
        assertTrue(Files.isSymbolicLink(new File(root, "wine/bin/wine64").toPath()));
        assertEquals("wine", Files.readSymbolicLink(new File(root, "wine/bin/wine64").toPath()).toString());
        assertTrue(new File(root, "bin/box64").canExecute());
        assertEquals(new RuntimeLayout(root).loader().getPath(), ElfInterp.read(new File(root, "bin/box64")));
        assertFalse(new File(root, RuntimeArchive.MANIFEST_NAME).exists());
        assertFalse(new File(fx.internal, "runtime.staging").exists());
        assertFalse(new File(fx.internal, "runtime.previous").exists());
        // next launches: ready, nothing opened or extracted again
        int opens = fx.opens.get();
        BuiltInRuntime.Status st = fx.rt.status(fx.idx);
        assertEquals(st.toString(), BuiltInRuntime.State.READY, st.state);
        assertEquals(opens, fx.opens.get());
        assertTrue(fx.rt.verifyInstalled(fx.idx, null).isEmpty());
        fx.assertUserDataUntouched();
    }

    @Test
    public void damagedPayloadIsRejectedBeforeAnythingIsWritten() throws IOException {
        Fixture fx = new Fixture("r6");
        byte[] z = Files.readAllBytes(fx.payload.toPath());
        z[z.length / 2] ^= 1;
        Files.write(fx.payload.toPath(), z);
        try {
            fx.prepare(PASS);
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("damaged"));
        }
        assertFalse(fx.rt.target().exists());
        assertFalse(new File(fx.internal, "runtime.staging").exists());
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, fx.rt.status(fx.idx).state);
        fx.assertUserDataUntouched();
    }

    /** The payload passes its checksum but an entry differs from the index (index of another package). */
    @Test
    public void fileNotMatchingTheIndexIsRejected() throws IOException {
        Fixture fx = new Fixture("r6");
        Map<String, byte[]> other = files("r6");
        other.put("x11/Xvfb", "XVFB".getBytes(StandardCharsets.UTF_8));
        byte[] z = zip(other);
        BuiltInRuntime.Source src = () -> new ByteArrayInputStream(z);
        RuntimeIndex lying = RuntimeIndex.parse(indexWithPayload(fx.idx, z));
        try {
            fx.rt.prepare(src, lying, () -> 10L << 30, PASS, (s, d, p) -> { });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("does not match the runtime index: x11/Xvfb"));
        }
        assertFalse(fx.rt.target().exists());
        assertFalse(new File(fx.internal, "runtime.staging").exists());
    }

    @Test
    public void missingAndExtraFilesAreRejected() throws IOException {
        Fixture fx = new Fixture("r6");
        Map<String, byte[]> less = files("r6");
        less.remove("x11/Xvfb");
        byte[] z1 = zip(less);
        try {
            fx.rt.prepare(() -> new ByteArrayInputStream(z1), RuntimeIndex.parse(indexWithPayload(fx.idx, z1)), () -> 10L << 30, PASS, (s, d, p) -> { });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("incomplete") && e.getMessage().contains("x11/Xvfb"));
        }
        Map<String, byte[]> more = files("r6");
        more.put("extra/evil.so", new byte[] {1});
        byte[] z2 = zip(more);
        try {
            fx.rt.prepare(() -> new ByteArrayInputStream(z2), RuntimeIndex.parse(indexWithPayload(fx.idx, z2)), () -> 10L << 30, PASS, (s, d, p) -> { });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Unexpected file"));
        }
        assertFalse(fx.rt.target().exists());
    }

    @Test
    public void unsafePathsAreRejected() throws IOException {
        Fixture fx = new Fixture("r6");
        for (String evil : new String[] {"../escape.txt", "/abs.txt", "wine/../../escape.txt"}) {
            Map<String, byte[]> f = files("r6");
            f.put(evil, new byte[] {1});
            byte[] z = zip(f);
            try {
                fx.rt.prepare(() -> new ByteArrayInputStream(z), RuntimeIndex.parse(indexWithPayload(fx.idx, z)), () -> 10L << 30, PASS, (s, d, p) -> { });
                fail(evil);
            } catch (IOException e) {
                assertTrue(evil + ": " + e.getMessage(), e.getMessage().contains("Unsafe path"));
            }
            assertFalse(new File(fx.internal, "escape.txt").exists());
            assertFalse(new File(fx.internal.getParentFile(), "escape.txt").exists());
        }
        // a symlink that would leave the runtime folder is refused by the manifest parser
        try {
            RuntimeArchive.Manifest.parse("format\t1\nversion\tr6\nl\tbin/x\t../../../etc\n");
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("escapes"));
        }
    }

    @Test
    public void insufficientStorageIsReportedAndNothingIsWritten() throws IOException {
        Fixture fx = new Fixture("r6");
        try {
            fx.rt.prepare(fx.source(), fx.idx, () -> 10L << 20, PASS, (s, d, p) -> { });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("Not enough free storage"));
        }
        assertEquals(0, fx.opens.get());
        assertFalse(fx.rt.target().exists());
    }

    @Test
    public void failedChecksKeepNothingAndThePreviousRuntime() throws IOException {
        Fixture fx = new Fixture("r6");
        fx.prepare(PASS);
        File box = new File(fx.rt.target(), "bin/box64");
        String before = RuntimeIndex.sha256(box);
        // a new built-in version whose checks fail: the working r6 stays active
        Fixture next = new Fixture("r7");
        BuiltInRuntime rt = fx.rt;
        try {
            rt.prepare(next.source(), next.idx, () -> 10L << 30, r -> { throw new IOException("Box64 --version: exit 139"); }, (s, d, p) -> { });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("Runtime checks failed") && e.getMessage().contains("previous runtime was kept"));
        }
        assertEquals(BuiltInRuntime.State.READY, rt.status(fx.idx).state);
        assertEquals("r6", BuiltInRuntime.Marker.read(new File(rt.target(), BuiltInRuntime.MARKER)).version);
        assertEquals(before, RuntimeIndex.sha256(box));
        assertFalse(new File(fx.internal, "runtime.previous").exists());
        fx.assertUserDataUntouched();
        // first install whose checks fail: not ready, nothing left behind
        Fixture fresh = new Fixture("r6");
        try {
            fresh.prepare(r -> { throw new IOException("glibc loader: exit 126"); });
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("glibc loader"));
        }
        assertFalse(fresh.rt.target().exists());
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, fresh.rt.status(fresh.idx).state);
    }

    @Test
    public void newBuiltInVersionIsDetectedAndPreparedSafely() throws IOException {
        Fixture fx = new Fixture("r6");
        fx.prepare(PASS);
        Fixture next = new Fixture("r7");
        BuiltInRuntime.Status st = fx.rt.status(next.idx);
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, st.state);
        assertTrue(st.detail, st.detail.contains("differs from the built-in r7"));
        BuiltInRuntime.Marker m = fx.rt.prepare(next.source(), next.idx, () -> 10L << 30, PASS, (s, d, p) -> { });
        assertEquals("r7", m.version);
        assertEquals("r7\n", read(new File(fx.rt.target(), "RUNTIME_VERSION")));
        assertEquals(BuiltInRuntime.State.READY, fx.rt.status(next.idx).state);
        assertFalse(new File(fx.internal, "runtime.previous").exists());
        fx.assertUserDataUntouched();
    }

    /** Interrupted at each point (process killed): the next start recovers to a consistent state. */
    @Test
    public void interruptionsRecover() throws IOException {
        // during extraction: a half-filled staging folder
        Fixture a = new Fixture("r6");
        write(new File(a.internal, "runtime.staging/wine/lib/big.dll"), "half");
        assertEquals(Arrays.asList("removed an unfinished extraction"), a.rt.recover());
        assertFalse(new File(a.internal, "runtime.staging").exists());
        a.prepare(PASS);
        assertEquals(BuiltInRuntime.State.READY, a.rt.status(a.idx).state);

        // between the two renames: only runtime.previous exists -> it is put back
        Fixture b = new Fixture("r6");
        b.prepare(PASS);
        assertTrue(b.rt.target().renameTo(new File(b.internal, "runtime.previous")));
        b.rt.recover();
        assertEquals(BuiltInRuntime.State.READY, b.rt.status(b.idx).state);

        // during the checks (new runtime active, no marker yet): the previous one comes back
        Fixture c = new Fixture("r6");
        c.prepare(PASS);
        assertTrue(c.rt.target().renameTo(new File(c.internal, "runtime.previous")));
        write(new File(c.internal, "runtime/RUNTIME_VERSION"), "unfinished");
        c.rt.recover();
        assertEquals("r6\n", read(new File(c.rt.target(), "RUNTIME_VERSION")));
        assertEquals(BuiltInRuntime.State.READY, c.rt.status(c.idx).state);

        // after the marker, before the old one was deleted: the old one is removed
        Fixture d = new Fixture("r6");
        d.prepare(PASS);
        write(new File(d.internal, "runtime.previous/old"), "old");
        d.rt.recover();
        assertFalse(new File(d.internal, "runtime.previous").exists());
        assertEquals(BuiltInRuntime.State.READY, d.rt.status(d.idx).state);

        // a runtime without marker (e.g. killed during the checks of a first install) is not ready
        Fixture e = new Fixture("r6");
        e.prepare(PASS);
        assertTrue(new File(e.rt.target(), BuiltInRuntime.MARKER).delete());
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, e.rt.status(e.idx).state);
        for (Fixture f : new Fixture[] {a, b, c, d, e}) f.assertUserDataUntouched();
    }

    @Test
    public void incompleteOrChangedInstallationIsDetected() throws IOException {
        Fixture fx = new Fixture("r6");
        fx.prepare(PASS);
        File xvfb = new File(fx.rt.target(), "x11/Xvfb");
        write(xvfb, "changed size");
        assertEquals(BuiltInRuntime.State.NEEDS_PREPARATION, fx.rt.status(fx.idx).state);
        write(xvfb, "XVFB");                                   // same size, other content: only the full check sees it
        assertEquals(BuiltInRuntime.State.READY, fx.rt.status(fx.idx).state);
        List<String> problems = fx.rt.verifyInstalled(fx.idx, null);
        assertEquals(Arrays.asList("content differs: x11/Xvfb"), problems);
        assertTrue(new File(fx.rt.target(), "wine/lib/big.dll").delete());
        assertTrue(fx.rt.verifyInstalled(fx.idx, null).contains("missing: wine/lib/big.dll"));
        // repairing = preparing again (the damaged one is replaced only after the new one passed)
        fx.prepare(PASS);
        assertTrue(fx.rt.verifyInstalled(fx.idx, null).isEmpty());
        fx.assertUserDataUntouched();
    }

    @Test
    public void handInstalledRuntimeIsLeftAlone() throws IOException {
        Fixture fx = new Fixture("r6");
        fx.prepare(PASS);
        BuiltInRuntime.Marker m = BuiltInRuntime.Marker.read(new File(fx.rt.target(), BuiltInRuntime.MARKER));
        new BuiltInRuntime.Marker("r5", "0".repeat(64), 1, 1, "", "passed", "manual", 0).write(new File(fx.rt.target(), BuiltInRuntime.MARKER));
        assertEquals(BuiltInRuntime.State.OTHER_RUNTIME, fx.rt.status(fx.idx).state);
        assertNotNull(m);
    }

    @Test
    public void skippedChecksAreNotReady() throws IOException {
        Fixture fx = new Fixture("r6");
        fx.prepare(r -> "skipped (x86_64 test device: the arm64 runtime cannot run here)");
        BuiltInRuntime.Status st = fx.rt.status(fx.idx);
        assertEquals(BuiltInRuntime.State.UNCHECKED, st.state);
        assertTrue(st.detail.contains("skipped"));
    }

    @Test
    public void markerIsAllOrNothing() throws IOException {
        File f = tmp.newFile();
        Files.write(f.toPath(), "format\t1\nversion\tr6\n".getBytes(StandardCharsets.UTF_8));   // cut short
        assertNull(BuiltInRuntime.Marker.read(f));
        assertNull(BuiltInRuntime.Marker.read(new File(tmp.getRoot(), "nope")));
    }

    @Test
    public void indexRefusesAnyOtherPayload() throws IOException {
        Fixture fx = new Fixture("r6");
        try {
            RuntimeIndex.fromZip(fx.payload, "x.zip", "0".repeat(64));
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("not the verified runtime"));
        }
        String text = RuntimeIndex.fromZip(fx.payload, "x.zip", RuntimeIndex.sha256(fx.payload));
        try {
            RuntimeIndex.parse(text.replaceFirst("totals\t(\\d+)", "totals\t999"));
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("totals"));
        }
        assertEquals(fx.idx.files.size(), RuntimeIndex.parse(text).files.size());
        assertEquals(1, fx.idx.symlinks);
        assertEquals(2, fx.idx.executables);
    }

    /** The real index format for another zip, keeping the test focused on extraction checks. */
    static String indexWithPayload(RuntimeIndex base, byte[] zip) throws IOException {
        StringBuilder sb = new StringBuilder();
        String sha = RuntimeIndex.hex(RuntimeIndex.digest().digest(zip));
        sb.append("format\t1\nversion\t").append(base.version).append("\npayload\tx.zip\t").append(zip.length).append('\t').append(sha).append('\n');
        long total = 0;
        for (RuntimeIndex.Entry e : base.files.values()) total += e.size;
        sb.append("totals\t").append(base.files.size()).append('\t').append(total).append('\t').append(base.symlinks).append('\t')
                .append(base.executables).append('\n');
        for (Map.Entry<String, RuntimeIndex.Entry> e : base.files.entrySet()) {
            sb.append("f\t").append(e.getValue().sha256).append('\t').append(e.getValue().size).append('\t').append(e.getKey()).append('\n');
        }
        return sb.toString();
    }

    @SuppressWarnings("unused")
    private static InputStream nothing() { return new ByteArrayInputStream(new byte[0]); }

    @SuppressWarnings("unused")
    private static void touch(File f) throws IOException { new FileOutputStream(f).close(); }
}
