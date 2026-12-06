package com.nishiyu.enderframelib.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * 窓の画素を {@code wl_shm} の共有の画素（{@code memfd}）でコンポジタへ渡す部品（計画書 §3.8 M6j。CPU で描く窓の描画先）: 大きさの合う
 * 空いたバッファ（コンポジタが {@code wl_buffer.release} で返したもの）に画素を写して渡す。バッファは 3 つまで作り、全てコンポジタが
 * 持っていれば最も古いものに書く（コンポジタが遅れているときの崩れより止まらないことを選ぶ）。画素は事前乗算の ARGB（{@code int} の
 * まま。リトルエンディアンの {@code ARGB8888}・{@code XRGB8888} と同じ並び）。窓の系のスレッドだけが触る。
 */
final class WaylandShm implements AutoCloseable {
    private static final int MAX_BUFFERS = 3;

    private final WlConnection connection;
    private final long shm;
    private final int format;
    private final Buffer[] buffers = new Buffer[MAX_BUFFERS];
    private long serial;
    private Buffer last;

    private final class Buffer {
        final int width, height;
        final long bytes, address, proxy;
        final MemorySegment pixels;
        boolean busy;
        long used;

        Buffer(int width, int height) {
            this.width = width;
            this.height = height;
            this.bytes = 4L * width * height;
            try (Arena a = Arena.ofConfined()) {
                int fd = (int) Wl.memfd_create.invokeExact(a.allocateFrom("enderframelib-shm").address(), Wl.MFD_CLOEXEC);
                if (fd < 0) throw new IllegalStateException("memfd_create に失敗");
                try {
                    if ((int) Wl.ftruncate.invokeExact(fd, bytes) != 0) throw new IllegalStateException("共有の画素を " + bytes + " バイトにできない");
                    long at = (long) Wl.mmap.invokeExact(0L, bytes, Wl.PROT_READ | Wl.PROT_WRITE, Wl.MAP_SHARED, fd, 0L);
                    if (at == Wl.MAP_FAILED || at == 0L) throw new IllegalStateException("共有の画素を写せない（mmap）");
                    this.address = at;
                    this.pixels = MemorySegment.ofAddress(at).reinterpret(bytes);
                    long pool = connection.req(shm, WlProtocol.WL_SHM_CREATE_POOL).n().h(fd).i((int) bytes)
                            .create(WlProtocol.WL_SHM_POOL, 1, (p, op, e) -> {});
                    this.proxy = connection.req(pool, WlProtocol.WL_SHM_POOL_CREATE_BUFFER).n().i(0).i(width).i(height).i(4 * width).u(format)
                            .create(WlProtocol.WL_BUFFER, 1, (p, op, e) -> {
                                if (op == WlProtocol.WL_BUFFER_EV_RELEASE) busy = false;
                            });
                    connection.req(pool, WlProtocol.WL_SHM_POOL_DESTROY).destroy(); // バッファが画素を持ち続ける
                } finally {
                    int closed = (int) Wl.close.invokeExact(fd); // 送るときに libwayland が複製した
                }
            } catch (Throwable t) {
                throw Wl.rethrow(t);
            }
        }

        void free() {
            connection.req(proxy, WlProtocol.WL_BUFFER_DESTROY).destroy();
            try {
                int r = (int) Wl.munmap.invokeExact(address, bytes);
            } catch (Throwable t) {
                throw Wl.rethrow(t);
            }
        }
    }

    /** {@code opaque} なら {@code XRGB8888}（アルファを読ませない）、でなければ事前乗算の {@code ARGB8888}。 */
    WaylandShm(WlConnection connection, long shm, boolean opaque) {
        this.connection = connection;
        this.shm = shm;
        this.format = opaque ? WlProtocol.WL_SHM_FORMAT_XRGB8888 : WlProtocol.WL_SHM_FORMAT_ARGB8888;
    }

    /** 画素 {@code argb}（{@code width × height}。行は上から）を空いたバッファに写し、そのバッファ（{@code wl_buffer}）を返す。 */
    long write(int[] argb, int width, int height) {
        Buffer b = acquire(width, height);
        MemorySegment.copy(argb, 0, b.pixels, JAVA_INT, 0, width * height);
        b.busy = true;
        b.used = ++serial;
        last = b;
        return b.proxy;
    }

    private Buffer acquire(int width, int height) {
        int free = -1, empty = -1, oldest = -1;
        for (int i = 0; i < buffers.length; i++) {
            Buffer b = buffers[i];
            if (b == null) {
                if (empty < 0) empty = i;
                continue;
            }
            if (!b.busy && b.width == width && b.height == height) return b;
            if (!b.busy && free < 0) free = i;
            if (oldest < 0 || b.used < buffers[oldest].used) oldest = i;
        }
        int slot = empty >= 0 ? empty : free >= 0 ? free : oldest;
        if (buffers[slot] != null) {
            if (buffers[slot].width == width && buffers[slot].height == height) return buffers[slot]; // 全て使用中: 最も古いものに書く
            buffers[slot].free();
        }
        return buffers[slot] = new Buffer(width, height);
    }

    /** 最後に渡した画素の写し（試験と診断用。無ければ null）。 */
    int[] lastPixels() {
        if (last == null) return null;
        return last.pixels.toArray(JAVA_INT);
    }

    /** 最後に渡した画素の幅。 */
    int lastWidth() {
        return last == null ? 0 : last.width;
    }

    @Override
    public void close() {
        for (int i = 0; i < buffers.length; i++) {
            if (buffers[i] != null) buffers[i].free();
            buffers[i] = null;
        }
        last = null;
    }
}
