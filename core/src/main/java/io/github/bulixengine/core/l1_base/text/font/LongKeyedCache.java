package io.github.bulixengine.core.l1_base.text.font;

import java.util.Arrays;

/**
 * {@code long} の鍵 → 値の、上限つきの覚え（開番地法・線形探索。BX-365G で fastutil の {@code Long2ObjectOpenHashMap} から替えた）。
 * 引くときに鍵を箱に詰めないので、描くたびに引くカラー字形の覚え（{@link ColorGlyphs}）が確保しない。消すのは {@link #clear} だけ
 * （1 件ずつは消さない）。上限 {@code limit} 件を超えて足すと、足す前に全てを捨てる（以前の覚えと同じ破棄の条件）。
 *
 * <p>同期しない: 呼び手が排他する。値に null は置けない（無いことを表す）。</p>
 */
final class LongKeyedCache<V> {
    private static final int INITIAL = 16;

    private final int limit;
    private long[] keys;
    private Object[] values;
    private int size;

    /** 上限 {@code limit} 件（1 以上）の空の覚え。器は最初に足すときに作る。 */
    LongKeyedCache(int limit) {
        if (limit < 1) throw new IllegalArgumentException("limit");
        this.limit = limit;
    }

    /** 鍵 {@code key} の値（無ければ null）。 */
    @SuppressWarnings("unchecked")
    V get(long key) {
        if (size == 0) return null;
        int mask = keys.length - 1;
        for (int i = slot(key, mask); ; i = (i + 1) & mask) {
            Object v = values[i];
            if (v == null) return null;
            if (keys[i] == key) return (V) v;
        }
    }

    /** 鍵 {@code key} に値 {@code value}（null でない）を置く。上限を超える新しい鍵なら、先に全てを捨てる。 */
    void put(long key, V value) {
        if (value == null) throw new NullPointerException("value");
        if (keys == null) {
            keys = new long[INITIAL];
            values = new Object[INITIAL];
        }
        int i = find(key);
        if (values[i] != null) {
            values[i] = value;
            return;
        }
        if (size >= limit) {
            clear();
            i = find(key);
        } else if ((size + 1) * 4 > keys.length * 3) { // 埋まりを 3/4 までに保つ（fastutil の既定と同じ）
            grow();
            i = find(key);
        }
        keys[i] = key;
        values[i] = value;
        size++;
    }

    /** 覚えている件数。 */
    int size() {
        return size;
    }

    /** 全てを捨てる（器の大きさは残す）。 */
    void clear() {
        if (values != null) Arrays.fill(values, null);
        size = 0;
    }

    /** 鍵 {@code key} の入っている番地か、入るはずの空きの番地。 */
    private int find(long key) {
        int mask = keys.length - 1;
        for (int i = slot(key, mask); ; i = (i + 1) & mask) {
            if (values[i] == null || keys[i] == key) return i;
        }
    }

    private void grow() {
        long[] oldKeys = keys;
        Object[] oldValues = values;
        keys = new long[oldKeys.length * 2];
        values = new Object[oldKeys.length * 2];
        int mask = keys.length - 1;
        for (int j = 0; j < oldKeys.length; j++) {
            if (oldValues[j] == null) continue;
            int i = slot(oldKeys[j], mask);
            while (values[i] != null) i = (i + 1) & mask;
            keys[i] = oldKeys[j];
            values[i] = oldValues[j];
        }
    }

    private static int slot(long key, int mask) {
        long h = key * 0x9E3779B97F4A7C15L; // 鍵の上位（字形番号）と下位（大きさのビット）を混ぜる
        return (int) (h ^ (h >>> 32)) & mask;
    }
}
