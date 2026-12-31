package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

/** 実行時の作業表（区間の表）。帯を処理するスレッドごとに 1 つ。 */
public final class Scratch {
    final int[] a = new int[PixelOps.MAX_SPANS], b = new int[PixelOps.MAX_SPANS], c = new int[PixelOps.MAX_SPANS];
    /** 形の値の 1 行の区間（局所の x）と色（{@link Ring#row} の出力）と、その作業の 2 つ。 */
    final double[] lo = new double[Ring.MAX_ROW], hi = new double[Ring.MAX_ROW], tmp = new double[2];
    final int[] rc = new int[Ring.MAX_ROW];
    /** 描く範囲に触れる区間（{@link PixelOps#touchSpan} の出力）。 */
    final int[] span = new int[2];
    /** 勾配の 1 行の作業表（表の中の位置・升・重み。{@link GradientRamp#paintRow}）。 */
    float[] rowT = new float[0];
    int[] rowJ = new int[0], rowW = new int[0];
    /** 縦に一定の行の控え: 縁の画素の列と色（{@link PixelOps.PaintOp}）。 */
    final int[] edgeX = new int[32], edgeC = new int[32];
    /** 今の行で切り抜きの被覆率が 1 の区間（デバイス画素の中心。{@link Ring#clipRow} の出力）。空なら lo > hi。 */
    double clipLo, clipHi;

    /** 勾配の 1 行の作業表を {@code n} 画素以上にする。 */
    void row(int n) {
        if (rowT.length >= n) return;
        rowT = new float[n]; rowJ = new int[n]; rowW = new int[n];
    }
}
