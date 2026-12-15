package com.nishiyu.enderframelib.core.paint.model;

/**
 * 画像の項目が、画像を横 {@code x} 個・縦 {@code y} 個の格子に並べた 1 枚として描くこと（M9-3B）。敷き詰めの背景・マスクの層は、小さな画像を
 * 1 枚ずつ項目にせず、数枚分をまとめた項目で並べる（項目の箱 = 画像 {@code x × y} 枚分）。並べた画素は描画器の画像の読み手が元の画素ごとに
 * 1 度だけ作る（{@code PaintResources#repeated}）ので、どの描画器も普通の画像として描く。
 *
 * <p>何が壊れていたか: 以前は 1 枚を 1 項目にして 1 層 400 項目で打ち切ったので、15×15 の画像を敷いた箱は上の数行だけ、1×1 の画像は 400 画素
 * だけを描いた。</p>
 */
public record ImageRepeat(int x, int y) {
    public ImageRepeat {
        if (x < 1 || y < 1) throw new IllegalArgumentException("x, y >= 1: " + x + ", " + y);
    }
}
