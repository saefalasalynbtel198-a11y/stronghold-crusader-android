package io.github.saefalasalynbtel198.shcport.core;

import java.nio.ByteBuffer;

/**
 * Tells whether a copy of the display test program's picture (app/winsrc/shc-display-test.c) shows one whole frame
 * (0.9.3, CI measurement of tearing). Each frame N draws a white 64×64 square at x(N) in rows 352–415 and N as a
 * 16-bit strip at row 736. Xvfb writes a picture from top to bottom, so a copy taken while it writes has newer rows
 * above older ones: the square in row 360, the square in row 408 and the counter in row 736 then disagree.
 */
public final class TearDetector {
    private TearDetector() {}

    static final int SQUARE = 64, ROW_A = 360, ROW_B = 408;

    public enum Verdict { WHOLE, TORN, UNREADABLE }

    /** The square's left edge x for frame n, as the test program computes it. */
    public static int expectedX(long n) {
        int span = DisplayTestPattern.WIDTH - SQUARE;
        int pos = (int) ((n * 8) % (2 * span));
        return pos < span ? pos : 2 * span - pos;
    }

    /** Left edge of the white square in a row (first white pixel), or -1. */
    static int squareX(XwdFramebuffer fb, ByteBuffer buf, int y) {
        for (int x = 0; x < fb.width; x++) {
            int c = fb.rgb(buf, x, y);
            if (((c >> 16) & 0xff) > 240 && ((c >> 8) & 0xff) > 240 && (c & 0xff) > 240) return x;
        }
        return -1;
    }

    public static Verdict check(XwdFramebuffer fb, ByteBuffer buf) {
        if (fb.width != DisplayTestPattern.WIDTH || fb.height != DisplayTestPattern.HEIGHT) return Verdict.UNREADABLE;
        int n = DisplayTestPattern.decodeCounter(fb, buf);
        int a = squareX(fb, buf, ROW_A), b = squareX(fb, buf, ROW_B);
        if (a < 0 || b < 0) return Verdict.TORN;   // a square cut through its rows is a torn copy too
        if (n < 0) return Verdict.UNREADABLE;
        // the counter wraps at 65536 frames; within a short test the square's position decides
        return a == b && a == expectedX(n) ? Verdict.WHOLE : Verdict.TORN;
    }
}
