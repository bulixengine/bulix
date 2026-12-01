package com.nishiyu.enderframelib.core.raster.canvas;

import com.nishiyu.enderframelib.core.raster.*;
import com.nishiyu.enderframelib.core.text.font.*;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * HTML Standard の {@code CanvasRenderingContext2D}（ソフトウェア描画）。
 *
 * ビットマップは {@link Pixmap}（事前乗算済み ARGB）。実装している範囲: パス（{@link Path2D}）・塗りと線・
 * 線の端と結合とマイター・破線・3 種のグラデーションとパターン・{@code drawImage}・テキスト・影・
 * {@code globalAlpha} / {@code globalCompositeOperation}（22 種）・変換・クリップ・{@code save} / {@code restore}・
 * {@code getImageData} / {@code putImageData}・{@code isPointInPath} / {@code isPointInStroke}。
 *
 * 現在のパスは、追加した時点の変換を掛けたデバイス座標で持つ（仕様どおり。後から {@code transform} を変えても、
 * 既に足した部分は動かない）。線を引くときは現在の変換の逆でユーザー空間に戻して太らせるので、
 * 非一様な拡大でも線の太さが仕様どおりに歪む。
 *
 * テキストは、変換が正の一様な拡大と平行移動だけなら字形のビットマップ（ヒンティング・サブピクセル位置あり）で、
 * 回転・せん断・反転・非一様な拡大を含むなら字形の輪郭（{@link com.nishiyu.enderframelib.core.text.font.LoadedFace#glyphOutline}）を
 * パスとして変換して塗る。{@code strokeText} は輪郭を現在の線の太さ・端・結合で実際に縁取る。
 *
 * LIMITATION(R8): {@code filter} は持たない。文字の擬似太字は輪郭の経路では掛けない（擬似斜体は掛ける）。
 */
public final class CanvasRenderingContext2D {

    static final double FLATTEN_TOLERANCE = 0.1;

    Pixmap bitmap;
    CanvasState state = new CanvasState();
    private final ArrayDeque<CanvasState> stack = new ArrayDeque<>();
    private Path2D path = new Path2D();
    FontResolver fonts = FontResolver.FALLBACK;
    long modCount;
    final CanvasCompositor compositor = new CanvasCompositor(this);
    private final CanvasText texts = new CanvasText(this);
    private final CanvasImages images = new CanvasImages(this);

    public CanvasRenderingContext2D(int width, int height) {
        this.bitmap = new Pixmap(Math.max(1, width), Math.max(1, height));
    }

    // ------------------------------------------------------------------ ビットマップ

    public Pixmap bitmap() {
        return bitmap;
    }

    public int width() {
        return bitmap.width();
    }

    public int height() {
        return bitmap.height();
    }

    /** 描画のたびに増える値（テクスチャの作り直しの判定に使う）。 */
    public long modCount() {
        return modCount;
    }

    /** ビットマップの大きさを変える。仕様どおり、中身と状態（パスを含む）がすべて初期化される。 */
    public void resize(int width, int height) {
        bitmap = new Pixmap(Math.max(1, width), Math.max(1, height));
        resetState();
    }

    /** {@code reset()}。ビットマップを透明にし、状態を初期値へ戻す。 */
    public void reset() {
        bitmap.clear();
        resetState();
    }

    private void resetState() {
        state = new CanvasState();
        stack.clear();
        path = new Path2D();
        modCount++;
    }

    public CanvasRenderingContext2D fonts(FontResolver fonts) {
        this.fonts = fonts == null ? FontResolver.FALLBACK : fonts;
        return this;
    }

    // ------------------------------------------------------------------ 状態

    public void save() {
        stack.push(state.clone());
    }

    public void restore() {
        if (!stack.isEmpty()) state = stack.pop();
    }

    public double globalAlpha() {
        return state.globalAlpha;
    }

    public void globalAlpha(double v) {
        if (v >= 0 && v <= 1) state.globalAlpha = v;
    }

    public String globalCompositeOperation() {
        return state.composite.cssName();
    }

    public void globalCompositeOperation(String name) {
        CompositeOp op = CompositeOp.parse(name);
        if (op != null) state.composite = op;
    }

    public double lineWidth() {
        return state.lineWidth;
    }

    public void lineWidth(double v) {
        if (v > 0 && Double.isFinite(v)) state.lineWidth = v;
    }

    public String lineCap() {
        return state.lineCap.name().toLowerCase(Locale.ROOT);
    }

    public void lineCap(String v) {
        if (v == null) return;
        switch (v) {
            case "butt" -> state.lineCap = Stroker.Cap.BUTT;
            case "round" -> state.lineCap = Stroker.Cap.ROUND;
            case "square" -> state.lineCap = Stroker.Cap.SQUARE;
            default -> {
            }
        }
    }

    public String lineJoin() {
        return state.lineJoin.name().toLowerCase(Locale.ROOT);
    }

    public void lineJoin(String v) {
        if (v == null) return;
        switch (v) {
            case "miter" -> state.lineJoin = Stroker.Join.MITER;
            case "round" -> state.lineJoin = Stroker.Join.ROUND;
            case "bevel" -> state.lineJoin = Stroker.Join.BEVEL;
            default -> {
            }
        }
    }

    public double miterLimit() {
        return state.miterLimit;
    }

    public void miterLimit(double v) {
        if (v > 0 && Double.isFinite(v)) state.miterLimit = v;
    }

    /** 破線。負・非有限の値が 1 つでもあれば無視する。奇数個なら 2 回繰り返した配列になる。 */
    public void setLineDash(double... segments) {
        if (segments == null) segments = new double[0];
        for (double d : segments) if (!(d >= 0) || !Double.isFinite(d)) return;
        state.lineDash = segments.length % 2 == 1
                ? concat(segments, segments) : segments.clone();
    }

    public double[] getLineDash() {
        return state.lineDash.clone();
    }

    public double lineDashOffset() {
        return state.lineDashOffset;
    }

    public void lineDashOffset(double v) {
        if (Double.isFinite(v)) state.lineDashOffset = v;
    }

    private static double[] concat(double[] a, double[] b) {
        double[] r = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    public void fillStyle(String css) {
        if (css == null || !ColorSyntax.get().isColor(css) || css.trim().equalsIgnoreCase("currentcolor")) return;
        state.fillStyle = Paint.solid(ColorSyntax.get().parseColor(css));
        state.fillCss = css;
    }

    public void fillStyle(Paint paint) {
        if (paint != null) state.fillStyle = paint;
    }

    public void strokeStyle(String css) {
        if (css == null || !ColorSyntax.get().isColor(css) || css.trim().equalsIgnoreCase("currentcolor")) return;
        state.strokeStyle = Paint.solid(ColorSyntax.get().parseColor(css));
        state.strokeCss = css;
    }

    public void strokeStyle(Paint paint) {
        if (paint != null) state.strokeStyle = paint;
    }

    public Paint fillStyle() {
        return state.fillStyle;
    }

    public Paint strokeStyle() {
        return state.strokeStyle;
    }

    public void shadowColor(String css) {
        if (css != null && ColorSyntax.get().isColor(css)) state.shadowColor = ColorSyntax.get().parseColor(css);
    }

    public void shadowColor(int argb) {
        state.shadowColor = argb;
    }

    public void shadowBlur(double v) {
        if (v >= 0 && Double.isFinite(v)) state.shadowBlur = v;
    }

    public void shadowOffsetX(double v) {
        if (Double.isFinite(v)) state.shadowOffsetX = v;
    }

    public void shadowOffsetY(double v) {
        if (Double.isFinite(v)) state.shadowOffsetY = v;
    }

    public void imageSmoothingEnabled(boolean v) {
        state.smoothing = v;
    }

    public boolean imageSmoothingEnabled() {
        return state.smoothing;
    }

    public void font(String css) {
        if (css != null && texts.parseFont(css) != null) state.font = css;
    }

    public String font() {
        return state.font;
    }

    public void textAlign(String v) {
        if (v != null && List.of("start", "end", "left", "right", "center").contains(v)) state.textAlign = v;
    }

    public String textAlign() {
        return state.textAlign;
    }

    public void textBaseline(String v) {
        if (v != null && List.of("top", "hanging", "middle", "alphabetic", "ideographic", "bottom").contains(v)) {
            state.textBaseline = v;
        }
    }

    public String textBaseline() {
        return state.textBaseline;
    }

    /** {@code ltr} / {@code rtl} / {@code inherit}（キャンバスには継承元が無いので {@code ltr} と同じ）。{@code start} / {@code end} の向きを決める。 */
    public void direction(String v) {
        if (v != null && List.of("ltr", "rtl", "inherit").contains(v)) state.direction = v;
    }

    public String direction() {
        return state.direction;
    }

    /** {@code low} / {@code medium} / {@code high}。描画の品質は変えず、設定の往復だけを保つ。 */
    public void imageSmoothingQuality(String v) {
        if (v != null && List.of("low", "medium", "high").contains(v)) state.smoothingQuality = v;
    }

    public String imageSmoothingQuality() {
        return state.smoothingQuality;
    }

    // ------------------------------------------------------------------ 変換

    public Matrix2D getTransform() {
        return state.transform;
    }

    public void setTransform(double a, double b, double c, double d, double e, double f) {
        Matrix2D m = new Matrix2D(a, b, c, d, e, f);
        if (m.isFinite()) state.transform = m;
    }

    public void setTransform(Matrix2D m) {
        if (m != null && m.isFinite()) state.transform = m;
    }

    public void resetTransform() {
        state.transform = Matrix2D.IDENTITY;
    }

    public void transform(double a, double b, double c, double d, double e, double f) {
        Matrix2D m = new Matrix2D(a, b, c, d, e, f);
        if (m.isFinite()) state.transform = state.transform.multiply(m);
    }

    public void translate(double x, double y) {
        if (Double.isFinite(x) && Double.isFinite(y)) state.transform = state.transform.multiply(Matrix2D.translate(x, y));
    }

    public void scale(double x, double y) {
        if (Double.isFinite(x) && Double.isFinite(y)) state.transform = state.transform.multiply(Matrix2D.scale(x, y));
    }

    public void rotate(double radians) {
        if (Double.isFinite(radians)) state.transform = state.transform.multiply(Matrix2D.rotate(radians));
    }

    // ------------------------------------------------------------------ パス

    public void beginPath() {
        path = new Path2D();
    }

    public void closePath() {
        path.closePath();
    }

    public void moveTo(double x, double y) {
        if (!finite(x, y)) return;
        Matrix2D m = state.transform;
        path.moveTo(m.applyX(x, y), m.applyY(x, y));
    }

    public void lineTo(double x, double y) {
        if (!finite(x, y)) return;
        Matrix2D m = state.transform;
        path.lineTo(m.applyX(x, y), m.applyY(x, y));
    }

    public void quadraticCurveTo(double cx, double cy, double x, double y) {
        if (!finite(cx, cy) || !finite(x, y)) return;
        Matrix2D m = state.transform;
        path.quadTo(m.applyX(cx, cy), m.applyY(cx, cy), m.applyX(x, y), m.applyY(x, y));
    }

    public void bezierCurveTo(double c1x, double c1y, double c2x, double c2y, double x, double y) {
        if (!finite(c1x, c1y) || !finite(c2x, c2y) || !finite(x, y)) return;
        Matrix2D m = state.transform;
        path.cubicTo(m.applyX(c1x, c1y), m.applyY(c1x, c1y), m.applyX(c2x, c2y), m.applyY(c2x, c2y),
                m.applyX(x, y), m.applyY(x, y));
    }

    public void rect(double x, double y, double w, double h) {
        path.append(new Path2D().rect(x, y, w, h), state.transform);
    }

    public void roundRect(double x, double y, double w, double h, double... radii) {
        path.append(new Path2D().roundRect(x, y, w, h, radii), state.transform);
    }

    public void arc(double x, double y, double r, double start, double end, boolean counterclockwise) {
        if (r < 0) throw new IllegalArgumentException("IndexSizeError: negative radius");
        path.append(new Path2D().arc(x, y, r, start, end, counterclockwise), state.transform, true);
    }

    public void ellipse(double x, double y, double rx, double ry, double rotation, double start, double end,
                        boolean counterclockwise) {
        if (rx < 0 || ry < 0) throw new IllegalArgumentException("IndexSizeError: negative radius");
        path.append(new Path2D().ellipse(x, y, rx, ry, rotation, start, end, counterclockwise), state.transform, true);
    }

    public void arcTo(double x1, double y1, double x2, double y2, double r) {
        if (!finite(x1, y1) || !finite(x2, y2) || !Double.isFinite(r)) return;
        if (r < 0) throw new IllegalArgumentException("IndexSizeError: negative radius");
        Matrix2D m = state.transform;
        Matrix2D inv = m.invert();
        if (inv == null) return;
        if (!path.hasCurrentPoint()) path.moveTo(m.applyX(x1, y1), m.applyY(x1, y1));
        double ux = inv.applyX(path.currentX(), path.currentY());
        double uy = inv.applyY(path.currentX(), path.currentY());
        Path2D tmp = new Path2D().moveTo(ux, uy).arcTo(x1, y1, x2, y2, r);
        path.append(tmp, m, true);
    }

    /** 現在のパスのコピー（デバイス座標）。 */
    public Path2D currentPath() {
        return new Path2D(path);
    }

    // ------------------------------------------------------------------ 塗りと線

    public void fill() {
        fill(false);
    }

    public void fill(boolean evenOdd) {
        fillPolys(path.flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE), evenOdd, state.fillStyle);
    }

    public void fill(Path2D p, boolean evenOdd) {
        fillPolys(p.flatten(state.transform, FLATTEN_TOLERANCE), evenOdd, state.fillStyle);
    }

    public void stroke() {
        Matrix2D inv = state.transform.invert();
        if (inv == null) return;
        double scale = state.transform.meanScale();
        strokeUser(path.flatten(inv, FLATTEN_TOLERANCE / scale), state.strokeStyle);
    }

    public void stroke(Path2D p) {
        strokeUser(p.flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE / Math.max(1e-6, state.transform.meanScale())),
                state.strokeStyle);
    }

    public void fillRect(double x, double y, double w, double h) {
        if (!finite(x, y) || !finite(w, h) || w == 0 || h == 0) return;
        fillPolys(new Path2D().rect(x, y, w, h).flatten(state.transform, FLATTEN_TOLERANCE), false, state.fillStyle);
    }

    public void strokeRect(double x, double y, double w, double h) {
        if (!finite(x, y) || !finite(w, h)) return;
        if (w == 0 && h == 0) return;
        double scale = Math.max(1e-6, state.transform.meanScale());
        strokeUser(new Path2D().rect(x, y, w, h).flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE / scale), state.strokeStyle);
    }

    /** 変換した矩形の領域を透明にする（クリップは効く）。 */
    public void clearRect(double x, double y, double w, double h) {
        compositor.clearRect(x, y, w, h);
    }

    /** 現在のパスでクリップを狭める。 */
    public void clip(boolean evenOdd) {
        compositor.clipPolys(path.flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE), evenOdd);
    }

    public void clip(Path2D p, boolean evenOdd) {
        compositor.clipPolys(p.flatten(state.transform, FLATTEN_TOLERANCE), evenOdd);
    }

    public boolean isPointInPath(double x, double y, boolean evenOdd) {
        return finite(x, y) && Rasterizer.contains(path.flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE), x, y, evenOdd);
    }

    public boolean isPointInPath(Path2D p, double x, double y, boolean evenOdd) {
        return finite(x, y) && Rasterizer.contains(p.flatten(state.transform, FLATTEN_TOLERANCE), x, y, evenOdd);
    }

    public boolean isPointInStroke(double x, double y) {
        if (!finite(x, y)) return false;
        Matrix2D inv = state.transform.invert();
        if (inv == null) return false;
        double scale = state.transform.meanScale();
        List<Path2D.Polyline> polys = compositor.strokePolygons(path.flatten(inv, FLATTEN_TOLERANCE / scale), scale);
        return Rasterizer.contains(polys, x, y, false);
    }

    public boolean isPointInStroke(Path2D p, double x, double y) {
        if (!finite(x, y)) return false;
        double scale = Math.max(1e-6, state.transform.meanScale());
        List<Path2D.Polyline> polys = compositor.strokePolygons(p.flatten(Matrix2D.IDENTITY, FLATTEN_TOLERANCE / scale), scale);
        return Rasterizer.contains(polys, x, y, false);
    }

    private void strokeUser(List<Path2D.Polyline> userLines, Paint paint) {
        if (!state.transform.isInvertible()) return;
        double scale = Math.max(1e-6, state.transform.meanScale());
        fillPolys(compositor.strokePolygons(userLines, scale), false, paint);
    }

    // ------------------------------------------------------------------ グラデーション・パターン

    public CanvasGradient createLinearGradient(double x0, double y0, double x1, double y1) {
        return CanvasGradient.linear(x0, y0, x1, y1);
    }

    public CanvasGradient createRadialGradient(double x0, double y0, double r0, double x1, double y1, double r1) {
        return CanvasGradient.radial(x0, y0, r0, x1, y1, r1);
    }

    public CanvasGradient createConicGradient(double startAngle, double x, double y) {
        return CanvasGradient.conic(startAngle, x, y);
    }

    public CanvasPattern createPattern(Pixmap image, String repetition) {
        return new CanvasPattern(image, repetition);
    }

    // ------------------------------------------------------------------ 画像

    public void drawImage(Pixmap img, double dx, double dy) {
        drawImage(img, 0, 0, img.width(), img.height(), dx, dy, img.width(), img.height());
    }

    public void drawImage(Pixmap img, double dx, double dy, double dw, double dh) {
        drawImage(img, 0, 0, img.width(), img.height(), dx, dy, dw, dh);
    }

    public void drawImage(Pixmap img, double sx, double sy, double sw, double sh,
                          double dx, double dy, double dw, double dh) {
        images.draw(img, sx, sy, sw, sh, dx, dy, dw, dh);
    }

    public void drawImage(CanvasRenderingContext2D canvas, double dx, double dy) {
        drawImage(canvas.bitmap(), dx, dy);
    }

    public void drawImage(CanvasRenderingContext2D canvas, double dx, double dy, double dw, double dh) {
        drawImage(canvas.bitmap(), dx, dy, dw, dh);
    }

    public void drawImage(CanvasRenderingContext2D canvas, double sx, double sy, double sw, double sh,
                          double dx, double dy, double dw, double dh) {
        drawImage(canvas.bitmap(), sx, sy, sw, sh, dx, dy, dw, dh);
    }

    /** 同じ大きさの透明な {@link ImageData}（中身は写さない）。 */
    public ImageData createImageData(ImageData like) {
        return new ImageData(like.width(), like.height());
    }

    public ImageData createImageData(int w, int h) {
        return new ImageData(w, h);
    }

    public ImageData getImageData(int sx, int sy, int sw, int sh) {
        return images.get(sx, sy, sw, sh);
    }

    /** 変換・クリップ・合成を使わず、そのまま上書きする。 */
    public void putImageData(ImageData img, int dx, int dy) {
        putImageData(img, dx, dy, 0, 0, img.width(), img.height());
    }

    public void putImageData(ImageData img, int dx, int dy, int dirtyX, int dirtyY, int dirtyW, int dirtyH) {
        images.put(img, dx, dy, dirtyX, dirtyY, dirtyW, dirtyH);
    }

    // ------------------------------------------------------------------ テキスト

    public TextMetrics measureText(String text) {
        return texts.measure(text);
    }

    public void fillText(String text, double x, double y) {
        fillText(text, x, y, Double.NaN);
    }

    public void fillText(String text, double x, double y, double maxWidth) {
        texts.drawText(text, x, y, maxWidth, state.fillStyle, false);
    }

    public void strokeText(String text, double x, double y) {
        strokeText(text, x, y, Double.NaN);
    }

    /** 輪郭を現在の線の太さ・端・結合・破線で縁取る。 */
    public void strokeText(String text, double x, double y, double maxWidth) {
        texts.drawText(text, x, y, maxWidth, state.strokeStyle, true);
    }

    // ------------------------------------------------------------------ 描画の中心

    void fillPolys(List<Path2D.Polyline> devicePolys, boolean evenOdd, Paint paint) {
        Rasterizer.Coverage cov = Rasterizer.fill(devicePolys, evenOdd, bitmap.width(), bitmap.height());
        if (cov == null && !state.composite.affectsOutsideShape()) return;
        compositor.drawCoverage(cov, paint, state.transform);
    }

    static boolean finite(double a, double b) {
        return Double.isFinite(a) && Double.isFinite(b);
    }
}
