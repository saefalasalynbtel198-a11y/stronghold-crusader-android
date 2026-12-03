package io.github.saefalasalynbtel198.shcport.app;

import android.app.Application;
import android.os.Build;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.github.saefalasalynbtel198.shcport.BuildConfig;

/** Installs a crash recorder and holds process-wide state that must survive activity recreation. */
public final class ShcApplication extends Application {

    static final String TAG = "ShcPort";

    private AppPaths paths;
    private GameImporter importer;
    /** First-launch preparation of the runtime built into the APK (0.8.0). */
    private RuntimePreparer runtime;
    /** The one game session (Start Game); it outlives the game screen being paused or recreated. */
    final io.github.saefalasalynbtel198.shcport.core.SessionLifecycle playLife = new io.github.saefalasalynbtel198.shcport.core.SessionLifecycle();
    volatile DisplayTestSession playSession;
    volatile GameInput playInput;
    /** Game sound of the running session (null without sound) and the player's sound settings (live). */
    volatile AudioBridge playAudio;
    volatile Object playAudioFocus;
    volatile io.github.saefalasalynbtel198.shcport.core.AudioSettings audio;

    @Override
    public void onCreate() {
        super.onCreate();
        paths = new AppPaths(this);
        importer = new GameImporter(this, paths);
        audio = new AudioSettingsStore(this).load();
        installCrashRecorder();
        runtime = new RuntimePreparer(this, paths);
        runtime.ensure();                        // checks (and on first launch prepares) the built-in runtime
        Log.i(TAG, "Started " + BuildConfig.VERSION_NAME + " on " + Build.MANUFACTURER + " " + Build.MODEL
                + " (SDK " + Build.VERSION.SDK_INT + ")");
    }

    public AppPaths paths() { return paths; }

    public GameImporter importer() { return importer; }

    public RuntimePreparer runtime() { return runtime; }

    private void installCrashRecorder() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                File out = paths.crashLog();
                try (Writer w = new OutputStreamWriter(new FileOutputStream(out), StandardCharsets.UTF_8);
                     PrintWriter pw = new PrintWriter(w)) {
                    pw.println("time: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.ROOT).format(new Date()));
                    pw.println("app: " + BuildConfig.APPLICATION_ID + " " + BuildConfig.VERSION_NAME
                            + " (" + BuildConfig.VERSION_CODE + ")");
                    pw.println("device: " + Build.MANUFACTURER + " " + Build.MODEL + ", SDK " + Build.VERSION.SDK_INT);
                    pw.println("thread: " + thread.getName());
                    error.printStackTrace(pw);
                }
            } catch (Throwable ignored) {
                // Never mask the original crash.
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }
}
