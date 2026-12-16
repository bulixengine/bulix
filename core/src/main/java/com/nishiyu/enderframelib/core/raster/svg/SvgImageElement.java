package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.raster.ExifOrientation;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Path2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.raster.canvas.CanvasRenderingContext2D;

import java.util.function.Function;

/**
 * SVG の {@code <image>} 要素（SVG 2 §12.4。M9-3B ②。{@link SvgRenderer} の委譲）: {@code href}（無ければ {@code xlink:href}）の文書の外の画像を
 * {@code x}・{@code y}・{@code width}・{@code height} のビューポートに {@code preserveAspectRatio} で写し、ビューポートで切る（UA の
 * {@code image { overflow: hidden }}）。
 *
 * <p>画像は写しが箱の組み立てでビューの画像の読み方から 1 度だけ引いたもの（{@link SvgSnapshot#image}。マスクの層の画像と同じ表）。ラスタの画像は
 * 要素の {@code image-orientation}（継ぐ。{@code from-image} が既定）でファイルの向きを直してから固有の大きさを読み、画像としての SVG は固有の
 * 幅・高さ・比を持つなら自分の比の箱に描いてから写し、持たなければビューポートの大きさの文書として描く。{@code width}・{@code height} の
 * {@code auto}（無い属性も）は固有の大きさと比から CSS の既定の大きさの決め方（CSS Images 3 §5.2。既定の大きさは 300×150）で決め、
 * どちらかが 0 以下なら描かない。読み込み中・読めない画像は描かない（箱だけを持つ）。</p>
 *
 * <p>何が壊れていたか: 以前は {@code <image>} を描かず（{@code image} を描く要素に数えなかった）、写しも {@code href} の画像を引かなかった。
 * WPT の {@code svg-image-orientation}・{@code -none}・{@code -aspect-ratio} は要素が丸ごと抜けた。</p>
 *
 * <p>制約: 画像としての SVG の根の {@code preserveAspectRatio} は無視せず（SVG 2 は {@code <image>} の値で置き換える）、固有の比の箱の中で自分の値で
 * 写す（固有の寸法と {@code viewBox} の比が違う文書だけが変わる）。画像としての SVG の中の {@code <image>} は外の資源を引かない。</p>
 */
final class SvgImageElement {
    /** CSS の既定の大きさ（CSS Images 3 §5.2 の default object size）。 */
    private static final double DEFAULT_W = 300, DEFAULT_H = 150;

    private SvgImageElement() {}

    /** 要素の画像の URL（{@code href} が {@code xlink:href} より先。SVG 2 §5.6.3）。無い・空なら null。 */
    static String href(HtmlNode el) {
        String v = el.getAttribute("href");
        if (v == null) v = el.getAttribute("xlink:href");
        if (v == null) return null;
        v = v.trim();
        return v.isEmpty() ? null : v;
    }

    /** 引いた画像の固有の大きさと比（{@code w}・{@code h} は分からなければ NaN、{@code ratio} も無ければ NaN）。 */
    private record Natural(double w, double h, double ratio) {
        static final Natural NONE = new Natural(Double.NaN, Double.NaN, Double.NaN);
    }

    private static Natural natural(SvgSnapshot.Image img, boolean oriented) {
        if (img == null) return Natural.NONE;
        if (img.svg() != null) return new Natural(img.svg().naturalWidth(), img.svg().naturalHeight(), img.svg().naturalRatio());
        Pixmap p = img.pixels();
        if (p == null || p.width() <= 0 || p.height() <= 0) return Natural.NONE;
        boolean swap = oriented && ExifOrientation.swapsAxes(img.orientation());
        double w = swap ? p.height() : p.width(), h = swap ? p.width() : p.height();
        return new Natural(w, h, w / h);
    }

    /** ラスタの画像の向きを直すか（{@code image-orientation: none} でなく、ファイルが向きを持つ）。 */
    private static boolean oriented(SvgSnapshot.Image img, SvgRenderer.Style st) {
        return img != null && img.svg() == null && img.orientation() != ExifOrientation.NORMAL && !"none".equals(st.get("image-orientation"));
    }

    /**
     * 要素のビューポート {@code {x0, y0, x1, y1}}（利用者空間。{@link SvgBounds} の {@code fill-box}・{@code stroke-box}）。幅か高さが 0 以下なら null。
     */
    static double[] box(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, Function<String, SvgSnapshot.Image> images) {
        String url = href(el);
        SvgSnapshot.Image img = url == null || url.startsWith("#") ? null : images.apply(url);
        return viewport(r, el, st, natural(img, oriented(img, st)));
    }

    private static double[] viewport(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, Natural n) {
        double x = SvgShapes.length(SvgShapes.geo(el, st::local, "x"), 0, r.vpW);
        double y = SvgShapes.length(SvgShapes.geo(el, st::local, "y"), 0, r.vpH);
        double w = sizeOrNaN(SvgShapes.geo(el, st::local, "width"), r.vpW);
        double h = sizeOrNaN(SvgShapes.geo(el, st::local, "height"), r.vpH);
        double ratio = n.ratio() > 0 && Double.isFinite(n.ratio()) ? n.ratio() : Double.NaN;
        if (Double.isNaN(w) && Double.isNaN(h)) {
            double[] d = defaultSize(n.w(), n.h(), ratio);
            w = d[0];
            h = d[1];
        } else if (Double.isNaN(w)) {
            w = !Double.isNaN(ratio) ? h * ratio : n.w() > 0 ? n.w() : DEFAULT_W;
        } else if (Double.isNaN(h)) {
            h = !Double.isNaN(ratio) ? w / ratio : n.h() > 0 ? n.h() : DEFAULT_H;
        }
        if (!(w > 0) || !(h > 0)) return null; // 幅か高さが 0 の image は描かない（SVG 2 §12.4）
        return new double[]{x, y, x + w, y + h};
    }

