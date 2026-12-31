package io.github.bulixengine.core.l1_base.raster.canvas;

import io.github.bulixengine.core.l1_base.text.font.ColorBitmap;
import io.github.bulixengine.core.l1_base.text.font.ColrV1Renderer;
import io.github.bulixengine.core.l1_base.text.font.sfnt.ColrPaint;
import io.github.bulixengine.core.l1_base.raster.CanvasGradient;
import io.github.bulixengine.core.l1_base.raster.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Paint;
import io.github.bulixengine.core.l1_base.raster.Path2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import java.util.ArrayList;
import java.util.List;

/**
 * COLR v1（グラデーション・変形・合成を持つカラー字形）のペイントグラフを、{@link CanvasRenderingContext2D} の上に描いて
 * 色付きのビットマップにする。書体の読み手が読んだ描き方の木（{@link ColrPaint}）を、
 * {@code Glyph} = 字形の輪郭でクリップ、{@code Solid} / 3 種のグラデーション = クリップ内の塗り、
 * {@code Transform} = 変換、{@code Composite} = 2 枚のレイヤーの合成、として解釈する。
 *
 * 座標はすべて設計単位（ヒンティング・拡縮なし）。字形の y は上向きなので、全体を {@code translate · scale(k, -k)} で
 * 画面の座標へ写す。
 */
public final class ColrV1Painter implements ColrV1Renderer {

    private static final int MAX_DEPTH = 24;

    /** {@link java.util.ServiceLoader} 用（描画ごとの状態は {@link #render} が作る別のインスタンスが持つ）。 */
    public ColrV1Painter() {
        this(null, 0, 0, 0);
    }

    private final ColrV1Renderer.Face owner;
    private final int foregroundArgb;
    private final int width, height;
    private boolean usedForeground;

    private ColrV1Painter(ColrV1Renderer.Face owner, int foregroundArgb, int width, int height) {
        this.owner = owner;
        this.foregroundArgb = foregroundArgb;
        this.width = width;
        this.height = height;
    }

    /**
     * {@code glyphIndex} の COLR v1 ペイントを {@code pixelSize}（em の画素数）で描く。v1 のペイントを持たない・描けないなら null。
     * 返すビットマップは墨の外接矩形だけ（{@code left} は原点から左端、{@code top} は原点から上端の画素数）。
     */
    @Override
    public Result render(ColrV1Renderer.Face owner, int glyphIndex, float pixelSize, int foregroundArgb) {
        if (!(pixelSize > 0f) || pixelSize > MAX_PIXEL_SIZE) return null;
        ColrPaint root = owner.colrPaint(glyphIndex);
        if (root == null) return null;
        // em の箱を中心に、左 0.25em・上 1.25em・右 1.75em・下 0.75em の範囲を描く
        int size = (int) Math.ceil(pixelSize * 2f) + 2;
        double ox = pixelSize * 0.25, oy = pixelSize * 1.25;
        double k = pixelSize / (double) owner.unitsPerEm();
        CanvasRenderingContext2D cv = new CanvasRenderingContext2D(size, size);
        cv.setTransform(Matrix2D.translate(ox, oy).multiply(Matrix2D.scale(k, -k)));
        ColrV1Painter p = new ColrV1Painter(owner, foregroundArgb, size, size);
        p.paint(root, cv, 0);
        return new Result(trim(cv.bitmap(), ox, oy), p.usedForeground);
    }

