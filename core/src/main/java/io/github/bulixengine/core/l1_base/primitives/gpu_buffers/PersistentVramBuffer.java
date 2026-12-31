package io.github.bulixengine.core.l1_base.primitives.gpu_buffers;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * 固定長レコードの配列を持つ、GPU（SSBO）向けのバッファ。1 レコード = 1 スロット（添字 {@code slot}）。
 *
 * <p>書き込み先は 2 通り（{@link Device} が決める）:</p>
 * <ul>
 *   <li><b>永続マップ</b>（{@code GL_ARB_buffer_storage} / {@code GL_MAP_PERSISTENT_BIT | GL_MAP_COHERENT_BIT}）:
 *       {@link Device#mapPersistent} が返した GPU メモリそのものへ直接書く。{@link #flush()} は何も転送しない。
 *       GPU メモリは書き込み専用（ライトコンバインで、読むと桁違いに遅い）なので、変更の検出と読み出しは CPU 側の影のコピーで行う。</li>
 *   <li><b>フォールバック</b>: オフヒープのステージングバッファへ書き、{@link #flush()} が汚れた範囲だけ
 *       {@link Device#subData}（{@code glBufferSubData}）へ送る。</li>
 * </ul>
 *
 * <p>どちらも書き込みは割り当て 0。スロットの確保・解放も事前確保の {@code int[]} スタックで行う。
 * 同じ値の書き込みは汚れにしない（{@link #putInt}/{@link #putFloat} は変化したときだけ範囲を広げる）。</p>
 *
 * <p>GL 非依存（{@code Device} を実装するのは描画側）。テストは {@link Device} の偽実装で転送量を数える。</p>
 */
public final class PersistentVramBuffer {
    /** 受け口。GL 実装は {@code glMapBufferRange} / {@code glBufferSubData} に対応づける。 */
    public interface Device {
        /** 永続マップが使えるなら、{@code bytes} バイトの書き込み可能なバッファ。使えなければ {@code null}。 */
        ByteBuffer mapPersistent(long bytes);

        /** フォールバック: {@code [offset, offset+length)} を GPU 側へ転送する。{@code src} は呼び出しの間だけ読む。 */
        void subData(ByteBuffer src, int offset, int length);

        /** 永続マップの面の数（リング）。2 以上なら書き込みは {@link #currentSegment()} の面だけへ行う。既定は 1 面。 */
        default int segmentCount() { return 1; }

        /** {@code i} 面目の永続マップ（0 面目は {@link #mapPersistent} の戻り値と同じ）。 */
        default ByteBuffer persistentSegment(int i) { throw new UnsupportedOperationException(); }

        /** 次に書く面。フレームの終わり（フェンスを置いた後）に進む。 */
        default int currentSegment() { return 0; }

        /** {@code i} 面目を GPU がまだ読んでいるなら読み終えるまで待つ（CPU が書く直前に呼ぶ）。 */
        default void awaitSegment(int i) { }
    }

    private static final VarHandle INTS = MethodHandles.byteBufferViewVarHandle(int[].class, ByteOrder.nativeOrder());
    private static final VarHandle FLOATS = MethodHandles.byteBufferViewVarHandle(float[].class, ByteOrder.nativeOrder());
    private static final VarHandle SHORTS = MethodHandles.byteBufferViewVarHandle(short[].class, ByteOrder.nativeOrder());

    private final int stride;
    private final int capacity;
    private final Device device;
    private final io.github.bulixengine.platform.gpu.GpuBuffer backing;
    /** CPU 側の影。変更の検出と読み出しはここで行う（永続マップの GPU メモリはライトコンバインで、読むと桁違いに遅い）。 */
    private final ByteBuffer data;
    /** 永続マップした GPU メモリ。書き込み専用（読んではならない）。マップしていなければ null。 */
    private final ByteBuffer gpu;
    /** 3 面リングなどの面（2 面以上のとき）。書き込みは影だけに行い、{@link #flush()} が現在の面へ汚れた範囲を写す。1 面なら null。 */
    private final ByteBuffer[] ring;
    private final boolean persistent;
    private final int[] freeStack;
    private int freeTop;
    private int highWater;
    /** 面ごとの未反映の範囲（1 面・フォールバックでは長さ 1）。書き込みは {@link #pendLo} へ溜め、読む前に畳む（{@link #fold}）。 */
    private final int[] segLo, segHi;
    /** 前に畳んでからの書き込みの範囲（BX-313K。書き込みごとに全ての面の範囲を広げない。字形 1 つで 10 回書く）。 */
    private int pendLo = Integer.MAX_VALUE, pendHi = -1;
    private long uploadedBytes;
    private long ringCopiedBytes;
    /** 値が実際に変わった書き込みの累計（同じ値の書き込みは数えない）。退行検出・計測用。 */
    private long changedWrites;

    /** RHI {@link io.github.bulixengine.platform.gpu.GpuBuffer} を背後に使う版。リング同期はデバイス側（{@code markDirty}）が担う。 */
    public PersistentVramBuffer(int stride, int capacity, io.github.bulixengine.platform.gpu.GpuBuffer backing) {
        if (stride <= 0 || (stride & 3) != 0) throw new IllegalArgumentException("stride: " + stride);
        if (capacity <= 0 || (long) stride * capacity > Integer.MAX_VALUE - 64) throw new IllegalArgumentException("capacity: " + capacity);
        long bytes = (long) stride * capacity;
        if (backing.size() < bytes) throw new IllegalArgumentException("backing too small: " + backing.size() + " < " + bytes);
        this.stride = stride;
        this.capacity = capacity;
        this.device = null;
        this.backing = backing;
        this.data = backing.map().duplicate().order(ByteOrder.nativeOrder());
        this.gpu = null;
        this.ring = null;
        this.persistent = false;
        this.segLo = new int[]{Integer.MAX_VALUE};
        this.segHi = new int[]{-1};
        this.freeStack = new int[capacity];
        backing.markDirty(0, 0);
    }

    public PersistentVramBuffer(int stride, int capacity, Device device) {
        if (stride <= 0 || (stride & 3) != 0) throw new IllegalArgumentException("stride: " + stride);
        if (capacity <= 0 || (long) stride * capacity > Integer.MAX_VALUE - 64) throw new IllegalArgumentException("capacity: " + capacity);
        this.stride = stride;
        this.capacity = capacity;
        this.device = device;
        this.backing = null;
        long bytes = (long) stride * capacity;
        ByteBuffer mapped = device == null ? null : device.mapPersistent(bytes);
        ByteBuffer raw = ByteBuffer.allocateDirect((int) bytes + 64);
        int off = (64 - raw.alignmentOffset(0, 64)) & 63;
        this.data = raw.slice(off, (int) bytes).order(ByteOrder.nativeOrder());
        this.gpu = mapped == null ? null : mapped.order(ByteOrder.nativeOrder());
        this.persistent = mapped != null;
        int n = mapped == null ? 1 : Math.max(1, device.segmentCount());
        if (n > 1) {
            ring = new ByteBuffer[n];
            ring[0] = this.gpu;
            for (int i = 1; i < n; i++) ring[i] = device.persistentSegment(i).order(ByteOrder.nativeOrder());
        } else {
            ring = null;
        }
        segLo = new int[n];
        segHi = new int[n];
        java.util.Arrays.fill(segLo, Integer.MAX_VALUE);
        java.util.Arrays.fill(segHi, -1);
        this.freeStack = new int[capacity];
    }

    public int stride() { return stride; }
    public int capacity() { return capacity; }
    public boolean isPersistent() { return persistent; }
    /** 確保済みのスロット数。 */
    public int liveCount() { return highWater - freeTop; }
    /** これまでに使った最大の添字 + 1（GPU が読む範囲の上限）。 */
    public int highWater() { return highWater; }
    /** 累計の転送バイト数（永続マップでは常に 0）。 */
    public long uploadedBytes() { return uploadedBytes; }
    /** リング面へ写した累計バイト数（GPU への転送ではなくマップしたメモリへの書き込み。リングでなければ 0）。 */
    public long ringCopiedBytes() { return ringCopiedBytes; }
    /** 値が変わった書き込みの累計回数（スロットごとの touch の数ではなくフィールド単位）。 */
    public long changedWrites() { return changedWrites; }
    /** 永続マップの面の数。 */
    public int segments() { return ring == null ? 1 : ring.length; }

    /** スロットを 1 つ確保する。空きが無ければ -1。解放済みの番号を先に再利用する。 */
    public int allocate() {
        if (freeTop > 0) return freeStack[--freeTop];
        if (highWater >= capacity) return -1;
        return highWater++;
    }

    /** スロットを返す（中身は 0 クリアして汚れにする）。二重解放はしないこと。 */
    public void free(int slot) {
        check(slot);
        for (int o = 0; o < stride; o += 4) putInt(slot, o, 0);
        freeStack[freeTop++] = slot;
    }

    public void putInt(int slot, int byteOffset, int v) {
        int at = at(slot, byteOffset, 4);
        if ((int) INTS.get(data, at) == v) return;
        INTS.set(data, at, v);
        if (gpu != null && ring == null) INTS.set(gpu, at, v);
        changedWrites++;
        touch(slot);
    }

    public void putFloat(int slot, int byteOffset, float v) {
        int at = at(slot, byteOffset, 4);
        if (Float.floatToRawIntBits((float) FLOATS.get(data, at)) == Float.floatToRawIntBits(v)) return;
        FLOATS.set(data, at, v);
        if (gpu != null && ring == null) FLOATS.set(gpu, at, v);
        changedWrites++;
        touch(slot);
    }

    /** {@code from[at .. at + n)} を続けて書く（値の変わらない所は書かない。{@link #putFloat} を {@code n} 回呼ぶのと同じ結果）。 */
    public void putFloats(int slot, int byteOffset, float[] from, int at, int n) {
        int to = at(slot, byteOffset, n * Float.BYTES), changed = 0;
        for (int i = 0; i < n; i++, to += Float.BYTES) {
            int v = Float.floatToRawIntBits(from[at + i]);
            if ((int) INTS.get(data, to) == v) continue;
            INTS.set(data, to, v);
            if (gpu != null && ring == null) INTS.set(gpu, to, v);
            changed++;
        }
        if (changed == 0) return;
        changedWrites += changed;
        touch(slot);
    }

    /** 16-bit 浮動小数（IEEE half）として書く。 */
    public void putHalf(int slot, int byteOffset, float v) {
        int at = at(slot, byteOffset, 2);
        short bits = Float.floatToFloat16(v);
        if ((short) SHORTS.get(data, at) == bits) return;
        SHORTS.set(data, at, bits);
        if (gpu != null && ring == null) SHORTS.set(gpu, at, bits);
        changedWrites++;
        touch(slot);
    }

    public void putShort(int slot, int byteOffset, int v) {
        int at = at(slot, byteOffset, 2);
        if ((short) SHORTS.get(data, at) == (short) v) return;
        SHORTS.set(data, at, (short) v);
        if (gpu != null && ring == null) SHORTS.set(gpu, at, (short) v);
        changedWrites++;
        touch(slot);
    }

    public int getInt(int slot, int byteOffset) { return (int) INTS.get(data, at(slot, byteOffset, 4)); }
    public float getFloat(int slot, int byteOffset) { return (float) FLOATS.get(data, at(slot, byteOffset, 4)); }
    public float getHalf(int slot, int byteOffset) { return Float.float16ToFloat((short) SHORTS.get(data, at(slot, byteOffset, 2))); }
    public int getShort(int slot, int byteOffset) { return (short) SHORTS.get(data, at(slot, byteOffset, 2)) & 0xFFFF; }

    /** 汚れたスロットがあるか。 */
    public boolean isDirty() {
        fold();
        return segHi[ring == null ? 0 : device.currentSegment()] >= 0;
    }

    /**
     * 汚れた範囲を GPU へ送る。永続マップなら転送は無く（コヒーレントなので）範囲を捨てるだけ。
     *
     * @return 今回転送したバイト数
     */
    public int flush() {
        fold();
        if (backing != null) {
            if (segHi[0] < 0) return 0;
            int off = segLo[0] * stride;
            int len = (segHi[0] - segLo[0] + 1) * stride;
            backing.markDirty(off, len);
            ringCopiedBytes += len;
            segLo[0] = Integer.MAX_VALUE;
            segHi[0] = -1;
            return 0;
        }
        if (ring != null) return flushRing();
        if (segHi[0] < 0) return 0;
        int sent = 0;
        if (!persistent && device != null) {
            int off = segLo[0] * stride;
            sent = (segHi[0] - segLo[0] + 1) * stride;
            device.subData(data.duplicate().order(ByteOrder.nativeOrder()), off, sent);
            uploadedBytes += sent;
        }
        segLo[0] = Integer.MAX_VALUE;
        segHi[0] = -1;
        return sent;
    }

    /** リング: 現在の面の未反映の範囲を影から写す（GPU がその面を読み終えるのを待ってから。割り当て 0）。 */
    private int flushRing() {
        int seg = device.currentSegment();
        if (segHi[seg] < 0) return 0;
        device.awaitSegment(seg);
        int off = segLo[seg] * stride;
        int len = (segHi[seg] - segLo[seg] + 1) * stride;
        ring[seg].put(off, data, off, len);
        ringCopiedBytes += len;
        segLo[seg] = Integer.MAX_VALUE;
        segHi[seg] = -1;
        return 0;
    }

    private void touch(int slot) {
        if (slot < pendLo) pendLo = slot;
        if (slot > pendHi) pendHi = slot;
    }

    /** 溜めた書き込みの範囲を全ての面の未反映の範囲へ足す（範囲は和なので、書き込みごとに足すのと同じ）。 */
    private void fold() {
        if (pendHi < 0) return;
        for (int i = 0; i < segLo.length; i++) {
            if (pendLo < segLo[i]) segLo[i] = pendLo;
            if (pendHi > segHi[i]) segHi[i] = pendHi;
        }
        pendLo = Integer.MAX_VALUE;
        pendHi = -1;
    }

    private void check(int slot) {
        if (slot < 0 || slot >= highWater) throw new IndexOutOfBoundsException(slot);
    }

    private int at(int slot, int byteOffset, int width) {
        check(slot);
        if (byteOffset < 0 || byteOffset + width > stride) throw new IndexOutOfBoundsException(byteOffset);
        return slot * stride + byteOffset;
    }
}
