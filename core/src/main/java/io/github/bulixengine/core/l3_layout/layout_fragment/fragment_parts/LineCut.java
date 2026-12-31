package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

import java.util.Arrays;

/**
 * あふれた行の切り方（{@code text-overflow}。{@code LineEllipsis}。BX-345 ㉒）。描く側だけが読み、行の片・原子・箱の分は元のまま（編集・当たり・
 * スクロールの範囲は切る前の並びを読む）。
 *
 * @param text    あふれた中身の代わりに描く文字列（描く順。空なら描かない）
 * @param x       文字列の左端（行の左端から）。{@code top} は行の上端から文字の並び（高さ {@code height}）の上端まで、{@code base} は並びの上端から
 *                字を描くベースラインまで
 * @param from    見える片は {@code [from, to)}（片は見た目の順）
 * @param piece   途中で切る片（無ければ -1）。節の文字の {@code [start, end)} だけを、片の左端から {@code dx} に幅 {@code shown} で描く
 * @param hidden  描かない原子（どれも描くなら null）
 */
public record LineCut(String text, float x, float top, float width, float height, float base, int from, int to, int piece, int start, int end,
                      float dx, float shown, boolean[] hidden) {
    @Override
    public boolean equals(Object o) {
        return o instanceof LineCut c && c.text.equals(text) && Float.compare(c.x, x) == 0 && Float.compare(c.top, top) == 0
                && Float.compare(c.width, width) == 0 && Float.compare(c.height, height) == 0 && Float.compare(c.base, base) == 0
                && c.from == from && c.to == to && c.piece == piece && c.start == start && c.end == end && Float.compare(c.dx, dx) == 0
                && Float.compare(c.shown, shown) == 0 && Arrays.equals(c.hidden, hidden);
    }

    @Override
    public int hashCode() {
        return text.hashCode() * 31 + Float.hashCode(x);
    }
}
