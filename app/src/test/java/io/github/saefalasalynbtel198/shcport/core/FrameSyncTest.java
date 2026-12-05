package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** 0.9.3 tear-free presentation experiment: triple-buffered copies, copy timing, tear detection. */
public class FrameSyncTest {

    private static ByteBuffer filled(int bytes, int v) {
        ByteBuffer b = ByteBuffer.allocateDirect(bytes);
        for (int i = 0; i < bytes; i++) b.put(i, (byte) v);
        return b;
    }

    @Test
    public void captureAcquireRelease() {
        FrameCapture c = new FrameCapture(64);
        assertNull(c.acquire());
        c.release();
        assertEquals(1, c.capture(filled(64, 7)));
        ByteBuffer b = c.acquire();
        assertEquals(64, b.remaining());
        assertEquals(7, b.get(10));
        assertEquals(1, c.acquiredSeq());
        // the held copy does not change while newer frames are captured
        c.capture(filled(64, 8));
        c.capture(filled(64, 9));
        c.capture(filled(64, 10));
        assertEquals(7, b.get(63));
        c.release();
        b = c.acquire();
        assertEquals(10, b.get(0));
        assertEquals(4, c.acquiredSeq());
        c.release();
    }

    /** A writer and a reader at full speed: every copy the reader sees is one whole capture, never mixed. */
    @Test
    public void concurrentCopiesAreNeverMixed() throws Exception {
        int bytes = 4096;
        FrameCapture c = new FrameCapture(bytes);
        ByteBuffer[] src = new ByteBuffer[8];
        for (int i = 0; i < src.length; i++) src[i] = filled(bytes, i + 1);
        AtomicBoolean run = new AtomicBoolean(true);
        AtomicLong mixed = new AtomicLong(), reads = new AtomicLong();
        Thread w = new Thread(() -> { for (int i = 0; run.get(); i++) c.capture(src[i % src.length]); });
        Thread r = new Thread(() -> {
            while (run.get()) {
                ByteBuffer b = c.acquire();
                if (b != null) {
                    byte first = b.get(0);
                    for (int i = 1; i < bytes; i += 7) if (b.get(i) != first) { mixed.incrementAndGet(); break; }
                    if (b.get(bytes - 1) != first) mixed.incrementAndGet();
                    reads.incrementAndGet();
                }
                c.release();
            }
        });
        w.start();
        r.start();
        Thread.sleep(1500);
        run.set(false);
        w.join();
        r.join();
        assertTrue("reads " + reads.get(), reads.get() > 1000);
        assertEquals(0, mixed.get());
    }

    @Test
    public void copyWaitsForQuiet() {
        long q = FrameSyncCapture.QUIET_NANOS, max = FrameSyncCapture.MAX_WAIT_NANOS;
        // last report at 1000, frame noticed at 1000: wait until 1000 + 3 ms
        assertEquals(q, FrameSyncCapture.waitNanos(1000, 1000, 1000));
        assertEquals(q - 1_000_000, FrameSyncCapture.waitNanos(1000, 1_001_000, 1000));
        assertEquals(0, FrameSyncCapture.waitNanos(1000, 1000 + q, 1000));
        // reports keep coming: never longer than MAX_WAIT after the start
        assertEquals(max - 11_000_000, FrameSyncCapture.waitNanos(11_000_000, 11_000_000, 0));
        assertEquals(0, FrameSyncCapture.waitNanos(20_000_000, 20_000_000, 0));
    }

    @Test
    public void loopCopiesEachFinishedFrame() throws Exception {
        ByteBuffer live = filled(256, 1);
        FrameCapture c = new FrameCapture(256);
        FrameSyncCapture s = new FrameSyncCapture(c, live);
        Thread t = new Thread(s);
        t.start();
        Thread.sleep(50);
        assertEquals(0, c.seq());                 // nothing before the first frame
        s.onFrame(System.nanoTime());
        Thread.sleep(60);
        assertEquals(1, c.seq());
        ByteBuffer b = c.acquire();
        assertEquals(1, b.get(5));
        c.release();
        live.put(5, (byte) 2);
        s.onDamage(System.nanoTime());            // a report without a finished frame: no copy
        Thread.sleep(40);
        assertEquals(1, c.seq());
        s.onFrame(System.nanoTime());
        Thread.sleep(60);
        assertEquals(2, c.seq());
        b = c.acquire();
        assertEquals(2, b.get(5));
        c.release();
        s.stop();
        t.join(2000);
        assertTrue(!t.isAlive());
        assertEquals(2, s.copies);
    }

    @Test
    public void tearDetector() {
        int n = 1234, x = TearDetector.expectedX(n), xPrev = TearDetector.expectedX(n - 1);
        ByteBuffer whole = DisplayCoreTest.xwd(1024, 768, 4096, DisplayCoreTest.pattern(n, x));
        XwdFramebuffer fb = XwdFramebuffer.parse(whole);
        assertEquals(TearDetector.Verdict.WHOLE, TearDetector.check(fb, whole));
        // Xvfb half way through frame n: rows above 390 new, rows below still frame n-1
        int[] a = DisplayCoreTest.pattern(n, x), b = DisplayCoreTest.pattern(n - 1, xPrev);
        int[] mix = b.clone();
        System.arraycopy(a, 0, mix, 0, 390 * 1024);
        ByteBuffer torn = DisplayCoreTest.xwd(1024, 768, 4096, mix);
        assertEquals(TearDetector.Verdict.TORN, TearDetector.check(fb, torn));
        // the square's rows agree but the counter (row 736) is the previous frame's
        int[] mix2 = b.clone();
        System.arraycopy(a, 0, mix2, 0, 700 * 1024);
        assertEquals(TearDetector.Verdict.TORN, TearDetector.check(fb, DisplayCoreTest.xwd(1024, 768, 4096, mix2)));
        assertEquals(0, TearDetector.expectedX(0));
        assertEquals(960, TearDetector.expectedX(120));
        assertEquals(952, TearDetector.expectedX(121));      // and back
        XwdFramebuffer small = XwdFramebuffer.parse(DisplayCoreTest.xwd(64, 48, 256, new int[64 * 48]));
        assertEquals(TearDetector.Verdict.UNREADABLE, TearDetector.check(small, DisplayCoreTest.xwd(64, 48, 256, new int[64 * 48])));
    }
}
