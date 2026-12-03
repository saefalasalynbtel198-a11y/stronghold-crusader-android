package io.github.saefalasalynbtel198.shcport.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.saefalasalynbtel198.shcport.BuildConfig;
import io.github.saefalasalynbtel198.shcport.core.BuiltInRuntime;
import io.github.saefalasalynbtel198.shcport.core.RuntimeIndex;

/**
 * Prepares the runtime built into the APK on first launch (0.8.0), in the background, once per process; the
 * screens only observe it. Survives activity changes; if the process is killed midway, the next start
 * recovers ({@link BuiltInRuntime#recover}) and prepares again. Never touches the game, prefix or settings.
 */
public final class RuntimePreparer {
    static final String ASSET_ZIP = "runtime/shc-runtime.zip";
    static final String ASSET_INDEX = "runtime/shc-runtime.index";

    public enum Phase {
        CHECKING("Checking the runtime…"), PREPARING("Preparing Runtime…"), READY("Runtime ready."),
        OTHER("Runtime installed by hand."), UNCHECKED("Runtime extracted, not runnable on this device."),
        NO_BUILT_IN("This app build has no built-in runtime."), FAILED("Runtime preparation failed.");

        public final String label;

        Phase(String label) { this.label = label; }
    }

    public interface Listener {
        void onRuntimeState(RuntimePreparer p);
    }

    private final Context context;
    private final AppPaths paths;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private volatile Thread worker;
    volatile Phase phase = Phase.CHECKING;
    volatile String message = "Checking the runtime…";
    volatile int percent;
    volatile String error;
    volatile RuntimeIndex index;
    volatile BuiltInRuntime.Marker marker;
    volatile String statusDetail = "";

    RuntimePreparer(Context context, AppPaths paths) {
        this.context = context.getApplicationContext();
        this.paths = paths;
    }

    /** True when a verified, checked runtime is active (built in) or one was installed by hand. */
    public boolean isReady() { return phase == Phase.READY || phase == Phase.OTHER; }

    public boolean isBusy() { return worker != null; }

    void addListener(Listener l) {
        listeners.add(l);
        l.onRuntimeState(this);
    }

    void removeListener(Listener l) { listeners.remove(l); }

    /** Checks the runtime and prepares the built-in one if needed (no-op while working). */
    synchronized void ensure() { start(false); }

    /** Prepares the built-in runtime again even if one is ready (Retry / Repair). */
    synchronized void prepareAgain() { start(true); }

    private void start(boolean force) {
        if (worker != null) return;
        Thread t = new Thread(() -> work(force), "runtime-prepare");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        worker = t;
        t.start();
    }

