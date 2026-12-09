package com.nishiyu.enderframelib.core.layout.fragment;

/**
 * 段組の容器の希少な出力（M3c・M8-7。{@link LayoutFragment#columns}）。段組でない箱は持たない（null）ので、通常の断片の大きさは変わらない。
 *
 * @param rules  列の間の線（{@code column-rule}）。矩形 {x, y, w, h} を border-box 基準で 4 つずつ並べた値。無ければ null
 * @param breaks 断片化の器（{@link Fragmentainer}）を受けて組んだとき、次の器へ移る位置（border-box の上端から。昇順）。器を受けなければ null
 */
record ColumnOutput(float[] rules, float[] breaks) {
    static ColumnOutput of(float[] rules, float[] breaks) {
        return rules == null && breaks == null ? null : new ColumnOutput(rules, breaks);
    }
}
