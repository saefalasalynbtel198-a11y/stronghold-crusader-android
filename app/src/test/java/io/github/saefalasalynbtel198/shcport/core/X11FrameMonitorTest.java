package io.github.saefalasalynbtel198.shcport.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The DAMAGE client against a minimal X server: requests sent, events counted, no DAMAGE, cleanup. */
public class X11FrameMonitorTest {
    static final int ROOT = 0x2b, DAMAGE = 143, DAMAGE_EVENT = 91;

    static final class FakeX implements Runnable {
        final ServerSocket server = new ServerSocket(0);
        final boolean hasDamage;
        final int frames;
        final CountDownLatch created = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        volatile int createdDrawable, createdLevel, versionMajor;
        volatile boolean keepOpen;
        int seq;

        FakeX(boolean hasDamage, int frames) throws IOException {
            this.hasDamage = hasDamage;
            this.frames = frames;
            Thread t = new Thread(this, "fake-x-damage");
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void run() {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                OutputStream out = s.getOutputStream();
                in.readFully(new byte[12]);
                byte[] vendor = "Fake".getBytes();
                int extra = 32 + 4 + 8 + 40;
                ByteBuffer r = le(8 + extra);
                r.put(0, (byte) 1).putShort(2, (short) 11).putShort(6, (short) (extra / 4));
                r.putInt(8 + 4, 0x00400000).putInt(8 + 8, 0x001fffff);
                r.putShort(8 + 16, (short) vendor.length).put(8 + 20, (byte) 1).put(8 + 21, (byte) 1);
                r.position(8 + 32);
                r.put(vendor);
                int scr = 8 + 32 + 4 + 8;
                r.putInt(scr, ROOT).putShort(scr + 20, (short) 1024).putShort(scr + 22, (short) 768);
                out.write(r.array());
                out.flush();
                while (true) {
                    byte[] h = new byte[4];
                    in.readFully(h);
                    int words = (h[2] & 0xff) | (h[3] & 0xff) << 8;
                    byte[] body = new byte[words * 4 - 4];
                    in.readFully(body);
                    seq++;
                    ByteBuffer b = le(words * 4);
                    b.put(h).put(body);
                    int op = h[0] & 0xff;
                    if (op == 98) {
                        String name = new String(b.array(), 8, b.getShort(4));
                        ByteBuffer rep = reply();
                        if (hasDamage && name.equals("DAMAGE")) rep.put(8, (byte) 1).put(9, (byte) DAMAGE).put(10, (byte) DAMAGE_EVENT);
                        out.write(rep.array());
                    } else if (op == DAMAGE && h[1] == 0) {
                        versionMajor = b.getInt(4);
                        ByteBuffer rep = reply();
                        rep.putInt(8, 1).putInt(12, 1);
                        out.write(rep.array());
                    } else if (op == DAMAGE && h[1] == 1) {
                        createdDrawable = b.getInt(8);
                        createdLevel = b.get(12);
                        out.flush();
                        created.countDown();
                        int t = 5000;
                        for (int i = 0; i < frames; i++) {
                            out.write(damage(t, 1024, 768));       // a game frame
                            out.write(damage(t + 1, 32, 32));      // the cursor
                            t += 40;
                        }
                        out.flush();
                        if (keepOpen) release.await(10, TimeUnit.SECONDS);
                        return;
                    }
                    out.flush();
                }
            } catch (Exception e) {
                // test ends
            }
        }

        ByteBuffer reply() {
            ByteBuffer rep = le(32);
            rep.put(0, (byte) 1).putShort(2, (short) seq);
            return rep;
        }

        byte[] damage(int time, int w, int h) {
            ByteBuffer e = le(32);
            e.put(0, (byte) DAMAGE_EVENT).put(1, (byte) 0).putShort(2, (short) seq).putInt(4, ROOT).putInt(8, 0x00400001)
                    .putInt(12, time).putShort(16, (short) 0).putShort(18, (short) 0).putShort(20, (short) w).putShort(22, (short) h);
            return e.array();
        }
    }

    static ByteBuffer le(int n) { return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN); }

    @Test
    public void countsGameFramesNotTheCursor() throws Exception {
        FakeX x = new FakeX(true, 100);
        try (Socket s = new Socket("127.0.0.1", x.server.getLocalPort())) {
            X11FrameMonitor m = X11FrameMonitor.connect(s.getInputStream(), s.getOutputStream());
            assertTrue(x.created.await(5, TimeUnit.SECONDS));
            assertEquals(ROOT, x.createdDrawable);                // damage on the root window
            assertEquals(0, x.createdLevel);                      // RawRectangles
            assertEquals(1, x.versionMajor);
            assertEquals(1024, m.screenWidth);
            assertEquals(101, m.damageVersion);
            m.run();                                              // returns when the server closes
            assertEquals(200, m.events);
            assertEquals(100, m.timeline().totalFrames());
            assertEquals(100, m.timeline().ignoredRects());
            FrameTimeline.Stats st = m.timeline().stats(m.timeline().lastServerMs());
            assertEquals(40.0, st.frameTimeMs, 0.01);
            assertEquals(25, st.fps);
            assertEquals("display connection ended", m.status);
        }
    }

    @Test
    public void noDamageExtensionIsReported() throws Exception {
        FakeX x = new FakeX(false, 0);
        try (Socket s = new Socket("127.0.0.1", x.server.getLocalPort())) {
            X11FrameMonitor.connect(s.getInputStream(), s.getOutputStream());
            fail("expected an error");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("no DAMAGE"));
        }
    }

    @Test
    public void closeEndsTheReaderThread() throws Exception {
        FakeX x = new FakeX(true, 3);
        x.keepOpen = true;
        Socket s = new Socket("127.0.0.1", x.server.getLocalPort());
        X11FrameMonitor m = X11FrameMonitor.connect(s.getInputStream(), s.getOutputStream());
        Thread t = new Thread(m, "monitor");
        t.start();
        long until = System.currentTimeMillis() + 5000;
        while (m.events < 6 && System.currentTimeMillis() < until) Thread.sleep(10);
        assertTrue(t.isAlive());                                  // blocked reading, server still connected
        m.close();
        s.close();
        t.join(5000);
        assertFalse(t.isAlive());
        assertEquals("stopped", m.status);
        assertEquals(3, m.timeline().totalFrames());
        x.release.countDown();
    }
}
