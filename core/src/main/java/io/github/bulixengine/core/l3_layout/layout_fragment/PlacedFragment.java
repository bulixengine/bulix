package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.OofPath;
import io.github.bulixengine.core.l3_layout.constraint_space.AnchorScrollInput;
import io.github.bulixengine.core.l3_layout.constraint_space.Edges;

/**
 * 包含ブロックが置いた流れの外の断片（{@code position: absolute / fixed}）。{@code x}, {@code y} は包含ブロックの断片の
 * border-box 基準の、この断片の border-box の左上。不変。
 *
 * <p>{@code margins} は {@code position-try} の候補が余白を入れ替えたときの使った余白（包含ブロックの論理の辺。{@code flip-block} など。G8）。
 * スタイルどおりなら null。{@code follow} はスクロールコンテナの中のアンカーに合わせて置いた箱のスクロールへの追従の入力
 * （{@link AnchorScrollInput}。G8）。それ以外は null。</p>
 *
 * <p>{@code path} は包含ブロックの流れの子からこの箱までの道（{@link OofPath}。流れの外の箱だけが持ち、{@code <legend>}・外側のマーカー・行の中の
 * 原子は null）。描画は流れの外の層を子の並びの文書の順の位置（道の先頭 {@link #via}）へ差し込み（DOM の順を引かない。BX-330 ②）、道の上の
 * 重ねの文脈の層の子に置く（BX-313 ①）。</p>
 */
public record PlacedFragment(LayoutFragment frag, float x, float y, Edges margins, AnchorScrollInput follow, OofPath path) {
    public PlacedFragment(LayoutFragment frag, float x, float y) {
        this(frag, x, y, null, null, null);
    }

    /** 包含ブロックの流れの子から箱までの道 {@code path} の箱を置いた断片。 */
    public PlacedFragment(LayoutFragment frag, float x, float y, OofPath path) {
        this(frag, x, y, null, null, path);
    }

    /** 包含ブロックの流れの子のうちこの箱を含むもの（道の先頭。道が無ければ箱そのもの）。 */
    public io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode via() {
        return path != null ? path.box : frag.box;
    }

    /** 置いた断片の並び {@code a} の後ろに {@code b} を足す（どちらかが null ならもう一方）。 */
    public static PlacedFragment[] concat(PlacedFragment[] a, PlacedFragment[] b) {
        if (a == null) return b;
        if (b == null) return a;
        PlacedFragment[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
