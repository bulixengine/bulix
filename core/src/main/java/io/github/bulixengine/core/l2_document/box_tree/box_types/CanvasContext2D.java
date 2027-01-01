package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.style_derivation.FontShorthand;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.html_elements.CanvasBacking;
import io.github.bulixengine.core.l2_document.dom.html_elements.CanvasElement;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_context.LayoutQuery;
import io.github.bulixengine.core.l1_base.raster.CanvasSize;
import io.github.bulixengine.core.l1_base.raster.CanvasPixels;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.ColorSyntax;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.Paint;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasFont;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasPathsAndShadows;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.api.canvas.CanvasGradient;
import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.api.canvas.TextMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <canvas>} の公開の 2D の文脈（{@link io.github.bulixengine.api.canvas.CanvasRenderingContext2D}。BX-366B）。要素が {@link CanvasBacking.Factory}
 * （{@link CanvasContexts}）で作る（{@code core.l2_document.dom} はラスタと描画の型を知らない）。箱の組み立て（{@code ReplacedInput}）が確定した画素を写す。描くのはエンジンの内部の
 * {@link CanvasRenderingContext2D}（ソフトウェアの Canvas 2D）で、ここは Web の名前・例外・色の直列化への写しと、要素の大きさの属性への
 * 追従・描いたことの台帳への知らせ・確定した画素の写し（{@link #snapshot}）を持つ。要素ごとに 1 つ。論理の側のスレッドだけが使う。
 */
public final class CanvasContext2D implements io.github.bulixengine.api.canvas.CanvasRenderingContext2D, CanvasBacking {
    private final CanvasElement element;
    private final CanvasRenderingContext2D ctx;
    private final CanvasPixels.Presenter presenter = new CanvasPixels.Presenter();
    /** 作ったグラデーションの公開の写し（{@code fillStyle} の読み出しが同じものを返す）。 */
    private final Map<io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient, Gradient> gradients = new WeakHashMap<>();
    private CanvasPixels last;
    /** {@link #last} を写したときの描いた回数。 */
    private long lastMod = -1;

    public CanvasContext2D(CanvasElement element) {
        this.element = element;
        CanvasSize size = size();
        this.ctx = new CanvasRenderingContext2D(size.width(), size.height());
    }

    @Override public io.github.bulixengine.api.canvas.CanvasRenderingContext2D context() { return this; }

    @Override
    public void sizeAttributeSet() {
        CanvasSize size = size();
        ctx.resize(size.width(), size.height());
        gradients.clear();
        drew();
    }

    /**
     * 確定した画素（箱の組み立てが呼ぶ）。描いていなければ null（透明）、前に写してから描いていなければ前と同じ参照。写したら台帳への知らせを
     * 戻す（次に描いたらまた知らせる）。
     */
    public @Nullable CanvasPixels snapshot() {
        element.contentTaken();
        sync();
        if (ctx.modCount() == 0) return null;
        if (last != null && lastMod == ctx.modCount()) return last;
        last = new CanvasPixels(ctx.width(), ctx.height(), ctx.bitmap().pixels().clone(), presenter);
        lastMod = ctx.modCount();
        return last;
    }

    /** 大きさの属性から決める画素の大きさ（箱の固有の大きさと同じ規則。上限を超える辺は既定、0 は 1）。 */
    private CanvasSize size() {
        return CanvasSize.of(element.getWidth(), element.getHeight());
    }

    /** 大きさの属性が変わっていればビットマップを作り直す（中身と状態は初めに戻る）。 */
    private void sync() {
        CanvasSize size = size();
        if (size.width() != ctx.width() || size.height() != ctx.height()) {
            ctx.resize(size.width(), size.height());
            gradients.clear();
        }
    }

    /** 描く命令の前（属性の大きさに合わせる）。 */
    private CanvasRenderingContext2D ctx() {
        sync();
        return ctx;
    }

    /** 描く命令の後: 画素が変われば要素に知らせる（フレームの確定までに 1 度だけ台帳に書く）。 */
    private void drew() {
        if (ctx.modCount() != lastMod) element.contentChanged();
    }

    /** 文字の書体: 文書のビューの書体（結ばれていなければシステムの書体）。 */
    private CanvasRenderingContext2D withFonts() {
        FontResolver f = element.getOwnerDocument() instanceof HtmlDocument d && d.interactionState() instanceof InteractionState s
                ? s.canvasFonts() : null;
        return ctx().fonts(f != null ? f : SystemFonts.system());
    }

    @Override public HTMLCanvasElement getCanvas() { return element; }

    // ---- 状態・変換

    @Override public void save() { ctx().save(); }

    @Override public void restore() { ctx().restore(); }

    @Override
    public void reset() {
        ctx().reset();
        drew();
    }

    @Override public void scale(double x, double y) { ctx().scale(x, y); }

    @Override public void rotate(double angle) { ctx().rotate(angle); }

    @Override public void translate(double x, double y) { ctx().translate(x, y); }

    @Override public void transform(double a, double b, double c, double d, double e, double f) { ctx().transform(a, b, c, d, e, f); }

    @Override public void setTransform(double a, double b, double c, double d, double e, double f) { ctx().setTransform(a, b, c, d, e, f); }

    @Override public void resetTransform() { ctx().resetTransform(); }

    // ---- 合成

    @Override public double getGlobalAlpha() { return ctx().globalAlpha(); }

    @Override public void setGlobalAlpha(double alpha) { ctx().globalAlpha(alpha); }

    @Override public String getGlobalCompositeOperation() { return ctx().globalCompositeOperation(); }

    @Override public void setGlobalCompositeOperation(String operation) { ctx().globalCompositeOperation(operation); }

    @Override public boolean isImageSmoothingEnabled() { return ctx().imageSmoothingEnabled(); }

    @Override public void setImageSmoothingEnabled(boolean enabled) { ctx().imageSmoothingEnabled(enabled); }

    // ---- 塗りと線の様式

    @Override public Object getFillStyle() { return style(ctx().fillStyle()); }

    @Override public void setFillStyle(String color) { ctx().fillStyle(color); }

    @Override public void setFillStyle(CanvasGradient gradient) { if (gradient instanceof Gradient g) ctx().fillStyle(remember(g)); }

    @Override public Object getStrokeStyle() { return style(ctx().strokeStyle()); }

    @Override public void setStrokeStyle(String color) { ctx().strokeStyle(color); }

    @Override public void setStrokeStyle(CanvasGradient gradient) { if (gradient instanceof Gradient g) ctx().strokeStyle(remember(g)); }

    @Override
    public CanvasGradient createLinearGradient(double x0, double y0, double x1, double y1) {
        return new Gradient(ctx().createLinearGradient(x0, y0, x1, y1));
    }

    @Override
    public CanvasGradient createRadialGradient(double x0, double y0, double r0, double x1, double y1, double r1) {
        if (r0 < 0 || r1 < 0) throw new DOMException("半径が負", "IndexSizeError");
        return new Gradient(ctx().createRadialGradient(x0, y0, r0, x1, y1, r1));
    }

    @Override
    public CanvasGradient createConicGradient(double startAngle, double x, double y) {
        return new Gradient(ctx().createConicGradient(startAngle, x, y));
    }

    private io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient remember(Gradient g) {
        gradients.put(g.paint, g);
        return g.paint;
    }

    private Object style(Paint p) {
        if (p instanceof Paint.Solid s) return serialize(s.argb());
        Gradient g = p instanceof io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient cg ? gradients.get(cg) : null;
        return g != null ? g : "#000000";
    }

    /** 色の直列化（HTML §4.12.5.1.10: 不透明は {@code #rrggbb}、ほかは {@code rgba(r, g, b, a)}。a は元の値に戻る最短の桁）。 */
    static String serialize(int argb) {
        int a = argb >>> 24, r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
        if (a == 255) return String.format("#%02x%02x%02x", r, g, b);
        return "rgba(" + r + ", " + g + ", " + b + ", " + alpha(a) + ")";
    }

    private static String alpha(int a) {
        if (a == 0) return "0";
        for (int digits = 1; digits <= 3; digits++) {
            java.math.BigDecimal v = java.math.BigDecimal.valueOf(a / 255.0).setScale(digits, java.math.RoundingMode.HALF_UP);
            if (Math.round(v.doubleValue() * 255) == a) return v.stripTrailingZeros().toPlainString();
        }
        return Double.toString(a / 255.0);
    }

    // ---- 影

    @Override public double getShadowOffsetX() { return CanvasPathsAndShadows.shadow(ctx()).offsetX(); }

    @Override public void setShadowOffsetX(double offset) { ctx().shadowOffsetX(offset); }

    @Override public double getShadowOffsetY() { return CanvasPathsAndShadows.shadow(ctx()).offsetY(); }

    @Override public void setShadowOffsetY(double offset) { ctx().shadowOffsetY(offset); }

    @Override public double getShadowBlur() { return CanvasPathsAndShadows.shadow(ctx()).blur(); }

    @Override public void setShadowBlur(double blur) { ctx().shadowBlur(blur); }

    @Override public String getShadowColor() { return serialize(CanvasPathsAndShadows.shadow(ctx()).color()); }

    @Override public void setShadowColor(String color) { ctx().shadowColor(color); }

    // ---- 矩形・パスを描く

    @Override
    public void clearRect(double x, double y, double w, double h) {
        ctx().clearRect(x, y, w, h);
        drew();
    }

    @Override
    public void fillRect(double x, double y, double w, double h) {
        ctx().fillRect(x, y, w, h);
        drew();
    }

    @Override
    public void strokeRect(double x, double y, double w, double h) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(w) || !Double.isFinite(h)) return;
        ctx().stroke(new Path2D().rect(x, y, w, h)); // 今のパスは変えない
        drew();
    }

    @Override public void beginPath() { ctx().beginPath(); }

    @Override public void fill() { fill("nonzero"); }

    @Override
    public void fill(String fillRule) {
        ctx().fill(evenOdd(fillRule));
        drew();
    }

    @Override
    public void stroke() {
        ctx().stroke();
        drew();
    }

    @Override public void clip() { clip("nonzero"); }

    @Override public void clip(String fillRule) { ctx().clip(evenOdd(fillRule)); }

    @Override public boolean isPointInPath(double x, double y) { return isPointInPath(x, y, "nonzero"); }

    @Override public boolean isPointInPath(double x, double y, String fillRule) { return ctx().isPointInPath(x, y, evenOdd(fillRule)); }

    @Override public boolean isPointInStroke(double x, double y) { return ctx().isPointInStroke(x, y); }

    /** 塗りの規則（{@code CanvasFillRule}。知らない値は IDL の列挙と同じく型の誤り）。 */
    private static boolean evenOdd(String fillRule) {
        if ("evenodd".equals(fillRule)) return true;
        if ("nonzero".equals(fillRule)) return false;
        throw new IllegalArgumentException("CanvasFillRule ではない: " + fillRule);
    }

    // ---- 文字

    @Override public void fillText(String text, double x, double y) { fillText(text, x, y, Double.POSITIVE_INFINITY); }

    @Override
    public void fillText(String text, double x, double y, double maxWidth) {
        withFonts().fillText(text, x, y, maxWidth);
        drew();
    }

    @Override public void strokeText(String text, double x, double y) { strokeText(text, x, y, Double.POSITIVE_INFINITY); }

    @Override
    public void strokeText(String text, double x, double y, double maxWidth) {
        withFonts().strokeText(text, x, y, maxWidth);
        drew();
    }

    @Override
    public TextMetrics measureText(String text) {
        io.github.bulixengine.core.l1_base.raster.canvas_2d.TextMetrics m = withFonts().measureText(text == null ? "" : text);
        return new Metrics(m.width(), m.actualBoundingBoxLeft(), m.actualBoundingBoxRight(), m.fontBoundingBoxAscent(),
                m.fontBoundingBoxDescent(), m.actualBoundingBoxAscent(), m.actualBoundingBoxDescent());
    }

    // ---- 線と文字の様式

    @Override public double getLineWidth() { return ctx().lineWidth(); }

    @Override public void setLineWidth(double width) { ctx().lineWidth(width); }

    @Override public String getLineCap() { return ctx().lineCap(); }

    @Override public void setLineCap(String cap) { ctx().lineCap(cap); }

    @Override public String getLineJoin() { return ctx().lineJoin(); }

    @Override public void setLineJoin(String join) { ctx().lineJoin(join); }

    @Override public double getMiterLimit() { return ctx().miterLimit(); }

    @Override public void setMiterLimit(double limit) { ctx().miterLimit(limit); }

    @Override
    public void setLineDash(List<Double> segments) {
        if (segments == null) return;
        double[] d = new double[segments.size()];
        for (int i = 0; i < d.length; i++) {
            Double v = segments.get(i);
            if (v == null) return;
            d[i] = v;
        }
        ctx().setLineDash(d);
    }

    @Override
    public List<Double> getLineDash() {
        List<Double> out = new ArrayList<>();
        for (double d : ctx().getLineDash()) out.add(d);
        return out;
    }

    @Override public double getLineDashOffset() { return ctx().lineDashOffset(); }

    @Override public void setLineDashOffset(double offset) { ctx().lineDashOffset(offset); }

    @Override public String getFont() { return ctx().font().cssText(); }

    @Override
    public void setFont(String font) {
        FontShorthand f = FontShorthand.parse(font, this::fontSource);
        if (f != null) ctx().font(new CanvasFont(f.cssText(), f.sizePx(), f.weight(), f.italic(), f.family()));
    }

    /** {@code font} の相対の値（{@code em}・{@code vw}・{@code bolder} ほか）の基準: 未反映の変更を反映した後の、要素の算出値（HTML §4.12.5.1.4）。 */
    private FontShorthand.Source fontSource() {
        HtmlDocument doc = element.getOwnerDocument() instanceof HtmlDocument d ? d : null;
        if (doc == null || !(doc.interactionState() instanceof InteractionState state)) {
            return FontShorthand.Source.of(null, null, 0, 0, ContainerBox.NONE_SIZE, null);
        }
        LayoutQuery layout = doc.layoutQuery();
        if (layout != null) layout.metrics(element); // getComputedStyle と同じく、問いが未反映の変更を反映する
        List<HtmlNode> ancestors = new ArrayList<>();
        for (HtmlNode n = element.parent(); n != null; n = n.parent()) ancestors.addFirst(n);
        ContainerScope scope = new ContainerScope(state);
        for (HtmlNode n : ancestors) {
            Style st = styleOf(state, n);
            if (st != null) scope.push(n, st);
        }
        return FontShorthand.Source.of(styleOf(state, element), doc.getDocumentElement() instanceof HtmlNode root ? styleOf(state, root) : null,
                layout != null ? layout.viewportWidth() : 0, layout != null ? layout.viewportHeight() : 0, scope.nearestSizeContainer(element.parent()),
                state.canvasFonts());
    }

    private static @Nullable Style styleOf(InteractionState state, HtmlNode node) {
        ComputedStyle computed = state.computedStyleOf(node);
        return computed != null ? computed.typed() : null;
    }

    @Override public String getTextAlign() { return ctx().textAlign(); }

    @Override public void setTextAlign(String align) { ctx().textAlign(align); }

    @Override public String getTextBaseline() { return ctx().textBaseline(); }

    @Override public void setTextBaseline(String baseline) { ctx().textBaseline(baseline); }

    @Override public String getDirection() { return ctx().direction(); }

    @Override public void setDirection(String direction) { ctx().direction(direction); }

    // ---- パス

    @Override public void closePath() { ctx().closePath(); }

    @Override public void moveTo(double x, double y) { ctx().moveTo(x, y); }

    @Override public void lineTo(double x, double y) { ctx().lineTo(x, y); }

    @Override public void quadraticCurveTo(double cpx, double cpy, double x, double y) { CanvasPathsAndShadows.quadraticCurveTo(ctx(), cpx, cpy, x, y); }

    @Override
    public void bezierCurveTo(double cp1x, double cp1y, double cp2x, double cp2y, double x, double y) {
        ctx().bezierCurveTo(cp1x, cp1y, cp2x, cp2y, x, y);
    }

    @Override
    public void arcTo(double x1, double y1, double x2, double y2, double radius) {
        if (radius < 0) throw new DOMException("半径が負", "IndexSizeError");
        ctx().arcTo(x1, y1, x2, y2, radius);
    }

    @Override public void rect(double x, double y, double w, double h) { ctx().rect(x, y, w, h); }

    @Override public void roundRect(double x, double y, double w, double h) { roundRect(x, y, w, h, 0); }

    @Override
    public void roundRect(double x, double y, double w, double h, double radii) {
        if (radii < 0) throw new IllegalArgumentException("RangeError: 半径が負");
        ctx().roundRect(x, y, w, h, radii);
    }

    @Override public void arc(double x, double y, double radius, double startAngle, double endAngle) { arc(x, y, radius, startAngle, endAngle, false); }

    @Override
    public void arc(double x, double y, double radius, double startAngle, double endAngle, boolean counterclockwise) {
        if (radius < 0) throw new DOMException("半径が負", "IndexSizeError");
        ctx().arc(x, y, radius, startAngle, endAngle, counterclockwise);
    }

    @Override
    public void ellipse(double x, double y, double radiusX, double radiusY, double rotation, double startAngle, double endAngle) {
        ellipse(x, y, radiusX, radiusY, rotation, startAngle, endAngle, false);
    }

    @Override
    public void ellipse(double x, double y, double radiusX, double radiusY, double rotation, double startAngle, double endAngle,
                        boolean counterclockwise) {
        if (radiusX < 0 || radiusY < 0) throw new DOMException("半径が負", "IndexSizeError");
        ctx().ellipse(x, y, radiusX, radiusY, rotation, startAngle, endAngle, counterclockwise);
    }

    /** 公開のグラデーション（内部の塗りを包む）。 */
    private static final class Gradient implements CanvasGradient {
        final io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient paint;

        Gradient(io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasGradient paint) {
            this.paint = paint;
        }

        @Override
        public void addColorStop(double offset, String color) {
            if (!(offset >= 0 && offset <= 1)) throw new DOMException("位置が 0〜1 の外: " + offset, "IndexSizeError");
            ColorSyntax colors = ColorSyntax.get();
            if (color == null || !colors.isColor(color) || color.trim().equalsIgnoreCase("currentcolor")) {
                throw new DOMException("色として読めない: " + color, "SyntaxError");
            }
            paint.addColorStop(offset, colors.parseColor(color));
        }
    }

    /** 文字の寸法の答え。 */
    private record Metrics(double width, double left, double right, double fontAscent, double fontDescent, double ascent,
                           double descent) implements TextMetrics {
        @Override public double getWidth() { return width; }
        @Override public double getActualBoundingBoxLeft() { return left; }
        @Override public double getActualBoundingBoxRight() { return right; }
        @Override public double getFontBoundingBoxAscent() { return fontAscent; }
        @Override public double getFontBoundingBoxDescent() { return fontDescent; }
        @Override public double getActualBoundingBoxAscent() { return ascent; }
        @Override public double getActualBoundingBoxDescent() { return descent; }
    }
}
