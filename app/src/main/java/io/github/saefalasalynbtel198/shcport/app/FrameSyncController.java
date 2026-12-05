package io.github.saefalasalynbtel198.shcport.app;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Locale;

import io.github.saefalasalynbtel198.shcport.core.FrameCapture;
import io.github.saefalasalynbtel198.shcport.core.FrameSyncCapture;
import io.github.saefalasalynbtel198.shcport.core.X11DisplayPlan;
import io.github.saefalasalynbtel198.shcport.core.X11FrameMonitor;
import io.github.saefalasalynbtel198.shcport.core.XwdFramebuffer;

/**
 * Settings → Performance experiments → "Tear-free presentation" (0.9.3, off by default). While the game screen is
 * shown, copies each finished game frame (X DAMAGE report + 3 ms quiet, {@link FrameSyncCapture}) into one of three
 * buffers; the renderer then draws only those whole frames instead of reading Xvfb's framebuffer at an arbitrary
 * moment. Nothing in the game, Wine, Box64, cnc-ddraw, sound or touch is changed; with the experiment off the renderer
 * works exactly as before. If this controller stops or fails, the renderer falls back to its usual reads.
 */
final class FrameSyncController {
    private final DisplayTestSession session;
    private final File framebuffer;
    private volatile boolean stopped;
    private volatile X11FrameMonitor frames;
    private volatile LocalSocket socket;
    private volatile FrameSyncCapture sync;
    private volatile String status = "starting";
    private Thread monitorThread, captureThread;
    volatile FrameCapture capture;

    FrameSyncController(DisplayTestSession session, File framebuffer) {
        this.session = session;
        this.framebuffer = framebuffer;
    }

    String status() {
        FrameSyncCapture s = sync;
        return s == null ? status : String.format(Locale.ROOT, "%s, %d frames copied, %d without a quiet gap", status, s.copies, s.forced);
    }

    void start() {
        monitorThread = new Thread(this::run, "frame-sync");
        monitorThread.setDaemon(true);
        monitorThread.start();
    }

    private void run() {
        try {
            MappedByteBuffer mm;
            try (RandomAccessFile raf = new RandomAccessFile(framebuffer, "r"); FileChannel ch = raf.getChannel()) {
                mm = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size());
            }
            XwdFramebuffer fb = XwdFramebuffer.parse(mm);
            long bytes = fb.pixelOffset + fb.imageBytes();
            if (bytes > mm.capacity() || bytes > Integer.MAX_VALUE) throw new IllegalStateException("framebuffer smaller than its header says");
            FrameCapture c = new FrameCapture((int) bytes);
            FrameSyncCapture s = new FrameSyncCapture(c, mm);
            int display = session.display();
            LocalSocket ls = new LocalSocket();
            socket = ls;
            ls.connect(new LocalSocketAddress(X11DisplayPlan.abstractSocketName(display), LocalSocketAddress.Namespace.ABSTRACT));
            if (stopped) return;
            X11FrameMonitor m = X11FrameMonitor.connect(ls.getInputStream(), ls.getOutputStream());
            m.damageListener = () -> s.onDamage(System.nanoTime());
            m.frameListener = ms -> s.onFrame(System.nanoTime());
            frames = m;
            sync = s;
            captureThread = new Thread(s, "frame-sync-copy");
            captureThread.setDaemon(true);
            captureThread.start();
            capture = c;
            status = "on: " + fb.width + "x" + fb.height + ", 3 buffers of " + (bytes / 1024) + " KB";
            session.frameSyncStatus = status;
            session.log("tear-free presentation: " + status);
            if (stopped) {                             // stop() ran while starting: close what was opened here
                capture = null;
                s.stop();
                m.close();
                return;
            }
            m.run();                                   // until closed
            if (!stopped) {
                capture = null;
                status = "X connection ended; normal drawing";
                session.frameSyncStatus = status();
                session.log("tear-free presentation: " + status);
            }
        } catch (Exception e) {
            capture = null;
            if (!stopped) {
                status = "not available (" + e.getMessage() + "); normal drawing";
                session.frameSyncStatus = status;
                session.log("tear-free presentation: " + status);
            }
        }
    }

    /** Stops copying; the renderer goes back to its usual reads at once (capture becomes null first). */
    void stop(String why) {
        capture = null;
        if (stopped) return;
        stopped = true;
        FrameSyncCapture s = sync;
        if (s != null) s.stop();
        X11FrameMonitor m = frames;
        if (m != null) m.close();
        LocalSocket ls = socket;
        if (ls != null) {
            try {
                ls.shutdownInput();
                ls.close();
            } catch (Exception ignored) {
                // closing anyway
            }
        }
        String st = status();
        status = "stopped (" + why + ")";
        session.frameSyncStatus = status + "; " + st;
        session.log("tear-free presentation: " + status + "; " + st);
    }
}
