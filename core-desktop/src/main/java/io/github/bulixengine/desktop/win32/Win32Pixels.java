package io.github.bulixengine.desktop.win32;

import static java.lang.foreign.ValueLayout.JAVA_INT;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * CPU で描いた画素を窓へ写す所（{@code SetDIBitsToDevice}。BX-389 で {@link Win32Window} から分けた）。最後に出した画素を覚え、窓の描き直しに使う。
 * ネイティブの面は大きくなるときだけ作り直し、前の面はその場で返す（以前は窓を閉じるまで残し、窓を広げる間に増え続けた）。
 */
final class Win32Pixels implements AutoCloseable {
    private final Win32Handles handles;
    private final OwnedResources mine = new OwnedResources();
    private Arena arena;
    private MemorySegment info, bits;
    private int[] argb;
    private int width, height;

    Win32Pixels(Win32Handles handles) {
        this.handles = handles;
    }

    /** 出す画素（事前乗算 ARGB・行は上から）を替える。 */
    void set(int[] argb, int width, int height) {
        this.argb = argb;
        this.width = width;
        this.height = height;
    }

    /** 最後に出した画素を {@code dc} へ描く。 */
    void blit(long dc) throws Throwable {
        if (argb == null || width <= 0 || height <= 0) return;
        long bytes = 4L * width * height;
        if (bits == null || bits.byteSize() < bytes) grow(bytes);
        MemorySegment.copy(argb, 0, bits, JAVA_INT, 0, width * height);
        Win32.topDownBitmapInfo(info, width, height);
        int lines = (int) Win32.SetDIBitsToDevice.invokeExact(dc, 0, 0, width, height, 0, 0, 0, height,
                bits.address(), info.address(), Win32.DIB_RGB_COLORS);
    }

    private void grow(long bytes) {
        Arena old = arena, next = mine.own(handles.arena());
        bits = null;
        arena = next;
        mine.release(old);
        info = next.allocate(Win32.BITMAPINFO_SIZE, 8);
        bits = next.allocate(bytes, 16);
    }

    @Override
    public void close() {
        argb = null;
        mine.close();
    }
}
