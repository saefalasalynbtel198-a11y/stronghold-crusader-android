package io.github.saefalasalynbtel198.shcport.core;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Read-only X client that counts the game frames reaching the X screen (Performance overlay, 0.7.0).
 *
 * <p>It asks the X server's DAMAGE extension to report every rectangle drawn on the root window (level
 * RawRectangles: one DamageNotify per drawing request, also for the game's window, which is an inferior of the
 * root) and feeds them to a {@link FrameTimeline}. It sends no input and changes nothing on the server: setup,
 * QueryExtension, DamageQueryVersion, DamageCreate, then only reads. {@link #run} blocks until {@link #close} or
 * the server goes away. A separate connection from the input client, so input is never delayed by it.
 */
public final class X11FrameMonitor implements Closeable, Runnable {
    private static final int OP_QUERY_EXTENSION = 98;
    private static final int DAMAGE_QUERY_VERSION = 0, DAMAGE_CREATE = 1;
    private static final int REPORT_RAW_RECTANGLES = 0;

    private final InputStream in;
    private final DataInputStream din;
    private final OutputStream out;
    private final FrameTimeline timeline;
    private int sequence;
    public final int root;
    public final int screenWidth, screenHeight;
    public final int damageOpcode, damageEvent;
    public final int damageVersion;
    private final int damageId;
    private volatile boolean closed;
    public volatile long events;
    /** System.nanoTime() of the last DAMAGE report (0 before), to tell the current X server time. */
    public volatile long lastEventNanos;
    public volatile long errors;
    public volatile String status = "connected";

    private X11FrameMonitor(InputStream in, OutputStream out, FrameTimelineFactory f) throws IOException {
        this.in = in;
        this.din = new DataInputStream(in);
        this.out = out;
        byte[] setup = new byte[12];
        setup[0] = 'l';
        setup[2] = 11;
        out.write(setup);
        out.flush();
        byte[] head = new byte[8];
        din.readFully(head);
        ByteBuffer h = le(head);
        byte[] extra = new byte[(h.getShort(6) & 0xffff) * 4];
        din.readFully(extra);
        if (head[0] != 1) throw new IOException("X server refused the connection");
        ByteBuffer s = le(extra);
        int idBase = s.getInt(4);
        int vendorLen = s.getShort(16) & 0xffff;
        int formats = s.get(21) & 0xff;
        int screenOff = 32 + pad4(vendorLen) + 8 * formats;
        root = s.getInt(screenOff);
        screenWidth = s.getShort(screenOff + 20) & 0xffff;
        screenHeight = s.getShort(screenOff + 22) & 0xffff;
        damageId = idBase | 1;

        byte[] name = "DAMAGE".getBytes(StandardCharsets.ISO_8859_1);
        ByteBuffer q = req(OP_QUERY_EXTENSION, 0, 2 + pad4(name.length) / 4);
        q.putShort(4, (short) name.length);
        q.position(8);
        q.put(name);
        send(q);
        ByteBuffer r = reply();
        if (r.get(8) == 0) throw new IOException("the X server has no DAMAGE extension");
        damageOpcode = r.get(9) & 0xff;
        damageEvent = r.get(10) & 0xff;

        ByteBuffer v = req(damageOpcode, DAMAGE_QUERY_VERSION, 3);
        v.putInt(4, 1);
        v.putInt(8, 1);
        send(v);
        ByteBuffer vr = reply();
        damageVersion = vr.getInt(8) * 100 + vr.getInt(12);

        ByteBuffer c = req(damageOpcode, DAMAGE_CREATE, 4);
        c.putInt(4, damageId);
        c.putInt(8, root);
        c.put(12, (byte) REPORT_RAW_RECTANGLES);
        send(c);
        out.flush();
        timeline = f.create(screenWidth, screenHeight);
        status = "measuring";
    }

    /** Creates the timeline once the screen size is known. */
    public interface FrameTimelineFactory {
        FrameTimeline create(int screenWidth, int screenHeight);
    }

    public static X11FrameMonitor connect(InputStream in, OutputStream out, FrameTimelineFactory f) throws IOException {
        return new X11FrameMonitor(in, out, f);
    }

    public static X11FrameMonitor connect(InputStream in, OutputStream out) throws IOException {
        return new X11FrameMonitor(in, out, FrameTimeline::new);
    }

    public FrameTimeline timeline() { return timeline; }

    /** Called on this monitor's thread for every damage report, before the timeline sees it; null = none (0.9.3). */
    public volatile Runnable damageListener;

    /** Called on this monitor's thread with the server time (ms) of each completed frame; null = none (0.9.1). */
    public volatile java.util.function.LongConsumer frameListener;

    /** Reads DamageNotify events until closed or disconnected. */
    @Override
    public void run() {
        byte[] p = new byte[32];
        ByteBuffer b = le(p);
        try {
            while (!closed) {
                din.readFully(p);
                int code = p[0] & 0x7f;
                if (code == damageEvent) {
                    events++;
                    lastEventNanos = System.nanoTime();
                    Runnable d = damageListener;
                    if (d != null) d.run();
                    if (timeline.onDamage(b.getInt(12) & 0xffffffffL, b.getShort(20) & 0xffff, b.getShort(22) & 0xffff)) {
                        java.util.function.LongConsumer l = frameListener;
                        if (l != null) l.accept(timeline.lastFrameMs());
                    }
                } else if (code == 0) {
                    errors++;
                    status = "X error " + (p[1] & 0xff) + " for request " + (p[10] & 0xff) + "." + (b.getShort(8) & 0xffff);
                } else if (code == 1) {
                    long more = (b.getInt(4) & 0xffffffffL) * 4;   // no replies are expected; skip any
                    if (more > (1 << 20)) throw new IOException("X reply too large");
                    din.skipBytes((int) more);
                }
            }
            status = "stopped";
        } catch (IOException e) {
            status = closed ? "stopped" : "display connection ended";
        }
    }

    @Override
    public void close() {
        closed = true;
        try {
            in.close();
        } catch (IOException ignored) {
            // closing anyway
        }
        try {
            out.close();
        } catch (IOException ignored) {
            // closing anyway
        }
    }

    public boolean isClosed() { return closed; }

    private ByteBuffer req(int opcode, int data, int words) {
        ByteBuffer b = ByteBuffer.allocate(words * 4).order(ByteOrder.LITTLE_ENDIAN);
        b.put(0, (byte) opcode);
        b.put(1, (byte) data);
        b.putShort(2, (short) words);
        return b;
    }

    private void send(ByteBuffer b) throws IOException {
        out.write(b.array());
        sequence = (sequence + 1) & 0xffff;
    }

    private ByteBuffer reply() throws IOException {
        out.flush();
        while (true) {
            byte[] p = new byte[32];
            din.readFully(p);
            ByteBuffer b = le(p);
            if (p[0] == 1) {
                long extra = (b.getInt(4) & 0xffffffffL) * 4;
                if (extra > (1 << 20)) throw new IOException("X reply too large: " + extra);
                byte[] all = new byte[32 + (int) extra];
                System.arraycopy(p, 0, all, 0, 32);
                din.readFully(all, 32, (int) extra);
                ByteBuffer r = le(all);
                if ((r.getShort(2) & 0xffff) == sequence) return r;
            } else if (p[0] == 0) {
                errors++;
                if ((b.getShort(2) & 0xffff) == sequence) {
                    throw new IOException("X error " + (p[1] & 0xff) + " for request " + (p[10] & 0xff) + "." + (b.getShort(8) & 0xffff));
                }
            }
        }
    }

    private static ByteBuffer le(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }

    private static int pad4(int n) { return (n + 3) & ~3; }
}
