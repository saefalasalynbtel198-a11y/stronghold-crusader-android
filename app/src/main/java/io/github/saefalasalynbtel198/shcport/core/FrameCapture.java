package io.github.saefalasalynbtel198.shcport.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Triple-buffered copies of Xvfb's framebuffer for the "tear-free presentation" experiment (0.9.3).
 *
 * <p>One writer thread copies a finished frame into a free buffer and publishes it; one reader thread (the GL thread)
 * takes the newest published copy, uploads it and releases it. With three buffers the writer always has one that is
 * neither published nor being read, so neither side ever waits for the other and a copy is never changed while it is
 * read. Each buffer holds the whole mapped region (XWD header and pixels), so the usual {@link XwdFramebuffer}
 * offsets work on a copy exactly as on the mapping.
 */
public final class FrameCapture {
    private final ByteBuffer[] buffers = new ByteBuffer[3];
    private final long[] seqOf = new long[3];
    private final AtomicInteger front = new AtomicInteger(-1);   // newest published buffer, -1 = none yet
    private volatile int reading = -1;                            // buffer the reader holds, -1 = none
    private volatile long seq;                                    // copies published so far
    private int held = -1;

    public final int bytes;

    public FrameCapture(int bytes) {
        this.bytes = bytes;
        for (int i = 0; i < 3; i++) buffers[i] = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    /** Writer: copies {@code src} from position 0 ({@link #bytes} bytes) into a free buffer and publishes it. */
    public long capture(ByteBuffer src) {
        int f = front.get(), r = reading;
        int w = 0;
        while (w == f || w == r) w++;               // three buffers, at most two excluded
        ByteBuffer dst = buffers[w];
        dst.clear();
        ByteBuffer s = src.duplicate();
        s.position(0);
        s.limit(bytes);
        dst.put(s);
        dst.flip();
        long n = seq + 1;
        seqOf[w] = n;
        front.set(w);
        seq = n;
        return n;
    }

    /** Number of copies published so far. */
    public long seq() { return seq; }

    /**
     * Reader: the newest published copy (position 0, limit {@link #bytes}), or null if there is none; must be followed
     * by {@link #release()}. The copy stays unchanged until then.
     */
    public ByteBuffer acquire() {
        int f;
        do {
            f = front.get();
            if (f < 0) return null;
            reading = f;
        } while (front.get() != f);                 // the writer may have published a newer one meanwhile: take that
        held = f;
        ByteBuffer b = buffers[f].duplicate();
        b.position(0);
        b.limit(bytes);
        return b;
    }

    /** Sequence number of the copy returned by the last {@link #acquire()}. */
    public long acquiredSeq() { return held < 0 ? 0 : seqOf[held]; }

    public void release() {
        held = -1;
        reading = -1;
    }
}
