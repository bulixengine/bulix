package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 行に載った文字の断片（{@code LineFragment#pieces}）: 文字の節 {@code text} の {@code [start, end)}（正規化済みの文字列の位置）を、行の左端から {@code x} に幅 {@code width} で置く。
 * 縦はレイアウトが {@code vertical-align} まで決めた位置の記録（BX-308 ④。描画とはみ出しの計算は読むだけで、ベースラインの式を写さない）:
 * {@code top} は行の上端から文字の並び（高さ {@code height} = 自分の {@code line-height}）の上端まで、{@code base} は並びの上端から字を
 * 描くベースラインまで、{@code descent} は字を描くベースラインから書体の内容領域の下端まで（{@code Baselines}。最初の行の書式も込み）。
 * 右から左の段に置いたか・行の末のハイフンは行の印（{@code LineFragment#rtl(int)}・{@code LineFragment#hyphen(int)}）。
 */
public record LinePiece(BoxNode text, int start, int end, float x, float width, float top, float height, float base, float descent) {
    /** 相対位置の箱の中の片を {@code (dx, dy)} だけずらした片（BX-322 ⓪）。 */
    public LinePiece moved(float dx, float dy) {
        return new LinePiece(text, start, end, x + dx, width, top + dy, height, base, descent);
    }

    /** 横の位置と幅だけを変えた片（両端揃え・語への分割）。 */
    public LinePiece at(int start, int end, float x, float width) {
        return new LinePiece(text, start, end, x, width, top, height, base, descent);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LinePiece p && p.text == text && p.start == start && p.end == end
                && Float.compare(p.x, x) == 0 && Float.compare(p.width, width) == 0 && Float.compare(p.top, top) == 0
                && Float.compare(p.height, height) == 0 && Float.compare(p.base, base) == 0 && Float.compare(p.descent, descent) == 0;
    }

    @Override
    public int hashCode() {
        return (System.identityHashCode(text) * 31 + start) * 31 + end;
    }

    /** 載っている文字列（論理の順）。 */
    public String string() {
        return text.text.substring(start, end);
    }
}