    /** 指定の無い {@code width}・{@code height} の両方を固有の大きさと比から決める（CSS Images 3 §5.2）。 */
    private static double[] defaultSize(double nw, double nh, double ratio) {
        boolean hasW = nw > 0, hasH = nh > 0;
        if (hasW && hasH) return new double[]{nw, nh};
        if (hasW) return new double[]{nw, !Double.isNaN(ratio) ? nw / ratio : DEFAULT_H};
        if (hasH) return new double[]{!Double.isNaN(ratio) ? nh * ratio : DEFAULT_W, nh};
        if (Double.isNaN(ratio)) return new double[]{DEFAULT_W, DEFAULT_H};
        // 比だけ: 既定の大きさに収まる最大（contain）
        return ratio >= DEFAULT_W / DEFAULT_H ? new double[]{DEFAULT_W, DEFAULT_W / ratio} : new double[]{DEFAULT_H * ratio, DEFAULT_H};
    }

    /** {@code auto}・無い値・読めない値は NaN。 */
    private static double sizeOrNaN(String v, double ref) {
        if (v == null || v.trim().equalsIgnoreCase("auto")) return Double.NaN;
        return SvgShapes.length(v, Double.NaN, ref);
    }

    /** 要素 {@code el}（宣言 {@code st}・不透明度 {@code opacity}）を {@code r} の今の描き先に描く。 */
    static void draw(SvgRenderer r, HtmlNode el, SvgRenderer.Style st, double opacity) {
        if (r.clipMode || "hidden".equals(st.get("visibility")) || "collapse".equals(st.get("visibility"))) return; // <clipPath> の中身に image は無い
        String url = href(el);
        if (url == null || url.startsWith("#")) return;
        SvgSnapshot.Image img = r.images.apply(url);
        if (img == null) return; // 読み込み中・読めない
        boolean oriented = oriented(img, st);
        Natural n = natural(img, oriented);
        double[] vp = viewport(r, el, st, n);
        if (vp == null) return;
        double x = vp[0], y = vp[1], w = vp[2] - vp[0], h = vp[3] - vp[1];
        String par = el.getAttribute("preserveaspectratio");
        CanvasRenderingContext2D ctx = r.ctx;
        ctx.save();
        try {
            ctx.clip(new Path2D().rect(x, y, w, h), false);
            ctx.globalAlpha(SvgRenderer.clamp01(opacity));
            if (img.svg() != null) {
                drawSvg(r, img.svg(), n, x, y, w, h, par);
                return;
            }
            Pixmap pixels = oriented ? ExifOrientation.apply(img.pixels(), img.orientation()) : img.pixels();
            double pw = pixels.width(), ph = pixels.height();
            Matrix2D m = Matrix2D.translate(x, y).multiply(SvgSize.viewBoxTransform(null, pw, ph, w, h, par));
            ctx.transform(m.a(), m.b(), m.c(), m.d(), m.e(), m.f());
            ctx.drawImage(pixels, 0, 0, pw, ph);
        } finally {
            ctx.restore();
        }
    }

    /**
     * 画像としての SVG の文書を描く。固有の比があれば比の箱（{@code vbW × vbH}）に描いてから {@code preserveAspectRatio} でビューポートへ写し、
     * 無ければビューポートの大きさの文書として描く。画素の細かさは描き先の変換から決める。
     */
    private static void drawSvg(SvgRenderer r, SvgImage svg, Natural n, double x, double y, double w, double h, String par) {
        CanvasRenderingContext2D ctx = r.ctx;
        double vbW, vbH;
        Matrix2D m;
        if (n.ratio() > 0 && Double.isFinite(n.ratio())) {
            vbW = n.w() > 0 ? n.w() : n.h() > 0 ? n.h() * n.ratio() : w;
            vbH = vbW / n.ratio();
            m = Matrix2D.translate(x, y).multiply(SvgSize.viewBoxTransform(null, vbW, vbH, w, h, par));
        } else {
            vbW = w;
            vbH = h;
            m = Matrix2D.translate(x, y);
        }
        Matrix2D device = ctx.getTransform().multiply(m);
        // 文書は比の箱のまま描く（縦と横で違う倍率で描くと、文書の中の viewBox の meet が余白を作る）。細かさは大きい方の倍率
        double s = Math.max(Math.hypot(device.a(), device.b()), Math.hypot(device.c(), device.d()));
        int pxW = (int) Math.clamp(Math.round(vbW * s), 1, SvgImage.MAX_RASTER);
        int pxH = (int) Math.clamp(Math.round(vbH * s), 1, SvgImage.MAX_RASTER);
        Pixmap pixels = svg.snapshot().render(pxW, pxH, vbW, vbH, 0xFF000000, r.fonts(), r.gradients());
        ctx.transform(m.a(), m.b(), m.c(), m.d(), m.e(), m.f());
        ctx.drawImage(pixels, 0, 0, vbW, vbH);
    }
}
