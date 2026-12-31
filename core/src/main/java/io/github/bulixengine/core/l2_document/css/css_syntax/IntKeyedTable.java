package io.github.bulixengine.core.l2_document.css.css_syntax;

import java.util.Arrays;

/**
 * {@code int} の鍵 → 値の表（開番地法・線形探索・消すときは後ろの項を詰め直す）。補間の書き手（{@code StyleAnimator}）の下書きの曲線と保留の
 * 開始を持つ（BX-365G で fastutil の {@code Int2ObjectOpenHashMap} から替えた。JDK の表は鍵を箱に詰め、項ごとに 1 つの物を作るので、hover で
 * 遷移を始めるフレームの確保が増えた）。鍵と値を 2 本の配列に持ち、引く・置く・消すときに確保しない（器を広げるときだけ）。
 *
 * <p>同期しない（論理のスレッドの書き手だけが使う）。値に null は置けない（無いことを表す）。</p>
 */
public final class IntKeyedTable<V> {
    private static final int[] NO_KEYS = new int[0];
    private static final Object[] NO_VALUES = new Object[0];

    private int[] keys = NO_KEYS;
    private Object[] values = NO_VALUES;
    private int size;

    /** 空の表（器は最初に置くときに作る）。 */
    public IntKeyedTable() {
    }

    /** {@code expected} 件を広げずに置ける空の表。 */
    public IntKeyedTable(int expected) {
        if (expected > 0) allocate(capacityFor(expected));
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /** 鍵 {@code key} の値（無ければ null）。 */
    @SuppressWarnings("unchecked")
    public V get(int key) {
        if (size == 0) return null;
        int mask = keys.length - 1;
        for (int i = slot(key, mask); ; i = (i + 1) & mask) {
            Object v = values[i];
            if (v == null) return null;
            if (keys[i] == key) return (V) v;
        }
    }

    public boolean containsKey(int key) {
        return get(key) != null;
    }

    /** 鍵 {@code key} に値 {@code value}（null でない）を置き、前の値（無ければ null）を返す。 */
    @SuppressWarnings("unchecked")
    public V put(int key, V value) {
        if (value == null) throw new NullPointerException("value");
        if (keys.length == 0) allocate(capacityFor(1));
        int i = find(key);
        Object old = values[i];
        if (old != null) {
            values[i] = value;
            return (V) old;
        }
        if ((size + 1) * 4 > keys.length * 3) { // 埋まりを 3/4 までに保つ
            rehash(keys.length * 2);
            i = find(key);
        }
        keys[i] = key;
        values[i] = value;
        size++;
        return null;
    }

    /** 鍵 {@code key} を消し、消した値（無ければ null）を返す。後ろに続く項を詰め直す（消した印を残さない）。 */
    @SuppressWarnings("unchecked")
    public V remove(int key) {
        if (size == 0) return null;
        int mask = keys.length - 1;
        int i = find(key);
        Object old = values[i];
        if (old == null) return null;
        int hole = i;
        for (int j = (hole + 1) & mask; values[j] != null; j = (j + 1) & mask) {
            int home = slot(keys[j], mask);
            // 項 j の本来の番地が穴より後ろ（穴から j までの間）にあれば動かさない
            boolean between = hole <= j ? (hole < home && home <= j) : (hole < home || home <= j);
            if (between) continue;
            keys[hole] = keys[j];
            values[hole] = values[j];
            hole = j;
        }
        values[hole] = null;
        size--;
        return (V) old;
    }

    /** 全てを消す（器の大きさは残す）。 */
    public void clear() {
        if (size == 0) return;
        Arrays.fill(values, null);
        size = 0;
    }

    /** 鍵を昇順に並べた新しい列。 */
    public int[] sortedKeys() {
        if (size == 0) return NO_KEYS;
        int[] out = new int[size];
        int n = 0;
        for (int i = 0; i < values.length; i++) if (values[i] != null) out[n++] = keys[i];
        Arrays.sort(out);
        return out;
    }

    private int find(int key) {
        int mask = keys.length - 1;
        for (int i = slot(key, mask); ; i = (i + 1) & mask) {
            if (values[i] == null || keys[i] == key) return i;
        }
    }

    private void allocate(int capacity) {
        keys = new int[capacity];
        values = new Object[capacity];
    }

    private void rehash(int capacity) {
        int[] oldKeys = keys;
        Object[] oldValues = values;
        allocate(capacity);
        int mask = capacity - 1;
        for (int j = 0; j < oldKeys.length; j++) {
            if (oldValues[j] == null) continue;
            int i = slot(oldKeys[j], mask);
            while (values[i] != null) i = (i + 1) & mask;
            keys[i] = oldKeys[j];
            values[i] = oldValues[j];
        }
    }

    /** {@code expected} 件を埋まり 3/4 までで置ける最小の 2 の冪（4 以上）。 */
    private static int capacityFor(int expected) {
        int need = (int) Math.min(1 << 30, (expected * 4L + 2) / 3); // ⌈4n/3⌉
        return need <= 4 ? 4 : Integer.highestOneBit(need - 1) << 1;
    }

    private static int slot(int key, int mask) {
        int h = key * 0x9E3779B9; // 番号の連なり（要素の番号・疑似要素の印）を散らす
        return (h ^ (h >>> 16)) & mask;
    }
}
