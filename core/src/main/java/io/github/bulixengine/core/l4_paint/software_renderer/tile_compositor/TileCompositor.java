package io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.LayerFx;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.Rows;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 保つ層の合成の並べ方と並列（BX-304。計画書 §1.20 決定 CO ④・§3.5d）: 段（画面と同じ座標の {@link TileSurface}）と保つ層（{@link LayerComposite.Plane}）を
 * 描く順に登録し、重ねる画面のタイルの列を、1 フレームに 1 度だけ並列に分けて（バリア 1 つ）、タイルごとに L1 に収まる 16 KB の作業用の画素
 * （並列の数ごとに 1 枚）の上で、塗りの色 → 段と層を描く順に重ね、最後に画面へ 1 度だけ写す。
 *
 * <p>以前（BX-301 まで）は、重ねる範囲の矩形ごとに画面を塗りの色で消し、段 1 枚・層 1 枚ごとに画面の行を並列に分けて重ねた（段と層の数 × 矩形の
 * 数だけバリアがあり、行の幅の大きな画面の画素を段と層の数だけ読み書きした）。</p>
 *
 * <p>タイルは画面の 64×64 の格子（{@code DamageRegion} と同じ）で、重ねるのはタイルの全部。タイルの中の描き直す範囲の外の画素も、同じ段と層から
 * 同じ式で作り直すので前のフレームの絵と同じ（層の読む点は層の範囲の左端から決まり、タイルや範囲に依らない。{@link LayerComposite}）。</p>
 *
 * <p>描画は 1 スレッド（{@link #run} の中だけが並列）。スレッドセーフではない。</p>
 */
public final class TileCompositor {
    private static final int SIZE = TileSurface.SIZE, SHIFT = TileSurface.SHIFT;

    private final int w, h, cols, rows;
    /** 描く順の段と層（段は {@link #segs} の要素、層は {@link #planes} の要素。{@code kinds} が真なら層）。 */
    private TileSurface[] segs = new TileSurface[8];
    private LayerComposite.Plane[] planes = new LayerComposite.Plane[8];
    private boolean[] kinds = new boolean[8];
    private int count, layerCount;
    /** 重ねる画面のタイルの番号（{@code ty * cols + tx}）。 */
    private int[] tiles;
    private int tileCount;
    /** 並列の数ごとの作業用のタイルと、層を読む行の区間の作業用の配列（BX-304。フレームをまたいで使い回す）。 */
    private int[][] scratch = new int[0][];
    private LayerComposite.Lane[] lanes = new LayerComposite.Lane[0];
    private final AtomicInteger next = new AtomicInteger();
    /** 診断: 重ねたタイルの画素の数の累計（{@code SceneRasterizer#untouchedPixels} の元）。 */
    long composited;

    public long composited() { return composited; }

    public TileCompositor(int w, int h) {
        this.w = w;
        this.h = h;
        this.cols = (w + SIZE - 1) >> SHIFT;
        this.rows = (h + SIZE - 1) >> SHIFT;
        this.tiles = new int[cols * rows];
    }

    /** 登録を空にする（フレームの合成の始め）。 */
    public void begin() {
        Arrays.fill(segs, 0, count, null);
        for (int i = 0; i < layerCount; i++) {
            planes[i].src = null;
            planes[i].clip = null;
        }
        count = 0;
        layerCount = 0;
        tileCount = 0;
    }

    /** 段の面（画面と同じ大きさ）を描く順の次に足す。 */
    public void segment(TileSurface s) {
        grow();
        segs[count] = s;
        kinds[count++] = false;
    }

    /** 保つ層を描く順の次に足す（写せない・範囲が空・不透明度が 0 なら足さない）。 */
    public void layer(TileSurface src, Matrix2D toDst, float opacity, BlendMode blend, Clip clip, int[] bounds) {
        if (layerCount == planes.length) planes = Arrays.copyOf(planes, layerCount * 2);
        LayerComposite.Plane p = planes[layerCount];
        if (p == null) p = planes[layerCount] = new LayerComposite.Plane();
        if (!p.set(src, toDst, opacity, blend, clip, bounds)) return;
        grow();
        segs[count] = null;
        kinds[count++] = true;
        layerCount++;
    }

    private void grow() {
        if (count < segs.length) return;
        segs = Arrays.copyOf(segs, count * 2);
        kinds = Arrays.copyOf(kinds, count * 2);
    }

    /** 画面の全部のタイルを重ねる。 */
    public void allTiles() {
        for (int t = 0; t < cols * rows; t++) tiles[t] = t;
        tileCount = cols * rows;
    }

    /** 画面のタイル {@code (tx, ty)} を重ねる（呼び出し側が重ならないように足す）。 */
    public void tile(int tx, int ty) {
        tiles[tileCount++] = ty * cols + tx;
    }

    /**
     * 足したタイルを、地の色 {@code fill}（事前乗算）の上に段と層を描く順に重ねて、下へ {@code under} を敷いて（根が閉じた群のフレーム。BX-322 ②）画面 {@code dst} へ写す。並列は {@link Rows#lanes} 本まで
     * で、タイルは先着の番号で配る（バリアは 1 つ）。小さな仕事は呼び出しスレッドだけで行う。
     */
    public void run(Pixmap dst, int fill, int under) {
        int n = tileCount;
        if (n == 0) return;
        long weight = 1;
        for (int i = 0; i < layerCount; i++) weight += planes[i].weight();
        composited += (long) n * TileSurface.AREA;
        int lanes = Rows.lanes();
        if (lanes < 2 || n < 2 || (long) n * TileSurface.AREA * weight < Rows.PARALLEL_MIN_PIXELS) lanes = 1;
        ensureScratch(lanes);
        if (lanes == 1) {
            for (int k = 0; k < n; k++) one(tiles[k], dst, fill, under, scratch[0], this.lanes[0]);
            return;
        }
        next.set(0);
        Rows.forEachIndex(lanes, lane -> {
            int[] s = scratch[lane];
            LayerComposite.Lane ln = this.lanes[lane];
            for (int k = next.getAndIncrement(); k < n; k = next.getAndIncrement()) one(tiles[k], dst, fill, under, s, ln);
        });
    }

    private void ensureScratch(int lanes) {
        if (scratch.length >= lanes) return;
        int[][] grown = Arrays.copyOf(scratch, lanes);
        LayerComposite.Lane[] ln = Arrays.copyOf(this.lanes, lanes);
        for (int k = scratch.length; k < lanes; k++) {
            grown[k] = new int[TileSurface.AREA];
            ln[k] = new LayerComposite.Lane();
        }
        scratch = grown;
        this.lanes = ln;
    }

    /** タイル {@code t} を作業用のタイル {@code s} の上で重ね、画面へ写す。 */
    private void one(int t, Pixmap dst, int fill, int under, int[] s, LayerComposite.Lane lane) {
        int tx = t % cols, ty = t / cols;
        int x0 = tx << SHIFT, y0 = ty << SHIFT, bw = Math.min(SIZE, w - x0), bh = Math.min(SIZE, h - y0);
        // 根が閉じた群なら段と層は透明の上で重ね（mix-blend-mode の層が UA の塗りの色と混ざらない）、写すときに塗りの色を下へ敷く（BX-322 ②）
        if (bw == SIZE) Arrays.fill(s, 0, bh << SHIFT, fill);
        else for (int y = 0; y < bh; y++) Arrays.fill(s, y << SHIFT, (y << SHIFT) + bw, fill);
        for (int i = 0, l = 0; i < count; i++) {
            if (kinds[i]) LayerComposite.layer(planes[l++], s, x0, y0, bw, bh, lane);
            else LayerComposite.segment(segs[i], t, s, bw, bh);
        }
        int[] d = dst.pixels();
        int dw = dst.width();
        for (int y = 0; y < bh; y++) {
            if (under != 0) LayerFx.under(s, y << SHIFT, (y << SHIFT) + bw, under);
            System.arraycopy(s, y << SHIFT, d, (y0 + y) * dw + x0, bw);
        }
    }

    private final LayerComposite.Plane pastePlane = new LayerComposite.Plane();

    /**
     * 保つ層 1 枚を、画面と同じ大きさの画素 {@code dst}（グループの層）の {@code [x0, x1) × [y0, y1)} に掛かる画面のタイルへ、描く順のこの位置で
     * 重ねる（BX-303。グループの効果の内側の層）。タイルごとに作業用のタイルへ写し、段と層の合成と同じ式（{@link LayerComposite#layer}）で重ねて
     * 戻す（層の読む点は層の範囲から決まり、タイルや範囲に依らない）。戻すのはタイルのうち範囲の中だけ（範囲の外の画素は変えない）。
     */
    public void paste(TileSurface src, Matrix2D toDst, float opacity, BlendMode blend, Clip clip, int[] bounds, Pixmap dst, int x0, int y0, int x1, int y1) {
        LayerComposite.Plane p = pastePlane;
        if (!p.set(src, toDst, opacity, blend, clip, bounds)) return;
        try {
            ensureScratch(1);
            int[] s = scratch[0], d = dst.pixels();
            int dw = dst.width(), dh = dst.height();
            x0 = Math.max(0, x0);
            y0 = Math.max(0, y0);
            x1 = Math.min(dw, x1);
            y1 = Math.min(dh, y1);
            for (int ty = y0 >> SHIFT, tye = (y1 - 1) >> SHIFT; y1 > y0 && ty <= tye; ty++) {
                for (int tx = x0 >> SHIFT, txe = (x1 - 1) >> SHIFT; x1 > x0 && tx <= txe; tx++) {
                    int px0 = tx << SHIFT, py0 = ty << SHIFT, bw = Math.min(SIZE, dw - px0), bh = Math.min(SIZE, dh - py0);
                    for (int y = 0; y < bh; y++) System.arraycopy(d, (py0 + y) * dw + px0, s, y << SHIFT, bw);
                    LayerComposite.layer(p, s, px0, py0, bw, bh, lanes[0]);
                    int ax0 = Math.max(px0, x0), ax1 = Math.min(px0 + bw, x1), ay0 = Math.max(py0, y0), ay1 = Math.min(py0 + bh, y1);
                    for (int y = ay0; y < ay1; y++) System.arraycopy(s, ((y - py0) << SHIFT) + ax0 - px0, d, y * dw + ax0, ax1 - ax0);
                    composited += (long) (ax1 - ax0) * (ay1 - ay0);
                }
            }
        } finally {
            p.src = null;
            p.clip = null;
        }
    }

    /** 持っている作業用の画素のバイト（並列の数 × 16 KB。計測）。 */
    public long bytes() { return 4L * TileSurface.AREA * scratch.length; }
}
