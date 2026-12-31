package io.github.bulixengine.core.l3_layout.layout_fragment;

/**
 * 段組の容器の希少な出力（BX-185・BX-309。{@link LayoutFragment#columns}）。段組でない箱は持たない（null）ので、通常の断片の大きさは変わらない。
 *
 * @param rules      列の間の線（{@code column-rule}）。矩形 {x, y, w, h} を border-box 基準で 4 つずつ並べた値。無ければ null
 * @param breaks     断片化の器（{@code Fragmentainer}）を受けて組んだとき、次の器へ移る位置（border-box の上端から。昇順）。器を受けなければ null
 * @param whole      列に分ける前の、列の幅で組んだ中身の子の流れ（次のフレームの前回の結果。子のチャンクを {@code BoxChunk ==} で使い回す。
 *                   無ければ null）
 * @param wholeLines 列に分ける前の、容器自身の行（同じく前回の結果。無ければ null）
 * @param shortage   器を受けて組んだとき、器の高さをどれだけ伸ばせば器の切れ目が変わり得るか（{@code minSpaceShortage}。分からなければ NaN、
 *                   器を受けなければ無限。外側の段組の釣り合わせが読む。BX-309 ⑧）
 */
public record ColumnOutput(float[] rules, float[] breaks, ChunkedFlow whole, LineFragment[] wholeLines, float shortage) {
    public static ColumnOutput of(float[] rules, float[] breaks, ChunkedFlow whole, LineFragment[] wholeLines, float shortage) {
        return rules == null && breaks == null && whole == null && wholeLines == null ? null
                : new ColumnOutput(rules, breaks, whole, wholeLines, shortage);
    }
}
