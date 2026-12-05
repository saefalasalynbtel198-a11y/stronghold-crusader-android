package io.github.saefalasalynbtel198.shcport.core;

import java.nio.ByteBuffer;

/**
 * When to copy a finished frame (0.9.3, "tear-free presentation" experiment). Pure Java, used by the app and by CI.
 *
 * <p>Xvfb sends a DAMAGE report after it has written the pixels of a drawing request. The X frame monitor counts a
 * frame when reports cover 40 % of the screen; pieces of the same picture may follow within a few milliseconds. So
 * after a frame completes, this loop waits until no report has arrived for {@link #QUIET_NANOS} and only then copies
 * the framebuffer into a {@link FrameCapture}. The game draws the next picture at the earliest one frame interval
 * (≥ 16.7 ms at 60 fps) later, so the copy (well under a millisecond on the phone for 3 MB) is taken while Xvfb is
 * not writing: the copy holds one whole picture, unlike a read at an arbitrary moment (screen refresh), which can
 * catch Xvfb half way through a picture (tearing).
 *
 * <p>Threads: {@link #onDamage} and {@link #onFrame} from the X monitor's thread, {@link #run} on its own thread.
 */
public final class FrameSyncCapture implements Runnable {
    public static final long QUIET_NANOS = 3_000_000L;
    /** A frame whose reports never go quiet (continuous drawing) is copied anyway after this long. */
    public static final long MAX_WAIT_NANOS = 12_000_000L;

    private final FrameCapture capture;
    private final ByteBuffer source;
    private final Object lock = new Object();
    private volatile long lastDamageNanos;
    private long framesSeen, framesHandled;
    private volatile boolean stopped;
    /** Copies taken and frames whose reports did not go quiet within {@link #MAX_WAIT_NANOS}. */
    public volatile long copies, forced;

    /** {@code source}: the mapped framebuffer file from position 0 (header and pixels), at least capture.bytes long. */
    public FrameSyncCapture(FrameCapture capture, ByteBuffer source) {
        this.capture = capture;
        this.source = source.duplicate();
    }

    public void onDamage(long nanos) { lastDamageNanos = nanos; }

    public void onFrame(long nanos) {
        lastDamageNanos = nanos;
        synchronized (lock) {
            framesSeen++;
            lock.notifyAll();
        }
    }

    public void stop() {
        stopped = true;
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    @Override
    public void run() {
        while (!stopped) {
            synchronized (lock) {
                while (!stopped && framesHandled == framesSeen) {
                    try {
                        lock.wait(500);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                framesHandled = framesSeen;          // frames that came while copying are covered by the next copy
            }
            if (stopped) return;
            long start = System.nanoTime();
            long wait;
            while ((wait = waitNanos(lastDamageNanos, System.nanoTime(), start)) > 0) {
                sleepNanos(wait);
                if (stopped) return;
            }
            if (System.nanoTime() - start >= MAX_WAIT_NANOS) forced++;
            capture.capture(source);
            copies++;
        }
    }

    /** How long to wait before copying (0 = now): until QUIET after the last report, at most MAX_WAIT from start. */
    public static long waitNanos(long lastDamage, long now, long start) {
        if (now - start >= MAX_WAIT_NANOS) return 0;
        long quietAt = lastDamage + QUIET_NANOS;
        return Math.max(0, Math.min(quietAt, start + MAX_WAIT_NANOS) - now);
    }

    private static void sleepNanos(long n) {
        try {
            Thread.sleep(n / 1_000_000L, (int) (n % 1_000_000L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
