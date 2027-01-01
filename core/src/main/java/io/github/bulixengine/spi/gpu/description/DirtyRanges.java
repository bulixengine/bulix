package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

import java.util.Arrays;

/**
 * GPU バッファの CPU 側の写しのうち、面（リングの 1 枚。リングが無ければ 1 枚）ごとにまだ写していない範囲（BX-357 C3。以前は GL の
 * {@code GlDevice.Buffer} と Vulkan の {@code VkBuffer} が同じ記録・併合・消去を 1 つずつ持っていた）。
 *
 * <p>{@link io.github.bulixengine.spi.gpu.GpuBuffer#markDirty GpuBuffer#markDirty} が 1 度も呼ばれていなければ、写すたびに全体を写す（範囲を知らない使い手との互換）。1 度でも呼ばれたら
 * （長さ 0 の印でも）以後は印を付けた範囲だけを写し、印の範囲は全ての面へ足して 1 つの範囲に併合する。面の範囲を消すのは、その面へ写した後
 * （{@link #flushed}）だけで、他の面の未転送の範囲は残る。写す処理そのもの（GL の転送先・マップへの書き込み）は各実装が持つ。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class DirtyRanges {
    private final long size;
    private final int[] lo, hi;
    private boolean explicit;

    /** {@code segments} 枚の面を持つ、大きさ {@code size} バイトのバッファの範囲。 */
    public DirtyRanges(int segments, long size) {
        this.size = size;
        this.lo = new int[segments];
        this.hi = new int[segments];
        Arrays.fill(lo, Integer.MAX_VALUE);
    }

    /** {@link io.github.bulixengine.spi.gpu.GpuBuffer#markDirty GpuBuffer#markDirty} の中身: 範囲を確かめ、全ての面の未転送の範囲へ足す。長さ 0 でも以後は範囲を指定した写し方になる。 */
    public void mark(long offset, long length) {
        if (offset < 0 || length < 0 || offset + length > size) {
            throw new IllegalArgumentException("dirty range out of bounds: " + offset + " + " + length + " > " + size);
        }
        explicit = true;
        if (length == 0) return;
        int l = (int) offset, h = (int) (offset + length);
        for (int s = 0; s < lo.length; s++) {
            if (l < lo[s]) lo[s] = l;
            if (h > hi[s]) hi[s] = h;
        }
    }

    /**
     * 面 {@code segment} へ写す範囲（印が無ければ全体）。始まりを上位 32 ビット、長さを下位 32 ビットに詰めた値（{@link #offset}・
     * {@link #length} で読む）。写すものが無ければ -1。写したら {@link #flushed} を呼ぶ。
     */
    public long pending(int segment) {
        if (!explicit) return size;
        int l = lo[segment], h = hi[segment];
        return h <= l ? -1L : ((long) l << 32) | (h - l);
    }

    /** 面 {@code segment} へ写した（その面の範囲だけを消す。他の面の未転送の範囲は残る）。 */
    public void flushed(int segment) {
        lo[segment] = Integer.MAX_VALUE;
        hi[segment] = 0;
    }

    /** {@link #pending} の始まり。 */
    public static int offset(long range) {
        return (int) (range >>> 32);
    }

    /** {@link #pending} の長さ。 */
    public static int length(long range) {
        return (int) range;
    }
}
