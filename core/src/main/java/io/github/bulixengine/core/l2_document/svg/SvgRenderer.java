package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.Paint;
import io.github.bulixengine.core.l1_base.raster.vector_path.Path2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasFont;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * SVG 1.1 / SVG 2 の静止画としての部分集合を、{@link CanvasRenderingContext2D} の上に描く。
 *
 * 入力は HTML パーサが組んだ {@code svg} 要素の木（インライン）か、{@link SvgImage#parse} が同じパーサで組んだ木（画像）。
 * HTML パーサは要素名と属性名を小文字にするので、{@code viewBox} は {@code viewbox}、{@code linearGradient} は
 * {@code lineargradient} として読む。
 *
 * 対応: {@code g} / {@code defs} / {@code use} / {@code symbol}、{@code rect}（{@code rx} / {@code ry}）・{@code circle}・
 * {@code ellipse}・{@code line}・{@code polyline}・{@code polygon}・{@code path}・{@code text}・{@code image}（{@link SvgImageElement}）、{@code viewBox} と
 * {@code preserveAspectRatio}、{@code transform} 属性（matrix / translate / scale / rotate / skewX / skewY）、
 * {@code fill} / {@code stroke} とその不透明度・線幅・端・結合・マイター・破線・{@code fill-rule}・{@code opacity}（グループは
 * 別のビットマップに描いて重ねる）、{@code linearGradient} / {@code radialGradient}・{@code pattern}
 * （{@link SvgPaintServers}）、{@code clip-path}（基本図形と {@code <clipPath>}）と
 * {@code mask}（{@code <mask>} と文書の外の画像の層。位置・大きさ・繰り返し・箱・読み方・合成。{@link SvgEffects}・{@link SvgMaskLayers}）、CSS の {@code transform}・{@code transform-origin}・{@code transform-box}・個別の変形
 * プロパティ（{@link SvgTransforms}）、{@code currentColor}、
 * 提示属性と {@code style} 属性（宣言の優先は style が上）。
 *
 * スタイルシートの規則（ページの {@code <style>}・{@code svg} 内の {@code <style>}）は、セレクタが一致した要素の提示属性として
 * 適用する。優先は提示属性 < スタイルシート（カスケード順）< {@code style} 属性。状態（{@code :hover} など）・疑似要素・
 * {@code @container}・{@code var()} の規則は対象外。
 *
 * LIMITATION(BX-023):
 * {@code filter}・{@code marker}・{@code tspan} の個別配置・{@code textPath}・
 * {@code symbol} の {@code viewBox} は持たない。テキストは {@link CanvasRenderingContext2D#fillText} と同じ制約（回転しない）。
 */
public final class SvgRenderer {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 20_000;
    private static final Set<String> SHAPES = Set.of("rect", "circle", "ellipse", "line", "polyline", "polygon", "path");
    static final Set<String> NON_RENDERED = Set.of("defs", "lineargradient", "radialgradient", "clippath", "mask",
            "pattern", "marker", "symbol", "style", "title", "desc", "metadata", "filter", "script");

    CanvasRenderingContext2D ctx;
    private FontResolver fonts;
    /** CSS の勾配の層を塗る口（{@link GradientPainter}。描き手を呼ぶ paint が渡す。null なら塗れない）。 */
    private GradientPainter gradients;
    /** マスクの層の文書の外の画像（写しが箱の組み立てで引いたもの。{@link SvgSnapshot#image}。引けなかった URL は null）。 */
    Function<String, SvgSnapshot.Image> images = url -> null;
    final Map<String, HtmlNode> ids = new HashMap<>();
    private int nodeBudget = MAX_NODES;
    double vpW;
    double vpH;
    /** {@code <clipPath>} の覆いを描いている（子を白で塗り、線・不透明度・マスクを使わない。{@link SvgEffects}）。 */
    boolean clipMode;
    private final SvgEffects effects = new SvgEffects(this);
    private final SvgPaintServers paints = new SvgPaintServers(this);
    /** 根の継ぐ値（{@link SvgStyle#root}。参照先の要素〔{@code <pattern>}・勾配〕の中身が継ぐ）。 */
    SvgStyle root;

    private SvgRenderer(CanvasRenderingContext2D ctx) {
        this.ctx = ctx;
    }

    /**
     * {@code svg} 要素を {@code pxW × pxH} のビットマップに描く。{@code viewBox} があればそこから、なければ
     * {@code width} / {@code height}（なければ 300×150）の座標系から、{@code preserveAspectRatio} に従って写す。
     *
     * @param currentColor {@code currentColor} と {@code color} の初期値（非乗算 ARGB）
     */
    public static Pixmap render(HtmlNode svg, int pxW, int pxH, int currentColor, FontResolver fonts) {
        return render(svg, pxW, pxH, currentColor, fonts, null);
    }

    /** @param sheet 要素に当てるスタイルシート（null なら提示属性と {@code style} 属性だけ） */
    public static Pixmap render(HtmlNode svg, int pxW, int pxH, int currentColor, FontResolver fonts, StyleSheet sheet) {
        return renderDeclared(svg, pxW, pxH, Double.NaN, Double.NaN, currentColor, fonts, null, SvgSnapshot.ofImage(svg, sheet));
    }

    /**
     * {@code viewportW × viewportH} は画像の具体的な大きさ（CSS px。CSS Images 3 §5.3）。{@code viewBox} が無く {@code width} と {@code height} の絶対の
     * 長さが揃わない文書は、これをビューポートにする（割合の長さは具体的な大きさに対して解く。BX-323B の 5。以前は片方だけの長さをビューポートにして
     * 絵を引き伸ばした）。NaN なら足りない方を 300×150 で補う。
     * {@code snap} は写し（規則の宣言・マスクの層の文書の外の画像・部分木の外から引いた要素。{@code svg} はその根）。{@code gradients} は CSS の
     * 勾配の層を塗る口（{@link GradientPainter}。null なら塗れない）。
     */
    static Pixmap renderDeclared(HtmlNode svg, int pxW, int pxH, double viewportW, double viewportH, int currentColor, FontResolver fonts,
                                 GradientPainter gradients, SvgSnapshot snap) {
        int w = Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxW));
        int h = Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxH));
        SvgRenderer r = start(svg, w, h, fonts, gradients, snap);
        CanvasRenderingContext2D ctx = r.ctx;
        SvgSize.Size size = snap.size();
        double[] vb = SvgSize.viewBox(svg);
        boolean fluid = vb == null && size.width() != 0 && size.height() != 0 && (Double.isNaN(size.width()) || Double.isNaN(size.height()));
        double docW = !Double.isNaN(size.width()) && !(fluid && viewportW > 0) ? size.width() : viewportW > 0 ? viewportW : 300;
        double docH = !Double.isNaN(size.height()) && !(fluid && viewportH > 0) ? size.height() : viewportH > 0 ? viewportH : 150;
        double vbW = vb != null ? vb[2] : docW;
        double vbH = vb != null ? vb[3] : docH;
        r.vpW = vbW;
        r.vpH = vbH;
        Matrix2D fit = SvgSize.viewBoxTransform(vb, vbW, vbH, w, h, svg.getAttribute("preserveaspectratio"));
        if (SvgSize.viewBoxDisablesRendering(svg) || !(docW > 0) || !(docH > 0)) return ctx.bitmap(); // 幅か高さが 0 は描かない
        r.root = snap.rootStyle(docW, docH, currentColor, fonts);
        SvgStyle st = r.root.child(svg);
        if (snap.document) SvgImage.paintCanvas(ctx, st, w, h);
        // 根の clip-path・mask は CSS の箱（CSS px。viewBox の前）の座標。属性だけを読む（style と規則の値は文書の箱が切る）
        ctx.setTransform(Matrix2D.scale(w / docW, h / docH));
        SvgEffects.Layers fx = r.effects.begin(svg, st, new double[]{0, 0, docW, docH}, rootAttribute(svg, "clip-path", snap),
                st.masked(rootAttribute(svg, "mask", snap)), 0);
        if (fx != null) r.ctx = r.newCanvas();
        r.ctx.setTransform(fit);
        if (vb != null && !SvgSize.isSlice(svg.getAttribute("preserveaspectratio"))) {
            // viewBox の外は描かない（meet のとき余白に出ない）。slice は出力の枠で切れる。
            r.ctx.clip(new Path2D().rect(vb[0], vb[1], vb[2], vb[3]), false);
        }
        r.renderChildren(svg, st, 0);
        if (fx != null) {
            SvgEffects.apply(r.ctx, fx);
            ctx.resetTransform();
            ctx.drawImage(r.ctx, 0, 0);
        }
        return ctx.bitmap();
    }

    /** 根の {@code svg} の提示属性 {@code name}。{@code style} 属性か規則が同じプロパティ（ロングハンドを含む）を宣言していれば null（文書の箱が扱う）。 */
    private static String rootAttribute(HtmlNode svg, String name, SvgSnapshot snap) {
        for (String k : snap.declared().getOrDefault(svg, Map.of()).keySet()) if (k.startsWith(name)) return null;
        return svg.getAttribute(name);
    }

    /**
     * 容器 {@code container}（{@code <mask>} など。{@link SvgReference}）の子を {@code pxW × pxH} に描く。{@code toPixels} は容器の中身の座標から画素への
     * 変換、{@code vpW × vpH} は長さの割合の基準（BX-323B ②）。
     */
    static Pixmap renderContent(HtmlNode container, int pxW, int pxH, Matrix2D toPixels, double vpW, double vpH, int currentColor,
                                FontResolver fonts, GradientPainter gradients, SvgSnapshot snap) {
        SvgRenderer r = start(container, Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxW)), Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxH)),
                fonts, gradients, snap);
        r.vpW = vpW;
        r.vpH = vpH;
        r.ctx.setTransform(toPixels);
        r.root = snap.rootStyle(vpW, vpH, currentColor, fonts);
        r.renderChildren(container, r.root.child(container), 0);
        return r.ctx.bitmap();
    }

    private static SvgRenderer start(HtmlNode root, int w, int h, FontResolver fonts, GradientPainter gradients, SvgSnapshot snap) {
        CanvasRenderingContext2D ctx = new CanvasRenderingContext2D(w, h);
        if (fonts != null) ctx.fonts(fonts);
        SvgRenderer r = new SvgRenderer(ctx);
        r.fonts = fonts;
        r.gradients = gradients;
        r.images = snap::image;
        r.collectIds(root, 0);
        for (HtmlNode t : snap.outside()) r.collectIds(t, 0); // 部分木の外から引いた要素（部分木の id が先）
        return r;
    }

    // ------------------------------------------------------------------ 木

    private void collectIds(HtmlNode n, int depth) {
        if (depth > MAX_DEPTH * 4) return;
        String id = n.getAttribute("id");
        if (id != null && !id.isEmpty()) ids.putIfAbsent(id, n);
        for (HtmlNode c : n.children()) {
            if (c.nodeType == NodeType.ELEMENT) collectIds(c, depth + 1);
        }
    }

    void renderChildren(HtmlNode parent, SvgStyle style, int depth) {
        for (HtmlNode c : parent.children()) {
            if (c.nodeType == NodeType.ELEMENT) renderElement(c, style, depth + 1);
        }
    }

    private void renderElement(HtmlNode el, SvgStyle parent, int depth) {
        if (depth > MAX_DEPTH || --nodeBudget < 0) return;
        String tag = el.tag;
        if (NON_RENDERED.contains(tag)) return;
        boolean isShape = SHAPES.contains(tag);
        boolean isContainer = switch (tag) { case "g", "a", "svg", "switch" -> true; default -> false; }; // SVG の容器（HTML の要素の定義ではない）
        if (!isShape && !isContainer && !tag.equals("use") && !tag.equals("text") && !tag.equals("image")) return;
        if (clipMode && isContainer) return; // <clipPath> の中身は図形・文字・use だけ（CSS Masking 1 §6.1）
        SvgStyle st = parent.child(el);
        if ("none".equals(st.local("display"))) return;

        double opacity = clipMode ? 1 : SvgUnits.alpha(st.local("opacity"));
        boolean opacityGroup = opacity < 0.999 && (isContainer || tag.equals("use"));
        ctx.save();
        CanvasRenderingContext2D parentCtx = null;
        SvgEffects.Layers fx = null;
        try {
            Matrix2D t = transformOf(el, st);
            if (t != null) ctx.transform(t.a(), t.b(), t.c(), t.d(), t.e(), t.f());
            fx = effects.begin(el, st, null, st.local("clip-path"), st, depth);

            if (opacityGroup || fx != null) {
                // 子が重なるグループの不透明度と参照の覆いは、別のビットマップにまとめて描いてから一度に重ねる
                parentCtx = ctx;
                ctx = newCanvas();
                ctx.setTransform(parentCtx.getTransform());
            }
            switch (tag) {
                case "g", "a", "switch" -> renderChildren(el, st, depth);
                case "svg" -> renderNestedSvg(el, st, depth);
                case "use" -> renderUse(el, st, depth);
                case "text" -> renderText(el, st, opacity);
                case "image" -> SvgImageElement.draw(this, el, st, opacity);
                default -> renderShape(el, st, opacity);
            }
        } finally {
            if (parentCtx != null) {
                CanvasRenderingContext2D layer = ctx;
                ctx = parentCtx;
                if (fx != null) SvgEffects.apply(layer, fx);
                ctx.save();
                ctx.resetTransform();
                ctx.globalAlpha(opacityGroup ? opacity : 1); // 図形の不透明度は塗りに掛けてある
                ctx.drawImage(layer, 0, 0);
                ctx.restore();
            }
            ctx.restore();
        }
    }

    /**
     * 要素の変換（{@link SvgTransforms#of}）: {@code style} 属性・規則の CSS の値と属性の字句を分けて読み、{@code transform-box} の参照の箱
     * （{@code view-box} は今のビューポート、{@code fill-box}・{@code stroke-box} は {@link SvgBounds}）と {@code transform-origin} を掛ける。
     */
    Matrix2D transformOf(HtmlNode el, SvgStyle st) {
        return SvgTransforms.of(el, name -> st.computed(st.local(name)), kind -> switch (kind) {
            case VIEW -> new double[]{0, 0, vpW, vpH};
            case FILL -> SvgBounds.of(this, el, st, false);
            case STROKE -> SvgBounds.of(this, el, st, true);
        });
    }

    /** 字の書体の解決（null なら描き先の既定）。 */
    FontResolver fonts() {
        return fonts;
    }

    GradientPainter gradients() {
        return gradients;
    }

    /** 出力と同じ大きさの透明な描き先（層・覆い）。 */
    CanvasRenderingContext2D newCanvas() {
        CanvasRenderingContext2D c = new CanvasRenderingContext2D(ctx.width(), ctx.height());
        if (fonts != null) c.fonts(fonts);
        return c;
    }

    /**
     * {@code target} に変換 {@code t}・長さの割合の基準 {@code w × h} で {@code body} を描く（{@code clip} なら {@code <clipPath>} の覆いとして）。
     * 描き先と状態は戻す。
     */
    void paintInto(CanvasRenderingContext2D target, Matrix2D t, boolean clip, double w, double h, Runnable body) {
        CanvasRenderingContext2D savedCtx = ctx;
        boolean savedMode = clipMode;
        double pw = vpW, ph = vpH;
        ctx = target;
        ctx.setTransform(t);
        clipMode = clip;
        vpW = w;
        vpH = h;
        try {
            body.run();
        } finally {
            ctx = savedCtx;
            clipMode = savedMode;
            vpW = pw;
            vpH = ph;
        }
    }

    private void renderNestedSvg(HtmlNode el, SvgStyle st, int depth) {
        if (SvgSize.viewBoxDisablesRendering(el)) return; // 幅か高さが 0 の viewBox は描かない（SVG 1.1 §7.7）
        double x = st.length(el.getAttribute("x"), 0, vpW);
        double y = st.length(el.getAttribute("y"), 0, vpH);
        SvgSize.Size size = SvgSize.of(el, st);
        double w = Double.isNaN(size.width()) ? vpW : size.width();
        double h = Double.isNaN(size.height()) ? vpH : size.height();
        if (!(w > 0) || !(h > 0)) return; // 幅か高さが 0 の svg は描かない（SVG 1.1 §7.7）
        double[] vb = SvgSize.viewBox(el);
        double pw = vpW, ph = vpH;
        if (vb != null) {
            Matrix2D m = SvgSize.viewBoxTransform(vb, vb[2], vb[3], w, h, el.getAttribute("preserveaspectratio"));
            Matrix2D at = Matrix2D.translate(x, y).multiply(m);
            ctx.transform(at.a(), at.b(), at.c(), at.d(), at.e(), at.f());
            vpW = vb[2];
            vpH = vb[3];
        } else { // viewBox が無くても入れ子の svg は新しいビューポート（割合の長さと view-box の基準。WPT の transform-box/view-box-nested）
            ctx.translate(x, y);
            vpW = w;
            vpH = h;
        }
        renderChildren(el, st, depth);
        vpW = pw;
        vpH = ph;
    }

    private void renderUse(HtmlNode el, SvgStyle st, int depth) {
        HtmlNode target = useTarget(el);
        if (target == null) return;
        double x = st.length(el.getAttribute("x"), 0, vpW);
        double y = st.length(el.getAttribute("y"), 0, vpH);
        ctx.translate(x, y);
        if (target.tag.equals("symbol")) {
            if (!clipMode) renderChildren(target, st.child(target), depth); // <clipPath> の use は図形・文字を直に指すものだけ
        } else {
            renderElement(target, st, depth + 1);
        }
    }

    /** {@code use} の参照先（自分の祖先は指さない）。無ければ null。 */
    HtmlNode useTarget(HtmlNode use) {
        String href = use.getAttributeOr("href", use.getAttribute("xlink:href"));
        if (href == null || !href.startsWith("#")) return null;
        HtmlNode target = ids.get(href.substring(1));
        return target == null || isAncestor(target, use) ? null : target;
    }

    private static boolean isAncestor(HtmlNode maybeAncestor, HtmlNode of) {
        for (HtmlNode p = of; p != null; p = p.parent()) if (p == maybeAncestor) return true;
        return false;
    }

    // ------------------------------------------------------------------ 図形

    private void renderShape(HtmlNode el, SvgStyle st, double opacity) {
        Path2D path = SvgShapes.path(el, st, vpW, vpH);
        if (path == null || path.isEmpty()) return;
        if (!"hidden".equals(st.get("visibility")) && !"collapse".equals(st.get("visibility"))) {
            drawPath(path, st, opacity);
        }
    }

    private void drawPath(Path2D path, SvgStyle st, double elementOpacity) {
        if (clipMode) { // <clipPath> の覆い: 形を clip-rule で白に塗る（塗り・線の指定は使わない）
            ctx.fillStyle(Paint.solid(0xFFFFFFFF));
            ctx.fill(path, "evenodd".equals(st.get("clip-rule")));
            return;
        }
        double[] bbox = path.bounds(Matrix2D.IDENTITY);
        Paint fill = paints.of(st.get("fill"), st, bbox, SvgUnits.alpha(st.get("fill-opacity")) * elementOpacity);
        Paint stroke = paints.of(st.get("stroke"), st, bbox, SvgUnits.alpha(st.get("stroke-opacity")) * elementOpacity);
        boolean evenOdd = "evenodd".equals(st.get("fill-rule"));
        if (fill != null) {
            ctx.fillStyle(fill);
            ctx.fill(path, evenOdd);
        }
        double sw = strokeWidth(st);
        if (stroke != null && sw > 0) {
            ctx.strokeStyle(stroke);
            ctx.lineWidth(sw);
            ctx.lineCap(switch (String.valueOf(st.get("stroke-linecap"))) {
                case "round" -> "round";
                case "square" -> "square";
                default -> "butt";
            });
            ctx.lineJoin(switch (String.valueOf(st.get("stroke-linejoin"))) {
                case "round" -> "round";
                case "bevel" -> "bevel";
                default -> "miter";
            });
            ctx.miterLimit(number(st.get("stroke-miterlimit"), 4));
            double[] dash = dashArray(st);
            ctx.setLineDash(dash == null ? new double[0] : dash);
            ctx.lineDashOffset(st.length(st.get("stroke-dashoffset"), 0, diagonal()));
            ctx.stroke(path);
        }
    }

    /** 線の太さ。 */
    double strokeWidth(SvgStyle st) {
        return st.length(st.get("stroke-width"), 1, diagonal());
    }

    /** 文字の箱 {@code {x0, y0, x1, y1}} の近似（字の幅は大きさの 0.6 倍。グラデーションと {@link SvgBounds} が使う）。文字が無ければ null。 */
    double[] textBounds(HtmlNode el, SvgStyle st) {
        String content = collapseSpaces(el.getTextContent());
        if (content.isEmpty()) return null;
        double x = firstLength(el, st, "x", vpW), y = firstLength(el, st, "y", vpH), size = st.fontSize();
        return new double[]{x, y - size, x + size * content.length() * 0.6, y};
    }

    private void renderText(HtmlNode el, SvgStyle st, double opacity) {
        String content = collapseSpaces(el.getTextContent());
        if (content.isEmpty() || "hidden".equals(st.get("visibility"))) return;
        double x = firstLength(el, st, "x", vpW), y = firstLength(el, st, "y", vpH);
        double size = st.fontSize();
        if (!(size > 0)) return;
        String family = st.get("font-family");
        ctx.font(CanvasFont.of((float) size, st.fontWeight(), st.italic(),
                family == null || family.isEmpty() ? "sans-serif" : family));
        ctx.textAlign(switch (String.valueOf(st.get("text-anchor"))) {
            case "middle" -> "center";
            case "end" -> "right";
            default -> "left";
        });
        ctx.textBaseline("alphabetic");
        Paint fill = clipMode ? Paint.solid(0xFFFFFFFF)
                : paints.of(st.get("fill"), st, textBounds(el, st), SvgUnits.alpha(st.get("fill-opacity")) * opacity);
        if (fill != null) {
            ctx.fillStyle(fill);
            ctx.fillText(content, x, y);
        }
    }

    private static String collapseSpaces(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    /** {@code <text>} の位置の属性 {@code name}（長さの並び）の最初の値。無い・読めないなら 0。 */
    private static double firstLength(HtmlNode el, SvgStyle st, String name, double ref) {
        String list = el.getAttribute(name);
        if (list == null) return 0;
        List<String> parts = SvgUnits.split(list, true);
        return parts.isEmpty() ? 0 : st.length(parts.getFirst(), 0, ref);
    }

    // ------------------------------------------------------------------ 数値・変換

    static double number(String s, double def) {
        if (s == null) return def;
        try {
            double v = Double.parseDouble(s.trim());
            return Double.isFinite(v) ? v : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static double[] numbers(String s) {
        if (s == null) return new double[0];
        String[] parts = s.trim().split("[\\s,]+");
        double[] out = new double[parts.length];
        int n = 0;
        for (String p : parts) {
            if (p.isEmpty()) continue;
            try {
                out[n++] = Double.parseDouble(p);
            } catch (NumberFormatException e) {
                break;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** 破線の長さの列。{@code none}・読めない値・負の値・全て 0 は null（実線。SVG 2 §13.5.6）。 */
    private double[] dashArray(SvgStyle st) {
        String s = st.get("stroke-dasharray");
        if (s == null || s.isBlank() || s.trim().equalsIgnoreCase("none")) return null;
        List<String> parts = SvgUnits.split(s, true);
        double[] v = new double[parts.size()];
        double sum = 0;
        for (int i = 0; i < v.length; i++) {
            v[i] = st.length(parts.get(i), Double.NaN, diagonal());
            if (!(v[i] >= 0)) return null;
            sum += v[i];
        }
        return sum > 0 ? v : null;
    }

    /** 線の長さの割合の基準（ビューポートの対角の √((w²+h²)/2)。SVG 2 §8.9）。 */
    private double diagonal() {
        return Math.sqrt((vpW * vpW + vpH * vpH) / 2);
    }
}
