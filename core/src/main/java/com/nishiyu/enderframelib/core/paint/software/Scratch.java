package com.nishiyu.enderframelib.core.paint.software;

/** 実行時の作業表（区間の表）。タイルを処理するスレッドごとに 1 つ。 */
final class Scratch {
    final int[] a = new int[PixelOps.MAX_SPANS], b = new int[PixelOps.MAX_SPANS], c = new int[PixelOps.MAX_SPANS];
    /** 形の値の 1 行の区間（局所の x）と色（{@link Ring#row} の出力）と、その作業の 2 つ。 */
    final double[] lo = new double[Ring.MAX_ROW], hi = new double[Ring.MAX_ROW], tmp = new double[2];
    final int[] rc = new int[Ring.MAX_ROW];
    /** 描く範囲に触れる区間（{@link PixelOps#touchSpan} の出力）。 */
    final int[] span = new int[2];
}
