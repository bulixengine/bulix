package io.github.bulixengine.core.l1_base.raster.canvas_2d;

import io.github.bulixengine.core.l1_base.raster.CompositeOp;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.vector_path.Stroker;


/** {@link CanvasRenderingContext2D} の {@code save} / {@code restore} で戻す状態。本体から分けた（BX-242）。 */
final class CanvasState implements Cloneable {
    Matrix2D transform = Matrix2D.IDENTITY;
    Paint fillStyle = Paint.solid(0xFF000000);
    Paint strokeStyle = Paint.solid(0xFF000000);
    String fillCss = "#000000";
    String strokeCss = "#000000";
    double lineWidth = 1;
    Stroker.Cap lineCap = Stroker.Cap.BUTT;
    Stroker.Join lineJoin = Stroker.Join.MITER;
    double miterLimit = 10;
    double[] lineDash = new double[0];
    double lineDashOffset = 0;
    double globalAlpha = 1;
    CompositeOp composite = CompositeOp.SOURCE_OVER;
    int shadowColor = 0;
    double shadowBlur = 0;
    double shadowOffsetX = 0;
    double shadowOffsetY = 0;
    boolean smoothing = true;
    CanvasFont font = CanvasFont.DEFAULT;
    String textAlign = "start";
    String textBaseline = "alphabetic";
    String direction = "ltr";
    String smoothingQuality = "low";
    byte[] clip;

    @Override
    public CanvasState clone() {
        try {
            CanvasState s = (CanvasState) super.clone();
            s.lineDash = lineDash.clone();
            return s;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
