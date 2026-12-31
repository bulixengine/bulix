package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

/**
 * 公開の Web の 2D の文脈（{@code core.l2_document.box_tree.box_types.CanvasContext2D}。BX-366B）だけが使う、{@link CanvasRenderingContext2D} の本体に足さない読み書き:
 * 2 次の曲線（{@code quadraticCurveTo}）と影の様式の読み出し（本体は書く口だけを持つ）。本体の型の形（メソッドの数）を増やさない。
 */
public final class CanvasPathsAndShadows {
    private CanvasPathsAndShadows() {}

    /** 影の様式（色は直の ARGB）。 */
    public record Shadow(int color, double blur, double offsetX, double offsetY) {}

    /** 今の影の様式。 */
    public static Shadow shadow(CanvasRenderingContext2D ctx) {
        CanvasState s = ctx.state;
        return new Shadow(s.shadowColor, s.shadowBlur, s.shadowOffsetX, s.shadowOffsetY);
    }

    /** 2 次の曲線を今のパスへ足す（今の点が無ければ制御点から始める。HTML §4.12.5.1.8 の「ensure there is a subpath」）。 */
    public static void quadraticCurveTo(CanvasRenderingContext2D ctx, double cx, double cy, double x, double y) {
        if (!CanvasRenderingContext2D.finite(cx, cy) || !CanvasRenderingContext2D.finite(x, y)) return;
        Matrix2D m = ctx.state.transform;
        if (!ctx.path.hasCurrentPoint()) ctx.path.moveTo(m.applyX(cx, cy), m.applyY(cx, cy));
        ctx.path.quadTo(m.applyX(cx, cy), m.applyY(cx, cy), m.applyX(x, y), m.applyY(x, y));
    }
}
