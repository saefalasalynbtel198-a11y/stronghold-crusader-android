package io.github.saefalasalynbtel198.shcport.app;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import io.github.saefalasalynbtel198.shcport.core.RuntimeLayout;
import io.github.saefalasalynbtel198.shcport.core.RuntimeProbe;

/**
 * The runtime's required self-test steps (the same ones as Runtime → Run self-test: glibc loader, glibc
 * start-up/threads/fork, Box64, Wine --version), run after the built-in runtime is activated (0.8.0). Starts no
 * game and creates no Wine prefix.
 */
final class RuntimeSelfCheck {
    private RuntimeSelfCheck() {}

    /** Returns "passed" with timings; throws with the failing step's output if a required step fails. */
    static String run(RuntimeLayout rt, AppPaths paths) throws IOException {
        File prefix = paths.prefixDir();
        File tmp = paths.tmpDir();
        //noinspection ResultOfMethodCallIgnored
        tmp.mkdirs();
        StringBuilder sum = new StringBuilder("passed:");
        List<RuntimeProbe.Step> steps = RuntimeProbe.steps(rt, prefix, tmp);
        for (RuntimeProbe.Step s : steps) {
            if (!s.required) continue;
            long t0 = System.nanoTime();
            int exit;
            String out;
            try {
                ProcessBuilder pb = new ProcessBuilder(s.argv);
                pb.environment().putAll(s.env);
                pb.directory(rt.root);
                pb.redirectErrorStream(true);
                Process proc = pb.start();
                proc.getOutputStream().close();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                Thread reader = new Thread(() -> drain(proc.getInputStream(), bos), "selfcheck-out");
                reader.start();
                boolean done = proc.waitFor(s.timeoutMs, TimeUnit.MILLISECONDS);
                if (!done) proc.destroyForcibly();
                reader.join(2000);
                out = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                exit = done ? proc.exitValue() : -1;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            } catch (IOException e) {
                throw new IOException(s.name + ": could not start (" + e.getMessage() + ")");
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            if (!s.passed(exit, out)) {
                String tail = out.length() > 600 ? out.substring(out.length() - 600) : out;
                throw new IOException(s.name + ": exit " + exit + " (" + RuntimeProbe.describeExit(exit) + ")\n" + tail.trim());
            }
            sum.append(String.format(Locale.ROOT, " %s %d ms;", s.name, ms));
        }
        return sum.toString();
    }

    private static void drain(InputStream in, ByteArrayOutputStream out) {
        byte[] b = new byte[8192];
        try {
            int n;
            while ((n = in.read(b)) > 0) {
                synchronized (out) {
                    if (out.size() < 64 * 1024) out.write(b, 0, n);
                }
            }
        } catch (IOException ignored) {
            // process ended
        }
    }
}
