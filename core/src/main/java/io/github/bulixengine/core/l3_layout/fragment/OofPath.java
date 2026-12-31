package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxNode;

/**
 * 流れの外の箱（{@code position: absolute / fixed}）を包含ブロックまで持ち上げた道（BX-313 ①）: 包含ブロックの流れの子から箱自身までの箱の列
 * （外側が先）。子から持ち上げるたびに持ち上げた子を外側へ足す（{@link OutOfFlow.Pending#lift}）。不変。
 *
 * <p>先頭（{@link #box}）は包含ブロックの流れの子のうち箱を含むもの（以前の {@code via}）で、描画が流れの外の層を文書の順の位置へ差し込むのに読む。
 * 描画はさらに、道の上の重ねの文脈（不透明度・{@code clip-path}・{@code isolation} など。包含ブロックを作らない）の層の子に流れの外の層を置く
 * （位置・スクロール・切り抜きは包含ブロックに従う。{@code OofRouter}）。行の中の箱は、行の外側から開いているインラインの箱を全て持つ。</p>
 */
public final class OofPath {
    /** この段の箱（先頭なら包含ブロックの流れの子）。 */
    public final BoxNode box;
    /** 1 段内側の道（箱自身の段なら null）。 */
    public final OofPath inner;

    private OofPath(BoxNode box, OofPath inner) {
        this.box = box;
        this.inner = inner;
    }

    /** 箱自身だけの道。 */
    public static OofPath of(BoxNode box) {
        return new OofPath(box, null);
    }

    /** 行の中の箱 {@code n} の道（行の外側から開いているインラインの箱 {@code open} を外側から通る）。 */
    static OofPath inOpen(BoxNode n, java.util.List<InlineSpans.Open> open) {
        OofPath p = of(n);
        for (int k = open.size() - 1; k >= 0; k--) p = p.lift(open.get(k).box);
        return p;
    }

    /** 外側に {@code outer} を足した道（null なら自分。箱を持たない匿名の行の塊は段にしない）。 */
    public OofPath lift(BoxNode outer) {
        return outer == null || outer == box ? this : new OofPath(outer, this);
    }

    /** 自分（外側。最後の段は置いた流れの外の箱）の後に {@code in} を続けた道（流れの外の箱の中から上へ渡った {@code fixed}）。 */
    public OofPath then(OofPath in) {
        if (in == null) return this;
        return new OofPath(box, inner == null ? in : inner.then(in));
    }
}
