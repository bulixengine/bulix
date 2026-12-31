package io.github.bulixengine.core.l1_base.media.os_decoder;

/**
 * 復号して ARGB にしたまだ見せていないフレームの輪（計画書 §3.8 BX-216 ③）。書くのは復号のスレッドだけ、読むのは見せる側だけで、
 * 書き手は {@link #reserve} で空きの枠を受け取ってロックの外で色を変換し、{@link #commit} で見せられる列へ入れる。
 * 呼び手（{@link DemuxFeed}）が全ての口を 1 つのロックで囲む。枠の配列は初めて使うときに作る（1080p で 1 枠 8 MB）。
 */
final class FrameRing {
    private final int pixels;
    private final int[][] slots;
    private final long[] pts;
    private int head, count;
    private boolean reserved;

    FrameRing(int capacity, int pixels) {
        this.pixels = pixels;
        this.slots = new int[capacity][];
        this.pts = new long[capacity];
    }

    boolean full() {
        return count + (reserved ? 1 : 0) >= slots.length;
    }

    boolean isEmpty() {
        return count == 0;
    }

    /** 空きの枠（書き手が色を変換する先）。満ちていれば null。{@link #commit} か {@link #cancel} まで他の書き手に渡さない。 */
    int[] reserve() {
        if (full()) return null;
        reserved = true;
        int i = (head + count) % slots.length;
        if (slots[i] == null) slots[i] = new int[pixels];
        return slots[i];
    }

    void commit(long ptsMicros) {
        pts[(head + count) % slots.length] = ptsMicros;
        count++;
        reserved = false;
    }

    /** 見せていないフレームを全て捨てる（位置の移動。書き手が枠を受け取っていない間に呼ぶ）。 */
    void clear() {
        head = count = 0;
        reserved = false;
    }

    void cancel() {
        reserved = false;
    }

    /**
     * 時刻 {@code nowMicros} までのフレームを列から外し、最後のものを {@code dst} へ写す。写したら true、その時刻のフレームが無ければ false。
     * 外したうちで最後の時刻を {@code shown[0]} に書く。
     */
    boolean present(long nowMicros, int[] dst, long[] shown) {
        int k = -1;
        for (int i = 0; i < count && pts[(head + i) % slots.length] <= nowMicros; i++) k = i;
        if (k < 0) return false;
        int at = (head + k) % slots.length;
        System.arraycopy(slots[at], 0, dst, 0, Math.min(pixels, dst.length));
        shown[0] = pts[at];
        head = (head + k + 1) % slots.length;
        count -= k + 1;
        return true;
    }
}
