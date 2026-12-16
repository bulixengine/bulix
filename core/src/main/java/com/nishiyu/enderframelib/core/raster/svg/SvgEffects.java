package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.css.ClipPath;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Path2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.raster.canvas.CanvasRenderingContext2D;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

/**
 * SVG の要素に掛けた {@code clip-path} と {@code mask}（CSS Masking 1 §5〜§7。M9-3B ②。{@link SvgRenderer} の委譲）。
 *
 * <p>基本図形（{@code inset()}・{@code circle()}・{@code ellipse()}・{@code polygon()}・{@code path()}・{@code shape()}）は要素の利用者空間の
 * パスにして描画の切り抜きを狭める。参照の箱は §5.1 の SVG の対応（{@code content-box}・{@code padding-box}・{@code fill-box} は
 * {@code fill-box}、{@code view-box} は最も近いビューポート、ほか〔既定の {@code border-box} を含む〕は {@code stroke-box}。{@link SvgBounds}）。</p>
 *
 * <p>参照の {@code url(#id)}（{@code <clipPath>}・{@code <mask>}）は、要素を層に描き、参照の覆いを画素ごとに掛けてから下へ重ねる
 * （{@link #apply}）。{@code <clipPath>} の覆いは子を白で塗った画素（子ごとの {@code transform}・{@code clip-rule}・子の {@code clip-path}・
 * {@code <use>}・文字。{@code <clipPath>} 自身の {@code clip-path} は参照する要素の座標で重ねて掛ける。§6.1）。{@code <mask>} の覆いは領域の中に
 * 中身を描いた画素の明るさ × 不透明度（{@code mask-type: alpha} なら不透明度。§7.2）。{@code mask-image} の層は {@code #id} の {@code <mask>} だけを
 * 足し合わせ（{@code add}）、文書の外の画像の層は届かない画像（透明な黒）として何も足さない（制約）。参照が輪になれば（{@code <clipPath>} の
 * 子が自分を指すなど）、輪を閉じる参照を無いものとして扱う（Chrome の輪の切り方。WPT {@code clip-path-recursion-002}）。{@code objectBoundingBox}
 * の中身の長さの割合は実際のビューポートに対して解く（WPT {@code clip-path-objectboundingbox-002}）。以前は {@code url(#id)} の {@code <clipPath>} の子の形を 1 つのパスにまとめて切るだけで、
 * 基本図形・入れ子の {@code clip-path}・CSS の {@code transform}・{@code mask} を読まなかった（WPT の {@code clip-path-svg-content}・
 * {@code clip-path-shape-svg-*}・{@code mask-image-3h}）。</p>
 */
final class SvgEffects {

    /** 層に掛ける覆い（無いものは null）。 */
    record Layers(Pixmap clip, Pixmap mask) {}

    private final SvgRenderer r;
    /** 覆いを描いている途中の {@code <clipPath>}・{@code <mask>}（輪の検出）。 */
    private final Set<HtmlNode> active = Collections.newSetFromMap(new IdentityHashMap<>());

    SvgEffects(SvgRenderer r) {
        this.r = r;
    }

    /**
     * 要素 {@code el}（宣言の値 {@code st}。利用者空間は {@code r.ctx} の今の変換）の {@code clipValue}・{@code maskValue} を当てる。基本図形は
     * その場で {@code r.ctx} を切る。参照の覆いがあれば返し（要素を層に描いて {@link #apply} で掛ける）、無ければ null。
     * {@code ownBox} は参照の箱の上書き（根の {@code svg} の CSS の箱）。null なら {@link SvgBounds}。
     */
    Layers begin(HtmlNode el, SvgRenderer.Style st, double[] ownBox, String clipValue, String maskValue, int depth) {
        Matrix2D user = r.ctx.getTransform();
        Pixmap clip = null, mask = null;
        ClipPath cp = ClipPath.parse(clipValue);
        if (!ClipPath.isNone(cp)) {
            if (cp.reference() != null) {
                HtmlNode target = r.ids.get(cp.reference());
                if (target != null && target.tag.equals("clippath")) clip = clipCoverage(target, el, st, ownBox, user, depth);
            } else if (cp.shape() != null) {
                Path2D p = shapePath(cp, el, st, ownBox);
                if (p != null) r.ctx.clip(p, cp.evenOdd());
            }
        }
        if (!r.clipMode && maskValue != null) mask = maskCoverage(maskValue, el, st, ownBox, user, depth);
        return clip == null && mask == null ? null : new Layers(clip, mask);
    }

