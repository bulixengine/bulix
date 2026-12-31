package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 流れの外の箱の静的位置（余白の箱の左上。座標系は持ち主が決める）。flex・grid の容器の子では静的位置が点でなく領域
 * （{@code areaW} × {@code areaH}。NaN なら点）で、箱の大きさが決まった後でその中を {@code alignX} / {@code alignY}
 * （0 = 始点・0.5 = 中央・1 = 終点）で揃える（CSS Flexbox §4.1・CSS Grid §9.4）。{@code next} はブロックの流れの子の間に置いた箱の、
 * 次の流れの中の子の番号（持ち主の子の流れの通し番号。子孫から渡った静的位置・行の中の静的位置は -1）: 段組の列の区切りがちょうどこの位置で
 * 次の子の前にあれば、箱は区切りの前の列に入る（BX-309 ⑨。{@code ColumnMarks#map}）。{@code path} は今の持ち主の流れの子から箱までの道
 * （{@link OofPath}。先頭は持ち主の流れの子のうち箱を含むもの: 直下の子なら箱そのもの、行の中なら行の外側で開いているインラインの箱。子から
 * 持ち上げるたびに {@link #lift} がその子を外側へ足す）。描画が流れの外の層を文書の順に差し込み、道の上の重ねの文脈の層の子に置く
 * （{@code PlacedFragment#path}。BX-330 ②・BX-313 ①）。
 */
public record PendingOof(BoxNode box, float x, float y, float areaW, float areaH, float alignX, float alignY, int next, OofPath path) {
    public static final PendingOof[] NONE = new PendingOof[0];

    PendingOof(BoxNode box, float x, float y) {
        this(box, x, y, Float.NaN, Float.NaN, 0, 0, -1, OofPath.of(box));
    }

    public PendingOof(BoxNode box, float x, float y, float areaW, float areaH, float alignX, float alignY) {
        this(box, x, y, areaW, areaH, alignX, alignY, -1, OofPath.of(box));
    }

    /** 持ち主の流れの子のうち箱を含むもの（道の先頭）。 */
    public BoxNode via() {
        return path.box;
    }

    /** 同じ持ち主の中で静的位置をずらす（持ち主の子の間の位置ではなくなる）。 */
    public PendingOof shift(float dx, float dy) {
        return dx == 0 && dy == 0 && next < 0 ? this : new PendingOof(box, x + dx, y + dy, areaW, areaH, alignX, alignY, -1, path);
    }

    /**
     * 同じ持ち主の中で静的位置を {@code (x, y)} に置き直す（行を閉じて行の位置が決まった箱・ブロックの流れの子。BX-344）。{@code end} なら
     * 点は箱の右の辺（静的位置の包含ブロックの {@code direction} が rtl: {@code right} を静的位置にする。CSS 2.2 §10.3.7）で、
     * 幅 0 の領域の終わりに揃える（{@code OrthogonalFlow} が軸の逆になった点を写すのと同じ形）。
     */
    public PendingOof at(float x, float y, boolean end) {
        return end ? new PendingOof(box, x, y, 0, areaH, 1, alignY, next, path) : new PendingOof(box, x, y, areaW, areaH, alignX, alignY, next, path);
    }

    /**
     * 流れの子 {@code child} の断片の静的位置を持ち主の座標へ持ち上げる（道の外側に {@code child} を足す。子が箱を持たない匿名の行の塊なら
     * 行が決めたまま）。
     */
    public PendingOof lift(float dx, float dy, BoxNode child) {
        return new PendingOof(box, x + dx, y + dy, areaW, areaH, alignX, alignY, -1, path.lift(child));
    }

    /** 静的位置を {@code (dx, dy)} ずらし、持ち主の流れの子の {@code next} 番目の前に置いた箱として。 */
    public PendingOof before(float dx, float dy, int next) {
        return new PendingOof(box, x + dx, y + dy, areaW, areaH, alignX, alignY, next, path);
    }

    /** 道の外側に、断片を持ち上げずに通る箱 {@code outer} を足す（表のセルの上の行・行グループ）。 */
    public PendingOof through(BoxNode outer) {
        return new PendingOof(box, x, y, areaW, areaH, alignX, alignY, next, path.lift(outer));
    }

    /** 持ち主の塊の静的位置を持ち主の座標へ移し、次の子の番号に塊の最初の子の通し番号 {@code base} を足す。 */
    public PendingOof inFlow(float dx, float dy, int base) {
        return dx == 0 && dy == 0 && (next < 0 || base == 0) ? this
                : new PendingOof(box, x + dx, y + dy, areaW, areaH, alignX, alignY, next < 0 ? -1 : next + base, path);
    }

    /** 領域の中で、余白の箱の幅 {@code outerW}・高さ {@code outerH} の箱を揃えるずれ {dx, dy}。 */
    public float dx(float outerW) {
        return Float.isNaN(areaW) ? 0 : aligned(alignX, areaW - outerW);
    }

    public float dy(float outerH) {
        return Float.isNaN(areaH) ? 0 : aligned(alignY, areaH - outerH);
    }

    /** 余り {@code free} のうち始まりの側に入る分（{@code factor} は始まり 0・中央 0.5・終わり 1）。中央は流れの中の揃えと同じ丸め。 */
    private static float aligned(float factor, float free) {
        return factor == 0.5f ? LayoutUnit.share(free, 2) : factor * free;
    }
}
