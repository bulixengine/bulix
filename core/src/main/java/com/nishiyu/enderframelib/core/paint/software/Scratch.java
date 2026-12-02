package com.nishiyu.enderframelib.core.paint.software;

/** 実行時の作業表（区間の表）。タイルを処理するスレッドごとに 1 つ。 */
final class Scratch {
    final int[] a = new int[PixelOps.MAX_SPANS], b = new int[PixelOps.MAX_SPANS], c = new int[PixelOps.MAX_SPANS];
    final double[] out = new double[2];
}