    /** 覆いを層の画素へ掛ける（事前乗算の画素の全成分に覆いの不透明度を掛ける）。 */
    static void apply(CanvasRenderingContext2D layer, Layers l) {
        if (l.clip() != null) multiply(layer.bitmap(), l.clip());
        if (l.mask() != null) multiply(layer.bitmap(), l.mask());
    }

    // ------------------------------------------------------------------ clip-path

    /**
     * {@code <clipPath>} の覆い（参照する要素の利用者空間 {@code user}）。子を白で塗り、{@code <clipPath>} 自身の {@code clip-path} を重ねる。
     * 参照が輪を閉じるなら null（切らない）。
     */
    private Pixmap clipCoverage(HtmlNode cp, HtmlNode el, SvgRenderer.Style st, double[] ownBox, Matrix2D user, int depth) {
        if (!active.add(cp)) return null;
        try {
            CanvasRenderingContext2D m = r.newCanvas();
            SvgRenderer.Style cpSt = r.styleFor(cp, SvgRenderer.rootStyle(0xFF000000));
            Matrix2D t = user;
            boolean bbox = "objectboundingbox".equals(lower(cp.getAttribute("clippathunits")));
            if (bbox) {
                double[] b = ownBox != null ? ownBox : SvgBounds.of(r, el, st, false);
                if (b == null || !(b[2] > b[0]) || !(b[3] > b[1])) return m.bitmap(); // 大きさの無い箱の objectBoundingBox は全てを切る
                t = t.multiply(Matrix2D.translate(b[0], b[1])).multiply(Matrix2D.scale(b[2] - b[0], b[3] - b[1]));
            }
            Matrix2D own = r.transformOf(cp, cpSt);
            if (own != null) t = t.multiply(own);
            r.paintInto(m, t, true, r.vpW, r.vpH, () -> r.renderChildren(cp, cpSt, depth));
            ClipPath outer = ClipPath.parse(cpSt.local("clip-path"));
            if (!ClipPath.isNone(outer)) {
                Pixmap o = null;
                if (outer.reference() != null) {
                    HtmlNode next = r.ids.get(outer.reference());
                    if (next != null && next.tag.equals("clippath")) o = clipCoverage(next, el, st, ownBox, user, depth + 1);
                } else if (outer.shape() != null) {
                    Path2D p = shapePath(outer, el, st, ownBox);
                    if (p != null) o = fill(p, outer.evenOdd(), user);
                }
                if (o != null) multiply(m.bitmap(), o);
            }
            return m.bitmap();
        } finally {
            active.remove(cp);
        }
    }

