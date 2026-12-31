package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.RasterProbe;

/**
 * 診断用: 1 つの描画器が書いた画素を、描くときの単位（素因数）ごとに数える。CSS の機能が画面に載るときに何を何画素触るかを、
 * 描く前に px から計算できる式にするための材料（{@code docs/COVERAGE.html} §2。式は {@code PaintCostFormulaTest} が確かめる）。
 *
 * <p>描画器の診断の口 {@link RasterProbe}（状態は OFF と ON。命令を受け付けた時点と層を閉じる時点に渡す）に {@link #attach} で付けて
 * 数える。画素の繰り返しの中では数えない。エンジンの側は OFF では何もしない口を持つだけで、集計はテストの側にある。
 * 性能の主張には使わない（時間は交互 A/B で測る）。</p>
 */
public final class PaintTally implements RasterProbe.Sink {
    /** 描くときの単位。画素の数は書き込む範囲の面積（device px）。 */
    public enum Unit {
        /** 塗りの命令のうち、色が分かっていて行ごとに埋める画素（被覆が 1 の内側と、上下の縁の行の直線の部分。画素ごとに距離を測らない）。 */
        FILL_ROW,
        /**
         * 塗りの命令のうち、形・色の関数を評価する画素（左右の縁・角・影・切り抜きの境）。左右の縁の直線の部分は、描くときは帯（16 行）に 1 度だけ評価して
         * 写すが（{@link Ring#band}）、帯の切れ目に依らない数にするため、ここでは全ての行を数える。
         */
        FILL_SHADED,
        /** 塗り・グラデーションの命令の範囲のうち、何も書かないと分かっていて飛ばす画素（影の穴・斜めの姿勢の描く範囲の外など）。 */
        FILL_SKIPPED,
        /** グラデーションの命令の画素（斜めの姿勢では描く範囲に触れる画素だけ。外は {@link #FILL_SKIPPED}）。 */
        GRADIENT,
        /** 字形の命令の画素（字形の画像の範囲）。 */
        GLYPH,
        /** 層を親へ重ねる画素（層の描いた範囲）。 */
        LAYER,
        /** 層にフィルタを掛ける画素（フィルタ 1 つごとに、入る範囲）。 */
        FILTER,
        /** 層を形で切り抜く画素。 */
        CLIP,
        /** 層にマスクを掛ける画素。 */
        MASK,
        /** 背景を読んでぼかす画素（backdrop-filter）。 */
        BACKDROP
    }

    private final long[] ops = new long[Unit.values().length];
    private final long[] pixels = new long[Unit.values().length];
    private final Scratch scratch = new Scratch();

    /** 描画器の診断の口に付ける（OFF → ON。以後に描いた分を数える）。 */
    public PaintTally attach(SoftwareRenderBackend backend) {
        backend.probe().attach(this);
        return this;
    }

    @Override public void op(Op op) { count(op); }

    @Override public void layer(RasterProbe.Layer kind, int[] region) {
        add(switch (kind) {
            case FILTER -> Unit.FILTER;
            case CLIP -> Unit.CLIP;
            case BACKDROP -> Unit.BACKDROP;
            case MASK -> Unit.MASK;
            case COMPOSITE -> Unit.LAYER;
        }, area(region));
    }

    public long ops(Unit u) { return ops[u.ordinal()]; }

    public long pixels(Unit u) { return pixels[u.ordinal()]; }

    void add(Unit u, long px) {
        if (px <= 0) return;
        ops[u.ordinal()]++;
        pixels[u.ordinal()] += px;
    }

    static long area(int[] r) {
        return r == null ? 0 : (long) Math.max(0, r[2] - r[0]) * Math.max(0, r[3] - r[1]);
    }

    /**
     * 受け付けた命令 1 つを数える。塗りの命令は、描くのと同じ行の区間（{@link PixelOps.PaintOp#rowSpans}）で、行ごとに埋める画素・
     * 飛ばす画素・残り（画素ごとの評価）に分ける。グラデーションの命令は、描くのと同じ描く範囲（{@link PixelOps#touchSpan}）の外を飛ばす画素にする。
     */
    void count(Op op) {
        long area = (long) (op.x1 - op.x0) * (op.y1 - op.y0);
        if (op instanceof PixelOps.PaintOp p) {
            long row = 0, skip = 0;
            if (p.spanned()) {
                Scratch s = scratch;
                for (int y = op.y0; y < op.y1; y++) {
                    int ns = p.rowSpans(y, y + 0.5, op.x0, op.x1, s), cur = op.x0;
                    for (int i = 0; i < ns; i++) {
                        int a = Math.max(s.a[i], cur), b = Math.min(s.b[i], op.x1);
                        if (b <= a) continue;
                        if (s.c[i] != 0) row += b - a; else skip += b - a;
                        cur = b;
                    }
                }
            }
            ops[Unit.FILL_SHADED.ordinal()]++; // 塗りの命令の数は 1 つとして数える（区間の分け方は画素の数にだけ出る）
            pixels[Unit.FILL_SHADED.ordinal()] += area - row - skip;
            pixels[Unit.FILL_ROW.ordinal()] += row;
            pixels[Unit.FILL_SKIPPED.ordinal()] += skip;
        } else if (op instanceof GradientOp g) {
            long in = area;
            if (g.bounded) {
                in = 0;
                for (int y = op.y0; y < op.y1; y++) {
                    if (PixelOps.touchSpan(g.bound, y, op.x0, op.x1, scratch.span)) in += scratch.span[1] - scratch.span[0];
                }
            }
            add(Unit.GRADIENT, in);
            pixels[Unit.FILL_SKIPPED.ordinal()] += area - in;
        } else if (op instanceof PixelOps.GlyphOp) {
            add(Unit.GLYPH, area);
        }
    }
}
