package io.github.bulixengine.core.l4_paint.paint_item;

import java.util.Arrays;

/**
 * 描画の上だけの平行移動（MOD のデスクトップのウィンドウのドラッグ）を {@link PaintItem} の外に持つ不変の表（BX-147。BX-273 から不変の値）。
 * 項目を完全に不変に保ったまま、変わる移動量だけをここに集める。
 *
 * <p>ビューは今の表を 1 つ参照で持ち、変えるたびに {@link #with}・{@link #without} が作る新しい表に差し替える（変わらなければ同じ実体を返す）。
 * 読み手（フレームの値・変形の木・描き直す範囲）は実体の {@code ==} で変化を知り、版の数を持たない（以前は可変の表と値の版・鍵の集合の版を持ち、
 * フレームごとに写しを作って描画器が版を比べていた。計画書 §1.16 の外れ 6）。</p>
 *
 * <p>呼び出し側は文字列の要素 ID で指定するので、文字列 ID を鍵にする。</p>
 */
public final class PaintOffsets {
    /** 空の表（移動量が無い描画経路の既定値）。 */
    public static final PaintOffsets EMPTY = new PaintOffsets(new String[0], new float[0]);

    private final String[] ids;
    /** 項目ごとに dx, dy の順。 */
    private final float[] coords;

    private PaintOffsets(String[] ids, float[] coords) {
        this.ids = ids;
        this.coords = coords;
    }

    /**
     * 要素 {@code id} の平行移動を {@code (dx, dy)} にした表。値が同じなら {@code this}。まだ無い要素に {@code (0, 0)} を入れたときも登録する
     * （登録された要素があるとカリングを切る。{@link #isEmpty}）。
     */
    public PaintOffsets with(String id, float dx, float dy) {
        if (id == null || id.isEmpty()) return this;
        int i = indexOf(id);
        if (i >= 0) {
            if (Float.compare(coords[i * 2], dx) == 0 && Float.compare(coords[i * 2 + 1], dy) == 0) return this;
            float[] c = coords.clone();
            c[i * 2] = dx;
            c[i * 2 + 1] = dy;
            return new PaintOffsets(ids, c);
        }
        int n = ids.length;
        String[] ni = Arrays.copyOf(ids, n + 1);
        float[] nc = Arrays.copyOf(coords, n * 2 + 2);
        ni[n] = id;
        nc[n * 2] = dx;
        nc[n * 2 + 1] = dy;
        return new PaintOffsets(ni, nc);
    }

    /** 要素 {@code id} の平行移動を外した表。無ければ {@code this}。 */
    public PaintOffsets without(String id) {
        int i = id == null ? -1 : indexOf(id);
        if (i < 0) return this;
        int n = ids.length;
        if (n == 1) return EMPTY;
        String[] ni = new String[n - 1];
        float[] nc = new float[(n - 1) * 2];
        System.arraycopy(ids, 0, ni, 0, i);
        System.arraycopy(ids, i + 1, ni, i, n - 1 - i);
        System.arraycopy(coords, 0, nc, 0, i * 2);
        System.arraycopy(coords, i * 2 + 2, nc, i * 2, (n - 1 - i) * 2);
        return new PaintOffsets(ni, nc);
    }

    private int indexOf(String id) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == id || ids[i].equals(id)) return i;
        }
        return -1;
    }

    public float dx(String id) {
        int i = ids.length == 0 || id == null ? -1 : indexOf(id);
        return i < 0 ? 0f : coords[i * 2];
    }

    public float dy(String id) {
        int i = ids.length == 0 || id == null ? -1 : indexOf(id);
        return i < 0 ? 0f : coords[i * 2 + 1];
    }

    public float dx(PaintItem el) {
        if (ids.length == 0 || el == null || el.type() != ElementType.NODE) return 0f;
        return dx(el.id());
    }

    public float dy(PaintItem el) {
        if (ids.length == 0 || el == null || el.type() != ElementType.NODE) return 0f;
        return dy(el.id());
    }

    /** 項目自身の基準移動量にこの表の平行移動を足した実効 X 移動量。 */
    public float translateX(PaintItem el) {
        float d = dx(el);
        return d == 0f ? el.translateX() : el.translateX() + d;
    }

    /** 項目自身の基準移動量にこの表の平行移動を足した実効 Y 移動量。 */
    public float translateY(PaintItem el) {
        float d = dy(el);
        return d == 0f ? el.translateY() : el.translateY() + d;
    }

    public boolean isEmpty() { return ids.length == 0; }
    public int size() { return ids.length; }
    public String idAt(int i) { return ids[i]; }
    public float dxAt(int i) { return coords[i * 2]; }
    public float dyAt(int i) { return coords[i * 2 + 1]; }
}
