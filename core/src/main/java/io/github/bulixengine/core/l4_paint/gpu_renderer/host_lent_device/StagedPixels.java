package io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * GPU へ送る画素を、溜めた命令（{@link LentFrame}）を流すまで置いておく直接のバッファの組（BX-398）。描画器はここを借りて直に書く（{@link #borrow}）ので、
 * 大きな画像と動画の画素を余分に写さない。流し終えたら {@link #clear} で空けて使い回し、しばらく使わない分は手放す。
 */
final class StagedPixels {
    /** 溜めておく画素のバイトの目安: これを超えるなら、使い手が先に流す（1 枚でこれより大きい画素は、それだけで置く）。 */
    static final int LIMIT = 16 << 20;
    private static final int FIRST = 64 << 10;
    /** 使わない置き場を手放すまでに空けた回数。 */
    private static final int IDLE = 120;

    /** 1 続きの置き場。 */
    private static final class Chunk {
        /** 書く口（範囲は動かさない）と、流すときに読む口（{@link #view} が範囲を動かして使い回す）。 */
        final ByteBuffer bytes, reader;
        int used, idle;

        Chunk(int size) {
            bytes = ByteBuffer.allocateDirect(size);
            reader = bytes.duplicate();
        }
    }

    private final List<Chunk> chunks = new ArrayList<>();
    private int used;
    /** 最後に貸した範囲。 */
    private ByteBuffer lent;
    private Chunk lentFrom;
    private int lentAt;
    /** {@link #put} が置いた場所。 */
    private Chunk from;
    private int at;

    /** 今置いてあるバイト。 */
    int used() { return used; }

    /** 確保してあるバイト。 */
    long held() {
        long all = 0;
        for (Chunk c : chunks) all += c.bytes.capacity();
        return all;
    }

    /** {@code size} バイトの書く場所を貸す（並びは大きい桁から。書き終えたら、そのまま {@link #put} へ渡す）。 */
    ByteBuffer borrow(int size) {
        take(size);
        lentFrom = from;
        lentAt = at;
        return lent = from.bytes.slice(at, size).order(ByteOrder.BIG_ENDIAN);
    }

    /** {@code pixels} の {@code position} から {@code size} バイトを置く（借りた場所そのものなら写さない）。場所は {@link #chunk}・{@link #offset}。 */
    void put(ByteBuffer pixels, int size) {
        if (pixels == lent) {
            from = lentFrom;
            at = lentAt + pixels.position();
            return;
        }
        take(size);
        from.bytes.put(at, pixels, pixels.position(), size);
    }

    /** {@link #put} が置いた置き場（{@link #view} へ渡す印）と、その中の位置。 */
    Object chunk() { return from; }

    int offset() { return at; }

    /** 置き場 {@code chunk} の {@code offset} から {@code size} バイト（同じ置き場を次に見るまで使える）。 */
    static ByteBuffer view(Object chunk, int offset, int size) {
        return ((Chunk) chunk).reader.clear().limit(offset + size).position(offset);
    }

    private void take(int size) {
        int need = size + 7 & ~7;
        from = null;
        long held = 0;
        for (Chunk c : chunks) {
            held += c.bytes.capacity();
            if (from == null && need <= c.bytes.capacity() - c.used) from = c;
        }
        if (from == null) chunks.add(from = new Chunk(Math.max(need, (int) Math.min(LIMIT, Math.max(FIRST, 2 * held)))));
        at = from.used;
        from.used += need;
        used += need;
    }

    /** 流し終えた（か捨てた）: 全て空ける。 */
    void clear() {
        for (int i = chunks.size() - 1; i >= 0; i--) {
            Chunk c = chunks.get(i);
            c.idle = c.used == 0 ? c.idle + 1 : 0;
            c.used = 0;
            if (c.idle > IDLE) chunks.remove(i);
        }
        used = 0;
        lent = null;
        lentFrom = from = null;
    }
}
