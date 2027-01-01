package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlConnection;
import io.github.bulixengine.desktop.wayland.wire_protocol.WlProtocol;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.MemorySegment;

/**
 * 窓の画素を {@code wl_shm} の共有の画素（{@code memfd}）でコンポジタへ渡す部品（計画書 §3.8 BX-258。CPU で描く窓の描画先）: 大きさの合う
 * 空いたバッファ（コンポジタが {@code wl_buffer.release} で返したもの）に画素を写して渡す。バッファは 3 つまで作り、全てコンポジタが
 * 持っていれば最も古いものに書く（コンポジタが遅れているときの崩れより止まらないことを選ぶ）。画素は事前乗算の ARGB（{@code int} の
 * まま。リトルエンディアンの {@code ARGB8888}・{@code XRGB8888} と同じ並び）。窓の系のスレッドだけが触る。
 */
final class WaylandShm implements AutoCloseable {
    private static final int MAX_BUFFERS = 3;

    private final WlConnection connection;
    private final WaylandHandles handles;
    private final OwnedResources mine = new OwnedResources();
    private final long shm;
    private final int format;
    private final Buffer[] buffers = new Buffer[MAX_BUFFERS];
    private long serial;
    private Buffer last;

    /** 共有の画素と、それを指す {@code wl_buffer}。 */
    private final class Buffer implements AutoCloseable {
        private final OwnedResources names = new OwnedResources();
        final int width, height;
        final long proxy;
        final MemorySegment pixels;
        boolean busy;
        long used;

        Buffer(int width, int height) {
            this.width = width;
            this.height = height;
            long bytes = 4L * width * height;
            OwnedResources temporary = new OwnedResources(); // 作る間だけ要る物（バッファが画素を持ち続ける）
            try {
                int fd = handles.sharedMemory(bytes);
                if (fd < 0) throw new IllegalStateException("共有の画素 " + bytes + " バイトを作れない");
                temporary.own(() -> handles.closeDescriptor(fd)); // 送るときに libwayland が複製する
                long at = handles.map(fd, bytes, true);
                if (at == 0L) throw new IllegalStateException("共有の画素を写せない（mmap）");
                names.own(() -> handles.unmap(at, bytes));
                this.pixels = MemorySegment.ofAddress(at).reinterpret(bytes);
                long pool = connection.owned(temporary, connection.req(shm, WlProtocol.WL_SHM_CREATE_POOL).n().h(fd).i((int) bytes)
                        .create(WlProtocol.WL_SHM_POOL, 1, (p, op, e) -> {}), WlProtocol.WL_SHM_POOL_DESTROY);
                this.proxy = connection.owned(names, connection.req(pool, WlProtocol.WL_SHM_POOL_CREATE_BUFFER).n().i(0).i(width).i(height).i(4 * width)
                        .u(format).create(WlProtocol.WL_BUFFER, 1, (p, op, e) -> {
                            if (op == WlProtocol.WL_BUFFER_EV_RELEASE) busy = false;
                        }), WlProtocol.WL_BUFFER_DESTROY);
                temporary.close();
            } catch (RuntimeException | Error e) {
                temporary.closeAfter(e);
                names.closeAfter(e);
                throw e;
            }
        }

        @Override
        public void close() {
            if (last == this) last = null; // 返したメモリを読まない
            names.close();
        }
    }

    /** {@code opaque} なら {@code XRGB8888}（アルファを読ませない）、でなければ事前乗算の {@code ARGB8888}。 */
    WaylandShm(WlConnection connection, long shm, boolean opaque) {
        this.connection = connection;
        this.handles = connection.handles();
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
        Buffer old = buffers[slot];
        if (old != null && old.width == width && old.height == height) return old; // 全て使用中: 最も古いものに書く
        Buffer made = buffers[slot] = mine.own(new Buffer(width, height));
        mine.release(old);
        return made;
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
        mine.close();
    }
}