    /** 基本図形を参照の箱で解いたパス（要素の利用者空間）。箱が無い・解けない値（負の半径・読めないパス）は null。 */
    private Path2D shapePath(ClipPath v, HtmlNode el, SvgRenderer.Style st, double[] ownBox) {
        double[] b = switch (v.box()) {
            case VIEW -> new double[]{0, 0, r.vpW, r.vpH};
            case FILL, CONTENT, PADDING -> ownBox != null ? ownBox : SvgBounds.of(r, el, st, false);
            default -> ownBox != null ? ownBox : SvgBounds.of(r, el, st, true);
        };
        if (b == null) return null;
        float x = (float) b[0], y = (float) b[1], w = (float) (b[2] - b[0]), h = (float) (b[3] - b[1]);
        float vw = (float) r.vpW, vh = (float) r.vpH, f = (float) r.fontSize(st), rf = 16f;
        Path2D p = new Path2D();
        switch (v.shape()) {
            case INSET -> {
                float[] d = v.inset(x, y, w, h, vw, vh, f, rf);
                insetPath(p, d);
            }
            case CIRCLE -> {
                float[] d = v.circle(x, y, w, h, vw, vh, f, rf);
                if (d == null) return null;
                p.ellipse(d[0], d[1], d[2], d[2], 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case ELLIPSE -> {
                float[] d = v.ellipse(x, y, w, h, vw, vh, f, rf);
                if (d == null) return null;
                p.ellipse(d[0], d[1], d[2], d[3], 0, 0, Math.PI * 2, false);
                p.closePath();
            }
            case POLYGON -> {
                float[] d = v.polygon(x, y, w, h, vw, vh, f, rf);
                p.moveTo(d[0], d[1]);
                for (int i = 2; i + 1 < d.length; i += 2) p.lineTo(d[i], d[i + 1]);
                p.closePath();
            }
            case PATH -> {
                if (v.pathEdges() == null) return null;
                edgesPath(p, v.pathEdges(), x, y);
            }
            case SHAPE -> edgesPath(p, v.shapeEdges(x, y, w, h, vw, vh, f, rf), 0, 0);
        }
        return p;
    }

    /** {@code inset()} の {@code {x0, y0, x1, y1, rx×4, ry×4}}（左上・右上・右下・左下）を楕円の角の矩形にする（角は辺の半分まで）。 */
    private static void insetPath(Path2D p, float[] d) {
        double x0 = d[0], y0 = d[1], x1 = d[2], y1 = d[3];
        double hw = (x1 - x0) / 2, hh = (y1 - y0) / 2;
        double[] rx = new double[4], ry = new double[4];
        for (int i = 0; i < 4; i++) {
            rx[i] = Math.max(0, Math.min(d[4 + i], hw));
            ry[i] = Math.max(0, Math.min(d[8 + i], hh));
        }
        double h = Math.PI / 2;
        p.moveTo(x0 + rx[0], y0);
        p.lineTo(x1 - rx[1], y0);
        corner(p, x1 - rx[1], y0 + ry[1], rx[1], ry[1], -h, x1, y0);
        p.lineTo(x1, y1 - ry[2]);
        corner(p, x1 - rx[2], y1 - ry[2], rx[2], ry[2], 0, x1, y1);
        p.lineTo(x0 + rx[3], y1);
        corner(p, x0 + rx[3], y1 - ry[3], rx[3], ry[3], h, x0, y1);
        p.lineTo(x0, y0 + ry[0]);
        corner(p, x0 + rx[0], y0 + ry[0], rx[0], ry[0], Math.PI, x0, y0);
        p.closePath();
    }

    /** 四分の楕円弧（半径が 0 なら角の点へ直線）。 */
    private static void corner(Path2D p, double cx, double cy, double rx, double ry, double start, double px, double py) {
        if (rx > 0 && ry > 0) p.ellipse(cx, cy, rx, ry, 0, start, start + Math.PI / 2, false);
        else p.lineTo(px, py);
    }

    /** 辺の列 {@code [ax, ay, bx, by, ...]} を、始点が前の辺の終点と違うところで部分パスに分けて閉じる。 */
    private static void edgesPath(Path2D p, float[] e, float ox, float oy) {
        float lx = Float.NaN, ly = Float.NaN;
        for (int i = 0; i + 3 < e.length; i += 4) {
            if (e[i] != lx || e[i + 1] != ly) {
                if (i > 0) p.closePath();
                p.moveTo(e[i] + ox, e[i + 1] + oy);
            }
            p.lineTo(e[i + 2] + ox, e[i + 3] + oy);
            lx = e[i + 2];
            ly = e[i + 3];
        }
        if (e.length >= 4) p.closePath();
    }

    /** パスを白で塗った覆い。 */
    private Pixmap fill(Path2D p, boolean evenOdd, Matrix2D user) {
        CanvasRenderingContext2D c = r.newCanvas();
        c.setTransform(user);
        c.fillStyle(com.nishiyu.enderframelib.core.raster.Paint.solid(0xFFFFFFFF));
        c.fill(p, evenOdd);
        return c.bitmap();
    }

    // ------------------------------------------------------------------ mask

    /**
     * {@code mask}（{@code mask-image}）の値の {@code #id} の {@code <mask>} の層を足し合わせた覆い。{@code <mask>} の層が 1 つも無ければ null
     * （マスクしない）。輪を閉じる参照の層は足さない。
     */
    private Pixmap maskCoverage(String value, HtmlNode el, SvgRenderer.Style st, double[] ownBox, Matrix2D user, int depth) {
        Pixmap sum = null;
        for (String layer : value.split(",")) {
            String id = localUrl(layer);
            HtmlNode mk = id == null ? null : r.ids.get(id);
            if (mk == null || !mk.tag.equals("mask")) continue;
            Pixmap one = mask(mk, el, st, ownBox, user, depth);
            if (one == null) continue;
            if (sum == null) {
                sum = one;
            } else {
                int[] a = sum.pixels(), b = one.pixels();
                for (int i = 0; i < a.length; i++) { // add: 不透明度 a + b(1 - a)
                    int v = (a[i] >>> 24) + Pixmap.div255((b[i] >>> 24) * (255 - (a[i] >>> 24)));
                    a[i] = v << 24 | v << 16 | v << 8 | v;
                }
            }
        }
        return sum;
    }

    /** {@code <mask>} 1 つの覆い（領域の外は 0）。参照が輪を閉じるなら null。 */
    private Pixmap mask(HtmlNode mk, HtmlNode el, SvgRenderer.Style st, double[] ownBox, Matrix2D user, int depth) {
        if (!active.add(mk)) return null;
        try {
            CanvasRenderingContext2D m = r.newCanvas();
            SvgRenderer.Style mSt = r.styleFor(mk, SvgRenderer.rootStyle(0xFF000000));
            boolean userUnits = "userspaceonuse".equals(lower(mk.getAttribute("maskunits")));
            boolean bboxContent = "objectboundingbox".equals(lower(mk.getAttribute("maskcontentunits")));
            double[] b = !userUnits || bboxContent ? (ownBox != null ? ownBox : SvgBounds.of(r, el, st, false)) : null;
            if ((!userUnits || bboxContent) && (b == null || !(b[2] > b[0]) || !(b[3] > b[1]))) return m.bitmap();
            double x, y, w, h;
            if (userUnits) {
                x = SvgSize.length(mk.getAttribute("x"), -0.1 * r.vpW, r.vpW, 16);
                y = SvgSize.length(mk.getAttribute("y"), -0.1 * r.vpH, r.vpH, 16);
                w = SvgSize.length(mk.getAttribute("width"), 1.2 * r.vpW, r.vpW, 16);
                h = SvgSize.length(mk.getAttribute("height"), 1.2 * r.vpH, r.vpH, 16);
            } else {
                double bw = b[2] - b[0], bh = b[3] - b[1];
                x = b[0] + SvgSize.length(mk.getAttribute("x"), -0.1, 1, 16) * bw;
                y = b[1] + SvgSize.length(mk.getAttribute("y"), -0.1, 1, 16) * bh;
                w = SvgSize.length(mk.getAttribute("width"), 1.2, 1, 16) * bw;
                h = SvgSize.length(mk.getAttribute("height"), 1.2, 1, 16) * bh;
            }
            if (!(w > 0) || !(h > 0)) return m.bitmap(); // 領域が空なら何も通さない
            m.setTransform(user);
            m.clip(new Path2D().rect(x, y, w, h), false);
            Matrix2D t = bboxContent ? user.multiply(Matrix2D.translate(b[0], b[1])).multiply(Matrix2D.scale(b[2] - b[0], b[3] - b[1])) : user;
            r.paintInto(m, t, false, r.vpW, r.vpH, () -> r.renderChildren(mk, mSt, depth));
            Pixmap p = m.bitmap();
            toMaskAlpha(p, !"alpha".equals(lower(mSt.local("mask-type"))));
            return p;
        } finally {
            active.remove(mk);
        }
    }

    /**
     * 描いたマスクの画素を、マスクの値を不透明度に持つ白にする（{@code luminance} なら明るさ × 不透明度〔事前乗算の値の明るさ〕、でなければ不透明度）。
     * 文書の要素の {@code mask-image: url(#id)}（{@link SvgReference#renderMask}）と同じ式。
     */
    static void toMaskAlpha(Pixmap p, boolean luminance) {
        int[] px = p.pixels();
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = luminance
                    ? (int) Math.round(0.2126 * ((c >>> 16) & 0xFF) + 0.7152 * ((c >>> 8) & 0xFF) + 0.0722 * (c & 0xFF))
                    : c >>> 24;
            a = Math.min(255, a);
            px[i] = (a << 24) | (a << 16) | (a << 8) | a;
        }
        p.markChanged();
    }

    /** {@code url(#id)}（前後の空白・引用符を許す。後ろに語が続いてもよい）の id。文書の中の参照でなければ null。 */
    private static String localUrl(String layer) {
        String v = layer.trim();
        if (!v.regionMatches(true, 0, "url(", 0, 4)) return null;
        int close = v.indexOf(')');
        if (close < 0) return null;
        String ref = v.substring(4, close).trim().replace("\"", "").replace("'", "");
        return ref.startsWith("#") && ref.length() > 1 ? ref.substring(1) : null;
    }

    /** 事前乗算の画素 {@code dst} の全成分に、同じ大きさの {@code cover} の不透明度を掛ける。 */
    private static void multiply(Pixmap dst, Pixmap cover) {
        int[] d = dst.pixels(), c = cover.pixels();
        for (int i = 0, n = Math.min(d.length, c.length); i < n; i++) {
            int k = c[i] >>> 24;
            if (k == 255) continue;
            int pm = d[i];
            d[i] = k == 0 || pm == 0 ? 0 : (Pixmap.div255((pm >>> 24) * k) << 24) | (Pixmap.div255(((pm >> 16) & 0xFF) * k) << 16)
                    | (Pixmap.div255(((pm >> 8) & 0xFF) * k) << 8) | Pixmap.div255((pm & 0xFF) * k);
        }
        dst.markChanged();
    }

    private static String lower(String s) {
        return s == null ? null : s.trim().toLowerCase(Locale.ROOT);
    }
}