    /** 墨（不透明度のある画素）の外接矩形だけを取り出す。何も描かれていなければ null。 */
    private static ColorBitmap trim(Pixmap full, double ox, double oy) {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = -1, y1 = -1;
        for (int y = 0; y < full.height(); y++) {
            for (int x = 0; x < full.width(); x++) {
                if ((full.get(x, y) >>> 24) != 0) {
                    if (x < x0) x0 = x;
                    if (x > x1) x1 = x;
                    if (y < y0) y0 = y;
                    if (y > y1) y1 = y;
                }
            }
        }
        if (x1 < 0) return null;
        Pixmap out = new Pixmap(x1 - x0 + 1, y1 - y0 + 1);
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) out.set(x - x0, y - y0, full.get(x, y));
        }
        return new ColorBitmap(out, (int) Math.round(x0 - ox), (int) Math.round(oy - y0));
    }

    // ------------------------------------------------------------------ ペイントの解釈

    private void paint(ColrPaint p, CanvasRenderingContext2D cv, int depth) {
        if (depth > MAX_DEPTH) return;
        switch (p) {
            case ColrPaint.Layers l -> {
                for (ColrPaint layer : l.layers()) paint(layer, cv, depth + 1);
            }
            case ColrPaint.Solid s -> fillAll(cv, Paint.solid(color(s.paletteIndex(), s.alpha())));
            case ColrPaint.LinearGradient g -> paintLinear(cv, g.line(), g.x0(), g.y0(), g.x1(), g.y1(), g.x2(), g.y2());
            case ColrPaint.RadialGradient g -> paintRadial(cv, g.line(), g.x0(), g.y0(), g.r0(), g.x1(), g.y1(), g.r1());
            case ColrPaint.SweepGradient g -> paintSweep(cv, g.line(), g.cx(), g.cy(), g.startAngle(), g.endAngle());
            case ColrPaint.Glyph g -> {
                Path2D outline = owner.glyphOutline(g.glyphId());
                cv.save();
                if (outline.isEmpty()) {
                    cv.beginPath();
                    cv.rect(0, 0, 0, 0);
                    cv.clip(false);
                } else {
                    cv.clip(outline, false);
                }
                paint(g.paint(), cv, depth + 1);
                cv.restore();
            }
            case ColrPaint.ColrGlyph g -> {
                ColrPaint sub = owner.colrPaint(g.glyphId());
                if (sub != null) paint(sub, cv, depth + 1);
            }
            case ColrPaint.Transform t -> {
                cv.save();
                cv.transform(t.xx(), t.yx(), t.xy(), t.yy(), t.dx(), t.dy());
                paint(t.paint(), cv, depth + 1);
                cv.restore();
            }
            case ColrPaint.Composite c -> paintComposite(cv, c.source(), c.mode(), c.backdrop(), depth);
            case ColrPaint.None n -> { }
        }
    }

    /** COLR の合成の番号（CompositeMode）。 */
    private static final int CLEAR = 0, SRC = 1, DEST = 2;
    private static final String[] OPERATIONS = {"clear", "copy", "destination", "source-over", "destination-over",
            "source-in", "destination-in", "source-out", "destination-out", "source-atop", "destination-atop", "xor",
            "lighter", "screen", "overlay", "darken", "lighten", "color-dodge", "color-burn", "hard-light", "soft-light",
            "difference", "exclusion", "multiply"};

    /** 2 枚のレイヤー（裏・表）を別々に描き、{@code mode} で合成した結果を {@code cv} へ重ねる。 */
    private void paintComposite(CanvasRenderingContext2D cv, ColrPaint source, int mode, ColrPaint backdrop, int depth) {
        CanvasRenderingContext2D back = new CanvasRenderingContext2D(width, height);
        back.setTransform(cv.getTransform());
        paint(backdrop, back, depth + 1);
        if (mode == CLEAR) {
            return; // 何も残らない
        }
        if (mode != DEST) {
            CanvasRenderingContext2D src = new CanvasRenderingContext2D(width, height);
            src.setTransform(cv.getTransform());
            paint(source, src, depth + 1);
            if (mode == SRC) {
                back = src;
            } else {
                back.save();
                back.resetTransform();
                back.globalCompositeOperation(canvasOperation(mode));
                back.drawImage(src, 0, 0);
                back.restore();
            }
        }
        cv.save();
        cv.resetTransform();
        cv.drawImage(back, 0, 0);
        cv.restore();
    }

    /** HSL 系（24〜27）はキャンバスの合成演算に無いので通常の重ねで近似する。 */
    private static String canvasOperation(int mode) {
        return mode >= 3 && mode < OPERATIONS.length ? OPERATIONS[mode] : "source-over";
    }

    // ------------------------------------------------------------------ 塗り

    /** 現在のクリップの内側を、変換に関係なく全面塗る。 */
    private static void fillAll(CanvasRenderingContext2D cv, Paint paint) {
        cv.fillStyle(paint);
        cv.fillRect(-100_000, -100_000, 200_000, 200_000);
    }

    /** パレットの色（非乗算 ARGB）。{@code alpha} は 0〜1。文字色（{@code 0xFFFF}）は {@code foregroundArgb}。 */
    private int color(int paletteIndex, double alpha) {
        int argb;
        if (paletteIndex == 0xFFFF) {
            usedForeground = true;
            argb = foregroundArgb;
        } else {
            argb = owner.paletteColor(paletteIndex);
        }
        double a = Math.clamp(alpha, 0.0, 1.0);
        int outAlpha = (int) Math.round(((argb >>> 24) & 0xFF) * a);
        return (outAlpha << 24) | (argb & 0xFFFFFF);
    }

    private record Stop(double offset, int argb) {}

    private List<Stop> stops(ColrPaint.ColorLine line) {
        List<Stop> out = new ArrayList<>();
        for (ColrPaint.Stop st : line.stops()) out.add(new Stop(st.offset(), color(st.paletteIndex(), st.alpha())));
        out.sort((a, b) -> Double.compare(a.offset(), b.offset()));
        return out;
    }

    private static String spread(ColrPaint.ColorLine line) {
        int e = line.extend();
        if (e == 1) return "repeat";
        if (e == 2) return "reflect";
        return "pad";
    }

    private void paintLinear(CanvasRenderingContext2D cv, ColrPaint.ColorLine line, double p0x, double p0y, double p1x, double p1y,
                             double p2x, double p2y) {
        List<Stop> stops = stops(line);
        if (stops.isEmpty()) return;
        // p0→p1 を、p0→p2 に垂直な直線へ射影した点を終点とする（COLR v1 の線形グラデーションの定義）
        double ax = p0x, ay = p0y;
        double v1x = p1x - ax, v1y = p1y - ay;
        double v2x = p2x - ax, v2y = p2y - ay;
        double nx = -v2y, ny = v2x;
        double nn = nx * nx + ny * ny;
        double ex, ey;
        if (nn < 1e-9) {
            ex = p1x;
            ey = p1y;
        } else {
            double s = (v1x * nx + v1y * ny) / nn;
            ex = ax + nx * s;
            ey = ay + ny * s;
        }
        if (Math.abs(ex - ax) < 1e-9 && Math.abs(ey - ay) < 1e-9) {
            fillAll(cv, Paint.solid(stops.get(stops.size() - 1).argb()));
            return;
        }
        CanvasGradient g = CanvasGradient.linear(ax, ay, ex, ey).spread(spread(line));
        for (Stop s : stops) g.addColorStop(Math.clamp(s.offset(), 0.0, 1.0), s.argb());
        fillAll(cv, g);
    }

    private void paintRadial(CanvasRenderingContext2D cv, ColrPaint.ColorLine line, double c0x, double c0y, double r0,
                             double c1x, double c1y, double r1) {
        List<Stop> stops = stops(line);
        if (stops.isEmpty()) return;
        CanvasGradient g = CanvasGradient.radial(c0x, c0y, Math.max(0, r0), c1x, c1y, Math.max(0, r1)).spread(spread(line));
        for (Stop s : stops) g.addColorStop(Math.clamp(s.offset(), 0.0, 1.0), s.argb());
        fillAll(cv, g);
    }

    /**
     * 扇形のグラデーション。角度は 180° を 1 とした値（反時計回り）。キャンバスの円錐グラデーションは 1 周を 0..1 とするので、
     * 色の位置を {@code (end - start) / 2} 倍し、終端より先は最後の色を保つ。
     */
    private void paintSweep(CanvasRenderingContext2D cv, ColrPaint.ColorLine line, double cx, double cy, double startHalfTurns, double endHalfTurns) {
        List<Stop> stops = stops(line);
        if (stops.isEmpty()) return;
        double span = (endHalfTurns - startHalfTurns) / 2.0;
        CanvasGradient g = CanvasGradient.conic(startHalfTurns * Math.PI, cx, cy);
        for (Stop s : stops) g.addColorStop(Math.clamp(s.offset() * span, 0.0, 1.0), s.argb());
        if (span < 1.0) g.addColorStop(1.0, stops.get(stops.size() - 1).argb());
        fillAll(cv, g);
    }
}
