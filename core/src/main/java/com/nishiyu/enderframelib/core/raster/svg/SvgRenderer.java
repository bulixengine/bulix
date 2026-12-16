package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.ColorParser;
import com.nishiyu.enderframelib.core.css.MaskShorthand;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.raster.CanvasGradient;
import com.nishiyu.enderframelib.core.raster.canvas.CanvasRenderingContext2D;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Path2D;
import com.nishiyu.enderframelib.core.raster.Paint;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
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
 * 別のビットマップに描いて重ねる）、{@code linearGradient} / {@code radialGradient}（{@code gradientUnits} /
 * {@code gradientTransform} / {@code spreadMethod} / {@code href} の継承）、{@code clip-path}（基本図形と {@code <clipPath>}）と
 * {@code mask}（{@code <mask>} と文書の外の画像の層。位置・大きさ・繰り返し・箱・読み方・合成。{@link SvgEffects}・{@link SvgMaskLayers}）、CSS の {@code transform}・{@code transform-origin}・{@code transform-box}・個別の変形
 * プロパティ（{@link SvgTransforms}）、{@code currentColor}、
 * 提示属性と {@code style} 属性（宣言の優先は style が上）。
 *
 * スタイルシートの規則（ページの {@code <style>}・{@code svg} 内の {@code <style>}）は、セレクタが一致した要素の提示属性として
 * 適用する。優先は提示属性 < スタイルシート（カスケード順）< {@code style} 属性。状態（{@code :hover} など）・疑似要素・
 * {@code @container}・{@code var()} の規則は対象外。
 *
 * LIMITATION(R8):
 * {@code filter}・{@code marker}・{@code pattern}・{@code tspan} の個別配置・{@code textPath}・
 * {@code symbol} の {@code viewBox} は持たない。テキストは {@link CanvasRenderingContext2D#fillText} と同じ制約（回転しない）。
 */
public final class SvgRenderer {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 20_000;
    private static final Set<String> SHAPES = Set.of("rect", "circle", "ellipse", "line", "polyline", "polygon", "path");
    static final Set<String> NON_RENDERED = Set.of("defs", "lineargradient", "radialgradient", "clippath", "mask",
            "pattern", "marker", "symbol", "style", "title", "desc", "metadata", "filter", "script");

    /** 継承する提示属性。 */
    private static final Set<String> INHERITED = Set.of("fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
            "stroke-opacity", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-dasharray",
            "stroke-dashoffset", "color", "font-size", "font-family", "font-weight", "font-style", "text-anchor",
            "visibility", "clip-rule", "image-orientation");
    static final Set<String> PRESENTATION = Set.of("fill", "fill-opacity", "fill-rule", "stroke", "stroke-width",
            "stroke-opacity", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-dasharray",
            "stroke-dashoffset", "color", "font-size", "font-family", "font-weight", "font-style", "text-anchor",
            "visibility", "clip-rule", "opacity", "display", "stop-color", "stop-opacity", "clip-path", "mask", "mask-image",
            "mask-type", "transform", "transform-origin");
    /**
     * CSS だけの宣言（提示属性を持たない。規則と {@code style} 属性から読む）。{@code rotate} は {@code <text>} の属性と同じ名前なので、属性を
     * 変換として読まない。
     */
    static final Set<String> CSS_ONLY = Set.of("transform-box", "translate", "rotate", "scale", "mask-position", "mask-size", "mask-repeat",
            "mask-origin", "mask-clip", "mask-mode", "mask-composite", "image-orientation");
    /** 変換の属性は SVG の字句で別に読む（{@link SvgTransforms}。CSS の値が読めなければ属性へ戻る）。 */
    private static final Set<String> TRANSFORM_ATTRIBUTES = Set.of("transform", "transform-origin");

    CanvasRenderingContext2D ctx;
    private FontResolver fonts;
    /** CSS の勾配の層を塗る口（{@link GradientPainter}。描き手を呼ぶ paint が渡す。null なら塗れない）。 */
    private GradientPainter gradients;
    /** マスクの層の文書の外の画像（写しが箱の組み立てで引いたもの。{@link SvgSnapshot#image}。引けなかった URL は null）。 */
    Function<String, SvgSnapshot.Image> images = url -> null;
    /** 要素ごとの規則の提示属性の宣言（{@link SvgCascade#of}。節の同一性で引く）。無ければ空。 */
    private Map<HtmlNode, Map<String, String>> declared = Map.of();
    final Map<String, HtmlNode> ids = new HashMap<>();
    private int nodeBudget = MAX_NODES;
    double vpW;
    double vpH;
    /** {@code <clipPath>} の覆いを描いている（子を白で塗り、線・不透明度・マスクを使わない。{@link SvgEffects}）。 */
    boolean clipMode;
    private final SvgEffects effects = new SvgEffects(this);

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
     * @param declared 要素ごとの規則の提示属性の宣言（{@link SvgCascade#of} が木の節について求めた表。写した木なら写しの節を鍵にした表。
     *                 描くときに規則を照らさないので、写した木は生きた文書の祖先を読まない。M8-8 ②）
     */
    /**
     * {@code viewportW × viewportH} は文書が寸法を持たないときのビューポート（画像の具体的な大きさ。CSS px。CSS Images 3 §5.3）。NaN なら 300×150。
     * {@code snap} は写し（規則の宣言・マスクの層の文書の外の画像・部分木の外から引いた要素。{@code svg} はその根）。{@code gradients} は CSS の
     * 勾配の層を塗る口（{@link GradientPainter}。null なら塗れない）。
     */
    static Pixmap renderDeclared(HtmlNode svg, int pxW, int pxH, double viewportW, double viewportH, int currentColor, FontResolver fonts,
                                 GradientPainter gradients, SvgSnapshot snap) {
        int w = Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxW));
        int h = Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxH));
        SvgRenderer r = start(svg, w, h, fonts, gradients, snap);
        CanvasRenderingContext2D ctx = r.ctx;
        Style root = rootStyle(currentColor);
        SvgSize.Size size = SvgSize.of(svg);
        double docW = !Double.isNaN(size.width()) ? size.width() : viewportW > 0 ? viewportW : 300;
        double docH = !Double.isNaN(size.height()) ? size.height() : viewportH > 0 ? viewportH : 150;
        double[] vb = SvgSize.viewBox(svg);
        double vbW = vb != null ? vb[2] : docW;
        double vbH = vb != null ? vb[3] : docH;
        r.vpW = vbW;
        r.vpH = vbH;
        Matrix2D fit = SvgSize.viewBoxTransform(vb, vbW, vbH, w, h, svg.getAttribute("preserveaspectratio"));
        if (SvgSize.viewBoxDisablesRendering(svg) || !(docW > 0) || !(docH > 0)) return ctx.bitmap(); // 幅か高さが 0 は描かない
        Style st = r.styleFor(svg, root);
        // 根の clip-path・mask は CSS の箱（CSS px。viewBox の前）の座標。属性だけを読む（style と規則の値は文書の箱が切る）
        ctx.setTransform(Matrix2D.scale(w / docW, h / docH));
        SvgEffects.Layers fx = r.effects.begin(svg, st, new double[]{0, 0, docW, docH}, r.rootAttribute(svg, "clip-path"),
                Style.masked(r.rootAttribute(svg, "mask")), 0);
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

    /** 根の {@code svg} の提示属性 {@code name}。{@code style} 属性か規則が同じプロパティを宣言していれば null（文書の箱が扱う）。 */
    private String rootAttribute(HtmlNode svg, String name) {
        Map<String, String> rules = declared.get(svg);
        String style = svg.getAttribute("style");
        if (rules != null && rules.containsKey(name) || style != null && style.toLowerCase(Locale.ROOT).contains(name)) return null;
        return svg.getAttribute(name);
    }

    /**
     * 容器 {@code container}（{@code <mask>} など。{@link SvgReference}）の子を {@code pxW × pxH} に描く。{@code toPixels} は容器の中身の座標から画素への
     * 変換、{@code vpW × vpH} は長さの割合の基準（M9-3B ②）。
     */
    static Pixmap renderContent(HtmlNode container, int pxW, int pxH, Matrix2D toPixels, double vpW, double vpH, int currentColor,
                                FontResolver fonts, GradientPainter gradients, SvgSnapshot snap) {
        SvgRenderer r = start(container, Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxW)), Math.max(1, Math.min(Pixmap.MAX_DIMENSION, pxH)),
                fonts, gradients, snap);
        r.vpW = vpW;
        r.vpH = vpH;
        r.ctx.setTransform(toPixels);
        r.renderChildren(container, r.styleFor(container, rootStyle(currentColor)), 0);
        return r.ctx.bitmap();
    }

    private static SvgRenderer start(HtmlNode root, int w, int h, FontResolver fonts, GradientPainter gradients, SvgSnapshot snap) {
        CanvasRenderingContext2D ctx = new CanvasRenderingContext2D(w, h);
        if (fonts != null) ctx.fonts(fonts);
        SvgRenderer r = new SvgRenderer(ctx);
        r.fonts = fonts;
        r.gradients = gradients;
        r.declared = snap.declared();
        r.images = snap::image;
        r.collectIds(root, 0);
        for (HtmlNode t : snap.outside()) r.collectIds(t, 0); // 部分木の外から引いた要素（部分木の id が先）
        return r;
    }

    /** 根の継ぐ値（{@code currentColor}・既定の塗りと線）。 */
    static Style rootStyle(int currentColor) {
        Style root = new Style();
        root.set("color", ColorParser.format(currentColor));
        root.set("fill", "black");
        root.set("stroke", "none");
        return root;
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

    void renderChildren(HtmlNode parent, Style style, int depth) {
        for (HtmlNode c : parent.children()) {
            if (c.nodeType == NodeType.ELEMENT) renderElement(c, style, depth + 1);
        }
    }

    private void renderElement(HtmlNode el, Style parent, int depth) {
        if (depth > MAX_DEPTH || --nodeBudget < 0) return;
        String tag = el.tag;
        if (NON_RENDERED.contains(tag)) return;
        boolean isShape = SHAPES.contains(tag);
        boolean isContainer = switch (tag) { case "g", "a", "svg", "switch" -> true; default -> false; }; // SVG の容器（HTML の要素の定義ではない）
        if (!isShape && !isContainer && !tag.equals("use") && !tag.equals("text") && !tag.equals("image")) return;
        if (clipMode && isContainer) return; // <clipPath> の中身は図形・文字・use だけ（CSS Masking 1 §6.1）
        Style st = styleFor(el, parent);
        if ("none".equals(st.local("display"))) return;

        double opacity = clipMode ? 1 : clamp01(number(st.local("opacity"), 1));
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
    Matrix2D transformOf(HtmlNode el, Style st) {
        return SvgTransforms.of(el, st::local, kind -> switch (kind) {
            case VIEW -> new double[]{0, 0, vpW, vpH};
            case FILL -> SvgBounds.of(this, el, st, false);
            case STROKE -> SvgBounds.of(this, el, st, true);
        });
    }

    /** 規則と {@code style} 属性から読む宣言か（提示属性と CSS だけの宣言）。 */
    static boolean declarable(String k) {
        return PRESENTATION.contains(k) || CSS_ONLY.contains(k) || SvgShapes.GEOMETRY.contains(k);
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

    private void renderNestedSvg(HtmlNode el, Style st, int depth) {
        if (SvgSize.viewBoxDisablesRendering(el)) return; // 幅か高さが 0 の viewBox は描かない（SVG 1.1 §7.7）
        double x = length(el.getAttribute("x"), 0, vpW);
        double y = length(el.getAttribute("y"), 0, vpH);
        SvgSize.Size size = SvgSize.of(el);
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

    private void renderUse(HtmlNode el, Style st, int depth) {
        HtmlNode target = useTarget(el);
        if (target == null) return;
        double x = length(el.getAttribute("x"), 0, vpW);
        double y = length(el.getAttribute("y"), 0, vpH);
        ctx.translate(x, y);
        if (target.tag.equals("symbol")) {
            if (!clipMode) renderChildren(target, styleFor(target, st), depth); // <clipPath> の use は図形・文字を直に指すものだけ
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

    private void renderShape(HtmlNode el, Style st, double opacity) {
        Path2D path = SvgShapes.path(el, st::local, vpW, vpH);
        if (path == null || path.isEmpty()) return;
        if (!"hidden".equals(st.get("visibility")) && !"collapse".equals(st.get("visibility"))) {
            drawPath(path, st, opacity);
        }
    }

    private void drawPath(Path2D path, Style st, double elementOpacity) {
        if (clipMode) { // <clipPath> の覆い: 形を clip-rule で白に塗る（塗り・線の指定は使わない）
            ctx.fillStyle(Paint.solid(0xFFFFFFFF));
            ctx.fill(path, "evenodd".equals(st.get("clip-rule")));
            return;
        }
        double[] bbox = path.bounds(Matrix2D.IDENTITY);
        Paint fill = paintFor(st.get("fill"), st, bbox, number(st.get("fill-opacity"), 1) * elementOpacity);
        Paint stroke = paintFor(st.get("stroke"), st, bbox, number(st.get("stroke-opacity"), 1) * elementOpacity);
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
            double[] dash = dashArray(st.get("stroke-dasharray"));
            ctx.setLineDash(dash == null ? new double[0] : dash);
            ctx.lineDashOffset(length(st.get("stroke-dashoffset"), 0, 0));
            ctx.stroke(path);
        }
    }

    /** 線の太さ（割合はビューポートの対角の √((w²+h²)/2) に対して）。 */
    double strokeWidth(Style st) {
        return length(st.get("stroke-width"), 1, Math.sqrt((vpW * vpW + vpH * vpH) / 2), st);
    }

    /** 字の大きさ（px）。 */
    double fontSize(Style st) {
        return length(st.get("font-size"), 16, 0);
    }

    /** 文字の箱 {@code {x0, y0, x1, y1}} の近似（字の幅は大きさの 0.6 倍。グラデーションと {@link SvgBounds} が使う）。文字が無ければ null。 */
    double[] textBounds(HtmlNode el, Style st) {
        String content = collapseSpaces(el.getTextContent());
        if (content.isEmpty()) return null;
        double x = firstLength(el.getAttribute("x"), 0, vpW), y = firstLength(el.getAttribute("y"), 0, vpH), size = fontSize(st);
        return new double[]{x, y - size, x + size * content.length() * 0.6, y};
    }

    private void renderText(HtmlNode el, Style st, double opacity) {
        String content = collapseSpaces(el.getTextContent());
        if (content.isEmpty() || "hidden".equals(st.get("visibility"))) return;
        double x = firstLength(el.getAttribute("x"), 0, vpW), y = firstLength(el.getAttribute("y"), 0, vpH);
        double size = fontSize(st);
        String weight = st.get("font-weight");
        String style = st.get("font-style");
        String family = st.get("font-family");
        ctx.font((style != null && style.startsWith("italic") ? "italic " : "")
                + (weight != null && !weight.isEmpty() ? weight + " " : "")
                + size + "px " + (family == null || family.isEmpty() ? "sans-serif" : family));
        ctx.textAlign(switch (String.valueOf(st.get("text-anchor"))) {
            case "middle" -> "center";
            case "end" -> "right";
            default -> "left";
        });
        ctx.textBaseline("alphabetic");
        Paint fill = clipMode ? Paint.solid(0xFFFFFFFF)
                : paintFor(st.get("fill"), st, textBounds(el, st), number(st.get("fill-opacity"), 1) * opacity);
        if (fill != null) {
            ctx.fillStyle(fill);
            ctx.fillText(content, x, y);
        }
    }

    private static String collapseSpaces(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    private static double firstLength(String list, double def, double ref) {
        if (list == null) return def;
        String[] parts = list.trim().split("[\\s,]+");
        return parts.length == 0 ? def : length(parts[0], def, ref);
    }

    // ------------------------------------------------------------------ 塗り

    /** {@code null} は塗らない。 */
    private Paint paintFor(String value, Style st, double[] bbox, double opacity) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty() || v.equalsIgnoreCase("none")) return null;
        double alpha = clamp01(opacity);
        if (v.regionMatches(true, 0, "url(", 0, 4)) {
            int close = v.indexOf(')');
            if (close < 0) return null;
            String ref = v.substring(4, close).trim();
            if (ref.length() >= 2 && (ref.startsWith("\"") || ref.startsWith("'"))) ref = ref.substring(1, ref.length() - 1);
            String fallback = v.substring(close + 1).trim();
            Paint g = ref.startsWith("#") ? gradientFor(ids.get(ref.substring(1)), bbox, alpha) : null;
            if (g != null) return g;
            return fallback.isEmpty() ? null : paintFor(fallback, st, bbox, opacity);
        }
        if (v.equalsIgnoreCase("currentcolor")) v = st.get("color") == null ? "black" : st.get("color");
        if (!ColorParser.isColor(v)) return null;
        int argb = ColorParser.parseColor(v);
        return Paint.solid(withAlpha(argb, alpha));
    }

    private Paint gradientFor(HtmlNode g, double[] bbox, double alpha) {
        if (g == null || !(g.tag.equals("lineargradient") || g.tag.equals("radialgradient"))) return null;
        boolean objectBox = !"userspaceonuse".equals(lower(inherited(g, "gradientunits")));
        if (objectBox && (bbox == null || bbox[2] - bbox[0] <= 0 || bbox[3] - bbox[1] <= 0)) return null;
        List<HtmlNode> stops = stopsOf(g);
        if (stops.isEmpty()) return null;
        if (stops.size() == 1) {
            return Paint.solid(withAlpha(stopColor(stops.get(0)), alpha * stopOpacity(stops.get(0))));
        }
        double bw = bbox == null ? 1 : bbox[2] - bbox[0];
        double bh = bbox == null ? 1 : bbox[3] - bbox[1];
        double refW = objectBox ? 1 : vpW, refH = objectBox ? 1 : vpH;
        CanvasGradient grad;
        if (g.tag.equals("lineargradient")) {
            grad = CanvasGradient.linear(
                    length(inherited(g, "x1"), 0, refW), length(inherited(g, "y1"), 0, refH),
                    length(inherited(g, "x2"), objectBox ? 1 : refW, refW), length(inherited(g, "y2"), 0, refH));
        } else {
            double cx = length(inherited(g, "cx"), objectBox ? 0.5 : refW / 2, refW);
            double cy = length(inherited(g, "cy"), objectBox ? 0.5 : refH / 2, refH);
            double r = length(inherited(g, "r"), objectBox ? 0.5 : Math.min(refW, refH) / 2, Math.min(refW, refH));
            double fx = inherited(g, "fx") == null ? cx : length(inherited(g, "fx"), cx, refW);
            double fy = inherited(g, "fy") == null ? cy : length(inherited(g, "fy"), cy, refH);
            grad = CanvasGradient.radial(fx, fy, 0, cx, cy, Math.max(0, r));
        }
        double last = 0;
        for (HtmlNode s : stops) {
            double off = offset(s.getAttribute("offset"));
            off = Math.max(last, Math.min(1, off));
            last = off;
            grad.addColorStop(off, withAlpha(stopColor(s), alpha * stopOpacity(s)));
        }
        grad.spread(switch (String.valueOf(lower(inherited(g, "spreadmethod")))) {
            case "reflect" -> CanvasGradient.Spread.REFLECT;
            case "repeat" -> CanvasGradient.Spread.REPEAT;
            default -> CanvasGradient.Spread.PAD;
        });
        Matrix2D m = Matrix2D.IDENTITY;
        if (objectBox) m = Matrix2D.translate(bbox[0], bbox[1]).multiply(Matrix2D.scale(bw, bh));
        Matrix2D gt = SvgTransforms.attribute(inherited(g, "gradienttransform"));
        if (gt != null) m = m.multiply(gt);
        grad.transform(m);
        return grad;
    }

    private static double offset(String s) {
        if (s == null) return 0;
        String t = s.trim();
        if (t.endsWith("%")) return number(t.substring(0, t.length() - 1), 0) / 100;
        return number(t, 0);
    }

    private int stopColor(HtmlNode stop) {
        Style st = styleFor(stop, new Style());
        String c = st.local("stop-color");
        if (c == null) return 0xFF000000;
        if (c.equalsIgnoreCase("currentcolor")) c = st.get("color") == null ? "black" : st.get("color");
        return ColorParser.isColor(c) ? ColorParser.parseColor(c) : 0xFF000000;
    }

    private double stopOpacity(HtmlNode stop) {
        return clamp01(number(styleFor(stop, new Style()).local("stop-opacity"), 1));
    }

    /** {@code href} をたどって stop を持つ最初のグラデーションの stop を返す。 */
    private List<HtmlNode> stopsOf(HtmlNode g) {
        HtmlNode cur = g;
        for (int i = 0; i < 8 && cur != null; i++) {
            List<HtmlNode> out = new ArrayList<>();
            for (HtmlNode c : cur.children()) if (c.nodeType == NodeType.ELEMENT && c.tag.equals("stop")) out.add(c);
            if (!out.isEmpty()) return out;
            cur = hrefTarget(cur);
        }
        return List.of();
    }

    private HtmlNode hrefTarget(HtmlNode n) {
        String href = n.getAttributeOr("href", n.getAttribute("xlink:href"));
        return href != null && href.startsWith("#") ? ids.get(href.substring(1)) : null;
    }

    /** グラデーションの属性は {@code href} の先から継承する。 */
    private String inherited(HtmlNode g, String attr) {
        HtmlNode cur = g;
        for (int i = 0; i < 8 && cur != null; i++) {
            String v = cur.getAttribute(attr);
            if (v != null) return v;
            cur = hrefTarget(cur);
        }
        return null;
    }

    private static String lower(String s) {
        return s == null ? null : s.trim().toLowerCase(Locale.ROOT);
    }

    private static int withAlpha(int argb, double alpha) {
        int a = (int) Math.round(((argb >>> 24) & 0xFF) * clamp01(alpha));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    // ------------------------------------------------------------------ スタイル

    /** 要素の宣言値（提示属性 + style 属性）と、継承する値。 */
    static final class Style {
        private final Map<String, String> own = new HashMap<>();
        private final Map<String, String> inheritedValues = new HashMap<>();

        void set(String k, String v) {
            own.put(k, v);
        }

        /**
         * 宣言を 1 つ当てる（後から当てたものが勝つ）。{@code mask} の短縮形は文書の宣言と同じ展開器で 8 つのロングハンドに開き（{@link MaskShorthand}。
         * 書かなかった項目は初期値に戻る）、読めなければ当てない（M9-3B ②）。
         */
        void put(String k, String v) {
            if (!k.equals("mask")) {
                own.put(k, v);
                return;
            }
            own.putAll(MaskShorthand.longhands(v));
        }

        /** {@code mask} の短縮形の値 {@code mask}（根の {@code svg} の提示属性）だけを当てた宣言。null なら null。 */
        static Style masked(String mask) {
            if (mask == null) return null;
            Style s = new Style();
            s.put("mask", mask);
            return s;
        }

        String local(String k) {
            return own.get(k);
        }

        String get(String k) {
            String v = own.get(k);
            return v != null ? v : inheritedValues.get(k);
        }
    }

    Style styleFor(HtmlNode el, Style parent) {
        Style s = new Style();
        for (String k : INHERITED) {
            String v = parent.get(k);
            if (v != null) s.inheritedValues.put(k, v);
        }
        String maskAttr = el.getAttribute("mask"); // 短縮形はロングハンドより先（提示属性の間の順は無い）
        if (maskAttr != null) s.put("mask", maskAttr.trim());
        for (String k : PRESENTATION) {
            if (k.equals("mask")) continue;
            String v = TRANSFORM_ATTRIBUTES.contains(k) ? null : el.getAttribute(k); // 変換の属性は SVG の字句（transformOf）
            if (v != null) s.put(k, v.trim());
        }
        Map<String, String> fromRules = declared.get(el);
        if (fromRules != null) for (Map.Entry<String, String> e : fromRules.entrySet()) s.put(e.getKey(), e.getValue());
        String style = el.getAttribute("style");
        if (style != null) {
            for (String decl : style.split(";")) {
                int colon = decl.indexOf(':');
                if (colon <= 0) continue;
                String k = decl.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = decl.substring(colon + 1).trim().replace("!important", "").trim();
                if (declarable(k) && !v.isEmpty()) s.put(k, v);
            }
        }
        // currentColor は color の確定後に引く（color 自体が currentColor / inherit のときは親のまま）
        String color = s.own.get("color");
        if (color != null && (color.equalsIgnoreCase("currentcolor") || color.equalsIgnoreCase("inherit"))) s.own.remove("color");
        for (Map.Entry<String, String> e : s.own.entrySet()) {
            if (e.getValue().equalsIgnoreCase("inherit") && !e.getKey().equals("color")) {
                String pv = parent.get(e.getKey());
                if (pv != null) e.setValue(pv);
            }
        }
        return s;
    }

    // ------------------------------------------------------------------ 数値・変換

    static double clamp01(double v) {
        return Double.isNaN(v) ? 1 : Math.max(0, Math.min(1, v));
    }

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

    private static double length(String s, double def, double ref, Style st) {
        return SvgSize.length(s, def, ref, st == null ? 16 : length(st.get("font-size"), 16, 0));
    }

    private static double length(String s, double def, double ref) {
        return SvgSize.length(s, def, ref, 16);
    }

    private static double[] dashArray(String s) {
        if (s == null || s.trim().equalsIgnoreCase("none")) return null;
        double[] v = numbers(s.replace("px", ""));
        if (v.length == 0) return null;
        double sum = 0;
        for (double d : v) {
            if (d < 0) return null;
            sum += d;
        }
        return sum > 0 ? v : null;
    }
}
