package io.github.saefalasalynbtel198.shcport.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import io.github.saefalasalynbtel198.shcport.core.ControlSettings;
import io.github.saefalasalynbtel198.shcport.core.DisplayResolution;
import io.github.saefalasalynbtel198.shcport.core.OverlaySettings;
import io.github.saefalasalynbtel198.shcport.core.ScalingMode;

/** Adjusts touch-control sensitivity. Changes are saved immediately. */
public final class SettingsActivity extends Activity {

    private interface IntSetter { void set(int value); }

    private ControlSettingsStore store;
    private ControlSettings settings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new ControlSettingsStore(this);
        settings = store.load();
        build();
    }

    private void build() {
        LinearLayout col = Ui.column(this);
        col.addView(Ui.title(this, "Settings"));
        buildDisplay(col);
        buildOverlay(col);
        buildPerformance(col);
        buildSound(col);
        col.addView(Ui.heading(this, "Touch controls"));
        col.addView(Ui.muted(this, "Try changes on the touch-controls test screen. Defaults keep the original "
                + "mouse mechanics: one-finger drag = left-button drag (box select, walls)."));

        addSlider(col, "Long press → right click (ms)", 200, 1500, settings.longPressMs,
                v -> settings.longPressMs = v);
        addSlider(col, "Click: button held for (ms)", 30, 500, settings.clickHoldMs,
                v -> settings.clickHoldMs = v);
        addSlider(col, "Double-tap window (ms)", 100, 800, settings.doubleTapMs,
                v -> settings.doubleTapMs = v);
        addSlider(col, "Tap tolerance (px)", 4, 120, Math.round(settings.touchSlopPx),
                v -> settings.touchSlopPx = v);
        addSlider(col, "Pinch sensitivity (% change per wheel notch)", 5, 100, Math.round(settings.pinchStep * 100),
                v -> settings.pinchStep = v / 100f);
        addSlider(col, "Two-finger scroll threshold (px)", 8, 300, Math.round(settings.panThresholdPx),
                v -> settings.panThresholdPx = v);

        addSwitch(col, "One-finger drag scrolls the map (disables drag-select and wall drawing by drag)",
                settings.oneFingerDragPansCamera, (b, on) -> { settings.oneFingerDragPansCamera = on; save(); });
        addSwitch(col, "Invert scroll direction", settings.invertPan,
                (b, on) -> { settings.invertPan = on; save(); });

        col.addView(Ui.button(this, "Reset to defaults", v -> {
            store.reset();
            settings = store.load();
            build();
        }));
        setContentView(Ui.scroll(this, col));
    }

    /**
     * Display Resolution: the size of the X screen the game draws into. Saved immediately, applied at the next
     * Start Game; the diagnostic tests always use 1024 × 768.
     */
    private void buildDisplay(LinearLayout col) {
        DisplaySettingsStore store = new DisplaySettingsStore(this);
        DisplayResolution.Mode current = store.load();
        android.graphics.Point real = new android.graphics.Point();
        getWindowManager().getDefaultDisplay().getRealSize(real);
        int pw = Math.max(real.x, real.y), ph = Math.min(real.x, real.y);
        long ram = DisplaySettingsStore.totalMemory(this);

        col.addView(Ui.heading(this, "Display Resolution"));
        col.addView(Ui.muted(this, "The size of the screen the game draws into. How it is fitted to the phone is "
                + "the Display Scaling Mode below; touches are mapped to the picture exactly. Changes apply at the "
                + "next Start Game. Also choose the same resolution in the game's own options, otherwise the game "
                + "keeps the resolution saved there."));
        col.addView(Ui.muted(this, String.format(Locale.ROOT, "This phone: display %d × %d pixels, %.1f GB RAM. "
                + "Device uses the game area beside the side buttons (exact size at Start Game).", pw, ph, ram / 1e9)));

        final TextView now = Ui.body(this, "");
        android.widget.RadioGroup group = new android.widget.RadioGroup(this);
        for (DisplayResolution.Mode m : DisplayResolution.Mode.values()) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(m.label + " — " + DisplayResolution.describe(m));
            rb.setTextColor(Ui.TEXT);
            rb.setTag(m);
            group.addView(rb);
            if (m == current) rb.setChecked(true);
        }
        Runnable show = () -> {
            DisplayResolution.Mode m = store.load();
            DisplayResolution.Screen sc = DisplayResolution.resolve(m,
                    m == DisplayResolution.Mode.DEVICE ? 0 : pw, ph, ram);
            now.setText("Selected: " + m.label + (m == DisplayResolution.Mode.DEVICE
                    ? " (about " + pw + " × " + ph + " minus the side buttons)" : " → X screen " + sc));
        };
        group.setOnCheckedChangeListener((g, id) -> {
            View v = g.findViewById(id);
            if (v == null) return;
            store.save((DisplayResolution.Mode) v.getTag());
            show.run();
        });
        col.addView(group);
        col.addView(now);
        show.run();
        buildScaling(col, store);
        col.addView(Ui.button(this, "Restore default display (1024 × 768, Stretch to full screen)", v -> {
            store.restoreDefault();
            build();
        }));
    }

    /**
     * Game Performance Overlay (0.7.0): saved at once; the game screen applies it when it is shown again. Off by
     * default. While it is off nothing is measured.
     */
    private void buildOverlay(LinearLayout col) {
        OverlaySettingsStore store = new OverlaySettingsStore(this);
        final OverlaySettings[] cur = {store.load()};
        java.util.function.Consumer<OverlaySettings> save = n -> {
            cur[0] = n;
            store.save(n);
        };
        col.addView(Ui.heading(this, "Game Performance Overlay"));
        col.addView(Ui.muted(this, "A small panel over the game with game FPS (frames the game delivers to the "
                + "display), frame time, CPU, RAM, display, sound and device status. Values that cannot be measured "
                + "show N/A. It never takes touches. In the game, long-press Report to hide or show it."));
        addSwitch(col, "Show the overlay while playing", cur[0].enabled, (b, on) -> save.accept(cur[0].withEnabled(on)));
        addSwitch(col, "Detailed (all metrics; off = compact)", cur[0].detailed, (b, on) -> save.accept(cur[0].withDetailed(on)));
        addSwitch(col, "FPS graph (last 60 s)", cur[0].graph, (b, on) -> save.accept(cur[0].withGraph(on)));
        col.addView(Ui.body(this, "Position"));
        android.widget.RadioGroup group = new android.widget.RadioGroup(this);
        group.setOrientation(android.widget.RadioGroup.HORIZONTAL);
        for (OverlaySettings.Corner c : OverlaySettings.Corner.values()) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(c.label);
            rb.setTextColor(Ui.TEXT);
            rb.setTag(c);
            group.addView(rb);
            if (c == cur[0].corner) rb.setChecked(true);
        }
        group.setOnCheckedChangeListener((g, id) -> {
            View v = g.findViewById(id);
            if (v != null) save.accept(cur[0].withCorner((OverlaySettings.Corner) v.getTag()));
        });
        col.addView(group);
        final TextView op = Ui.body(this, "Background opacity: " + cur[0].opacity + " %");
        col.addView(op);
        SeekBar bar = new SeekBar(this);
        bar.setMax(OverlaySettings.MAX_OPACITY - OverlaySettings.MIN_OPACITY);
        bar.setProgress(cur[0].opacity - OverlaySettings.MIN_OPACITY);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                op.setText("Background opacity: " + (progress + OverlaySettings.MIN_OPACITY) + " %");
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                save.accept(cur[0].withOpacity(sb.getProgress() + OverlaySettings.MIN_OPACITY));
            }
        });
        col.addView(bar);
        col.addView(Ui.button(this, "Reset overlay settings", v -> {
            store.reset();
            build();
        }));
    }

    /**
     * Performance experiments and benchmark log (0.9.0). Each switch changes one documented setting for the game at the
     * next Start Game; all off = the configuration of 0.8.0. Runtime files are never changed.
     */
    private void buildPerformance(LinearLayout col) {
        PerfSettingsStore store = new PerfSettingsStore(this);
        ShcApplication app = (ShcApplication) getApplication();
        io.github.saefalasalynbtel198.shcport.core.PerfExperiments cur = store.experiments();
        col.addView(Ui.heading(this, "Performance experiments"));
        col.addView(Ui.muted(this, "For measuring only, all off by default; applied at the next Start Game. One experiment at a "
                + "time: turning one on turns the others off. All off = the tested configuration (0.9.0)."));
        col.addView(Ui.body(this, "Now: " + (cur.isBaseline() ? "all off (baseline)" : cur.key())));
        for (io.github.saefalasalynbtel198.shcport.core.PerfExperiments.X x : io.github.saefalasalynbtel198.shcport.core.PerfExperiments.X.values()) {
            addSwitch(col, x.label, cur.isOn(x), (b, on) -> {
                store.save(on ? io.github.saefalasalynbtel198.shcport.core.PerfExperiments.only(x) : store.experiments().with(x, false));
                b.post(this::build);             // show the other switches turned off
            });
            col.addView(Ui.muted(this, "    " + x.detail));
            if (x == io.github.saefalasalynbtel198.shcport.core.PerfExperiments.X.DYNACACHE) buildCache(col, store, app);
        }
        col.addView(Ui.button(this, "All experiments off", v -> {
            store.resetExperiments();
            build();
        }));
        addSwitch(col, "Benchmark log (one line per minute while the overlay is shown) and hitch log", store.benchmark(),
                (b, on) -> store.setBenchmark(on));
        java.io.File f = PerfSettingsStore.benchmarkFile(app.paths());
        java.io.File h = PerfSettingsStore.hitchFile(app.paths());
        col.addView(Ui.muted(this, "Saved in the app's logs; the game screen's Report copies the last 30 benchmark lines and the "
                + "last 20 hitches (frames over 100 ms). " + (f.isFile() ? "Now " + Math.max(0, countLines(f) - 1) + " benchmark lines" : "Benchmark log empty")
                + ", " + (h.isFile() ? Math.max(0, countLines(h) - 1) + " hitches." : "hitch log empty.")));
        col.addView(Ui.button(this, "Clear benchmark and hitch logs", v -> {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            //noinspection ResultOfMethodCallIgnored
            h.delete();
            build();
        }));
    }

    /** Box64 translation cache (0.9.1): size limit, current size, Clear (not while a game runs). */
    private void buildCache(LinearLayout col, PerfSettingsStore store, ShcApplication app) {
        java.io.File dir = app.paths().box64CacheDir();
        col.addView(Ui.muted(this, "    Size limit (oldest files removed at Start Game when over it); now "
                + io.github.saefalasalynbtel198.shcport.core.TranslationCache.summary(dir) + ":"));
        android.widget.RadioGroup g = new android.widget.RadioGroup(this);
        g.setOrientation(LinearLayout.HORIZONTAL);
        int limit = store.cacheLimitMb();
        for (int mb : io.github.saefalasalynbtel198.shcport.core.TranslationCache.LIMITS_MB) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(mb + " MB");
            rb.setTextColor(Ui.TEXT);
            g.addView(rb);
            if (mb == limit) rb.setChecked(true);
            rb.setOnCheckedChangeListener((b, on) -> { if (on) store.setCacheLimitMb(mb); });
        }
        col.addView(g);
        col.addView(Ui.button(this, "Clear translation cache", v -> {
            if (app.playLife.active()) {
                Toast.makeText(this, "Close the game first", Toast.LENGTH_SHORT).show();
                return;
            }
            int n = io.github.saefalasalynbtel198.shcport.core.TranslationCache.clear(dir);
            Toast.makeText(this, "Translation cache cleared (" + n + " file(s))", Toast.LENGTH_SHORT).show();
            build();
        }));
    }

    private static int countLines(java.io.File f) {
        try {
            return java.nio.file.Files.readAllLines(f.toPath()).size();
        } catch (Exception e) {
            return 0;
        }
    }

    /** Display Scaling Mode: how the game picture fits the game area (left of the side buttons). */
    private void buildScaling(LinearLayout col, DisplaySettingsStore store) {
        col.addView(Ui.heading(this, "Display Scaling Mode"));
        col.addView(Ui.muted(this, "How the game picture fits the area beside the side buttons. Touches always land "
                + "on the game point shown under the finger; touches outside the picture are ignored. Applies at "
                + "the next Start Game."));
        ScalingMode current = store.loadScaling();
        android.widget.RadioGroup group = new android.widget.RadioGroup(this);
        for (ScalingMode m : ScalingMode.values()) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(m.label + (m == ScalingMode.DEFAULT ? " (default)" : "") + " — " + m.description);
            rb.setTextColor(Ui.TEXT);
            rb.setTag(m);
            group.addView(rb);
            if (m == current) rb.setChecked(true);
        }
        group.setOnCheckedChangeListener((g, id) -> {
            View v = g.findViewById(id);
            if (v != null) store.saveScaling((ScalingMode) v.getTag());
        });
        col.addView(group);
        col.addView(Ui.muted(this, "Stretch with Device resolution: the game's own picture (usually 4:3) is stretched "
                + "across the whole screen as well, so no black bars remain."));
    }

    /** Game sound: on/off (next Start Game), volume and mute (immediately, also while the game runs). */
    private void buildSound(LinearLayout col) {
        AudioSettingsStore store = new AudioSettingsStore(this);
        io.github.saefalasalynbtel198.shcport.core.AudioSettings a = store.load();
        ShcApplication app = (ShcApplication) getApplication();
        Runnable save = () -> {
            store.save(a);
            app.audio = a.sanitized();
        };
        col.addView(Ui.heading(this, "Sound"));
        col.addView(Ui.muted(this, "The game's own options set music and effects separately; these apply on top. "
                + "Turning sound on or off takes effect at the next Start Game."));
        addSwitch(col, "Game sound", a.enabled, (b, on) -> { a.enabled = on; save.run(); });
        final TextView t = Ui.body(this, "");
        col.addView(Ui.heading(this, "Volume (%)"));
        col.addView(t);
        SeekBar bar = new SeekBar(this);
        bar.setMax(100);
        bar.setProgress(a.volume);
        t.setText(String.format(Locale.ROOT, "%d", a.volume));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                t.setText(String.format(Locale.ROOT, "%d", progress));
                if (fromUser) { a.volume = progress; app.audio = a.sanitized(); }
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { save.run(); }
        });
        col.addView(bar);
        addSwitch(col, "Mute", a.muted, (b, on) -> { a.muted = on; save.run(); });
    }

    private void addSlider(LinearLayout col, String label, final int min, int max, int value, final IntSetter setter) {
        final TextView t = Ui.body(this, "");
        col.addView(Ui.heading(this, label));
        col.addView(t);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min);
        bar.setProgress(Math.max(0, Math.min(max - min, value - min)));
        t.setText(String.format(Locale.ROOT, "%d", value));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                t.setText(String.format(Locale.ROOT, "%d", progress + min));
                if (fromUser) setter.set(progress + min);
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { save(); }
        });
        col.addView(bar);
    }

    private void addSwitch(LinearLayout col, String label, boolean checked, CompoundButton.OnCheckedChangeListener l) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTextColor(Ui.TEXT);
        s.setChecked(checked);
        s.setMinHeight(Ui.dp(this, 48));
        s.setOnCheckedChangeListener(l);
        col.addView(s);
    }

    private void save() { store.save(settings); }
}