    private void work(boolean force) {
        try {
            set(Phase.CHECKING, "Checking the runtime…", 0, null);
            RuntimeIndex idx = loadIndex();
            index = idx;
            BuiltInRuntime b = new BuiltInRuntime(paths.internalRoot());
            if (idx == null) {
                BuiltInRuntime.Status st = b.status(null);
                statusDetail = st.detail;
                marker = st.marker;
                boolean hand = new io.github.saefalasalynbtel198.shcport.core.RuntimeLayout(paths.runtimeDir()).looksInstalled();
                set(hand ? Phase.OTHER : Phase.NO_BUILT_IN, hand ? "Runtime installed by hand (this build has no built-in runtime)."
                        : "This app build has no built-in runtime: install one on the Runtime screen.", 0, null);
                return;
            }
            if (!idx.payloadSha256.equals(BuildConfig.EMBEDDED_RUNTIME_SHA256)) {
                throw new IOException("The built-in runtime is not the one this app was built for (" + idx.payloadSha256 + ")");
            }
            boolean gameActive = ((ShcApplication) context).playLife.active();
            if (!gameActive) {
                List<String> rec = b.recover();
                for (String r : rec) log("recovered: " + r);
            }
            BuiltInRuntime.Status st = b.status(idx);
            statusDetail = st.detail;
            marker = st.marker;
            log("status: " + st);
            if (!force || gameActive) {
                if (st.state == BuiltInRuntime.State.READY) {
                    set(Phase.READY, "Runtime " + BuildConfig.EMBEDDED_RUNTIME_VERSION + " ready (built in, verified).", 100, null);
                    return;
                }
                if (st.state == BuiltInRuntime.State.OTHER_RUNTIME) {
                    set(Phase.OTHER, "Runtime " + (st.marker == null ? "" : st.marker.version) + " installed by hand is used. "
                            + "Runtime screen → Restore built-in runtime to switch back.", 100, null);
                    return;
                }
                if (st.state == BuiltInRuntime.State.UNCHECKED) {
                    set(Phase.UNCHECKED, "Runtime " + BuildConfig.EMBEDDED_RUNTIME_VERSION + " extracted and verified, but this device is not arm64: it cannot run here.", 100, null);
                    return;
                }
                if (gameActive) {
                    set(Phase.FAILED, "The runtime needs preparing; close the game first.", 0, st.detail);
                    return;
                }
            }
            long t0 = System.currentTimeMillis();
            set(Phase.PREPARING, "Preparing Runtime " + BuildConfig.EMBEDDED_RUNTIME_VERSION + "…", 0, null);
            log("preparing: " + idx.describe() + (force ? " (asked again)" : " (" + st.detail + ")"));
            boolean arm64 = Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a");
            BuiltInRuntime.Marker m = b.prepare(this::openPayload, idx, this::freeBytes,
                    rt -> arm64 ? RuntimeSelfCheck.run(rt, paths)
                            : "skipped (" + Build.SUPPORTED_ABIS[0] + " device: the arm64 runtime cannot run here)",
                    (stage, detail, pct) -> set(Phase.PREPARING, stage.message + (detail.isEmpty() ? "" : " " + detail), pct, null));
            marker = m;
            log("prepared in " + (System.currentTimeMillis() - t0) + " ms: " + m.describe());
            if (m.checks.startsWith("skipped")) {
                set(Phase.UNCHECKED, "Runtime " + BuildConfig.EMBEDDED_RUNTIME_VERSION + " extracted and verified, but this device is not arm64: it cannot run here.", 100, null);
            } else {
                set(Phase.READY, "Runtime " + BuildConfig.EMBEDDED_RUNTIME_VERSION + " ready (built in, verified).", 100, null);
            }
        } catch (Exception e) {
            log("failed: " + e);
            set(Phase.FAILED, "Runtime preparation failed. Your game files and settings were not changed.", 0,
                    e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            synchronized (this) {
                worker = null;
            }
            notifyListeners();
        }
    }

    RuntimeIndex loadIndex() throws IOException {
        AssetManager am = context.getAssets();
        String[] list = am.list("runtime");
        if (list == null || !Arrays.asList(list).contains("shc-runtime.index")) return null;
        try (InputStream in = am.open(ASSET_INDEX)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            return RuntimeIndex.parse(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    private InputStream openPayload() throws IOException {
        return context.getAssets().open(ASSET_ZIP, AssetManager.ACCESS_STREAMING);
    }

    private long freeBytes() {
        try {
            return new StatFs(paths.internalRoot().getPath()).getAvailableBytes();
        } catch (Exception e) {
            return -1;
        }
    }

    private void set(Phase p, String msg, int pct, String err) {
        phase = p;
        message = msg;
        percent = pct;
        error = err;
        notifyListeners();
    }

    private void notifyListeners() {
        main.post(() -> {
            for (Listener l : listeners) l.onRuntimeState(this);
        });
    }

    /** Line for reports: phase, marker and the built-in package. */
    String describe() {
        StringBuilder sb = new StringBuilder(phase.name()).append(": ").append(message);
        if (error != null) sb.append(" [").append(error).append(']');
        BuiltInRuntime.Marker m = marker;
        if (m != null) sb.append("\n  installed: ").append(m.describe());
        RuntimeIndex i = index;
        sb.append("\n  built in: ").append(i == null ? "none" : i.describe());
        return sb.toString();
    }

    private synchronized void log(String line) {
        Log.i(ShcApplication.TAG, "runtime: " + line);
        try {
            File f = new File(paths.logsDir(), "runtime-prepare.txt");
            //noinspection ResultOfMethodCallIgnored
            f.getParentFile().mkdirs();
            if (f.length() > 256 * 1024) //noinspection ResultOfMethodCallIgnored
                f.delete();
            try (Writer w = new OutputStreamWriter(new FileOutputStream(f, true), StandardCharsets.UTF_8)) {
                w.write(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date()) + " " + line + "\n");
            }
        } catch (IOException ignored) {
            // logging only
        }
    }
}
