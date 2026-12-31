package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Rasterizer;

/**
 * {@code clip-path} の図形 {@link ClipShape} の、層の画素（デバイス画素）の上の覆い率（CPU。BX-323B ②）。
 *
 * <p>辺が {@link ClipShape#MAX_EDGES} 本までの図形は、GPU のシェーダーと同じ式で画素の中心から図形までの距離を測る（{@link ClipShape#coverage}）。
 * それを越える多角形（{@link ClipShape#rasterized}）は、辺を描く変換 {@code pose} でデバイス画素へ写し、切る範囲だけをスキャンラインで塗った
 * 覆い率（ラスタマスク）にする。画素ごとに全ての辺を測る費用（画素 × 辺）を、塗る費用（画素 + 辺 × 行）にする。GPU の描画器はこの図形の層を
 * CPU の層で描くので、どちらの描画器でも同じ画素になる。辺をデバイス画素へ写すのは変換の後なので、将来 3D の変換（{@code Matrix4x4}）を持つときは
 * 写し方だけを足せばよい。
 */
final class ClipCoverage {
    private final ClipShape shape;
    private final Matrix2D inv;
    private final float scale;
    /** ラスタで切るときの覆い率（範囲の左上が原点。何も塗られなければ null）。 */
    private final Rasterizer.Coverage raster;
    private final int ox, oy;

    private ClipCoverage(ClipShape shape, Matrix2D inv, float scale, Rasterizer.Coverage raster, int ox, int oy) {
        this.shape = shape;
        this.inv = inv;
        this.scale = scale;
        this.raster = raster;
        this.ox = ox;
        this.oy = oy;
    }

    /**
     * 図形 {@code shape}（箱の座標）を、変換 {@code pose}（箱の座標 → デバイス画素）で範囲 {@code region}（{@code {x0, y0, x1, y1}}。デバイス画素）の
     * 上の覆い率にする。{@code pose} が逆を持たなければ null（切らない。以前と同じ）。
     */
    static ClipCoverage of(ClipShape shape, Matrix2D pose, int[] region) {
        Matrix2D inv = pose.invert();
        if (inv == null) return null;
        float scale = LayerFx.shapeScale(pose);
        if (!shape.rasterized()) return new ClipCoverage(shape, inv, scale, null, 0, 0);
        float[] d = shape.data();
        int n = d.length / 4;
        int x0 = region[0], y0 = region[1];
        double[] edges = new double[n * 4];
        for (int i = 0; i < n * 2; i++) {
            double x = d[i * 2], y = d[i * 2 + 1];
            edges[i * 2] = pose.applyX(x, y) - x0;
            edges[i * 2 + 1] = pose.applyY(x, y) - y0;
        }
        Rasterizer.Coverage cov = Rasterizer.fillEdges(edges, n, shape.evenOdd(), region[2] - x0, region[3] - y0);
        return new ClipCoverage(shape, inv, scale, cov, x0, y0);
    }

    /** デバイス画素 {@code (x, y)} の覆い率（0〜1）。 */
    float at(int x, int y) {
        if (!shape.rasterized()) return shape.coverage(inv, scale, x, y);
        return raster == null ? 0f : raster.at(x - ox, y - oy) / 255f;
    }
}
