package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import java.util.Locale;

/** {@code svg} 要素の寸法・{@code viewBox}・{@code preserveAspectRatio}（SVG 1.1 §7.8）。 */
public final class SvgSize {

    private SvgSize() {}

    /**
     * {@code width} / {@code height} 属性（px）。無い・百分率・負なら NaN。0 は寸法 0（要素を描かない。SVG 1.1 §7.7。以前は 0 も「無い」として
     * 300×150 で埋め、{@code <svg height="0">} に {@code <defs>} を置いた文書で 150px の空きが出た。BX-323B ②）。
     */
    public record Size(double width, double height) {}

    /** 要素 {@code svg}（値 {@code st}。単位の基準）の大きさ。 */
    static Size of(HtmlNode svg, SvgStyle st) {
        return new Size(absolute(svg.getAttribute("width"), st), absolute(svg.getAttribute("height"), st));
    }

    private static double absolute(String s, SvgStyle st) {
        if (s == null || CssUnits.isPercentage(s)) return Double.NaN;
        double v = st.length(s, Double.NaN, Double.NaN);
        return v >= 0 ? v : Double.NaN;
    }

    /** {@code [minX, minY, width, height]}。無い・不正（幅か高さが 0 以下）なら null。 */
    public static double[] viewBox(HtmlNode svg) {
        String s = svg.getAttribute("viewbox");
        if (s == null) return null;
        double[] v = SvgRenderer.numbers(s);
        if (v.length != 4 || !(v[2] > 0) || !(v[3] > 0)) return null;
        return v;
    }

    /** {@code viewBox} の幅か高さが 0 で、要素を描かないか（SVG 1.1 §7.7「0 は要素の描画を止める」）。 */
    public static boolean viewBoxDisablesRendering(HtmlNode svg) {
        String s = svg.getAttribute("viewbox");
        if (s == null) return false;
        double[] v = SvgRenderer.numbers(s);
        return v.length == 4 && (v[2] == 0 || v[3] == 0);
    }

    /**
     * 画像としての固有寸法。{@code width} / {@code height} が揃えばそれ、片方だけなら {@code viewBox} の比で補い、
     * 無ければ {@code viewBox} の大きさ。どれも無ければ幅・高さとも NaN。{@code s} は {@link #of} の答え。
     *
     * @return {@code [width, height]}（決められない方は NaN）
     */
    static double[] intrinsic(HtmlNode svg, Size s) {
        double[] vb = viewBox(svg);
        double w = s.width(), h = s.height();
        if (Double.isNaN(w) && Double.isNaN(h)) {
            return vb != null && !hasPercent(svg) ? new double[]{vb[2], vb[3]} : new double[]{Double.NaN, Double.NaN};
        }
        if (vb != null) {
            if (Double.isNaN(w)) w = h * vb[2] / vb[3];
            if (Double.isNaN(h)) h = w * vb[3] / vb[2];
        }
        return new double[]{w, h};
    }

    /**
     * 置換要素としての固有の比（SVG 2 §8.2・CSS Images 3 §4.1）: 絶対の長さの {@code width} と {@code height} が揃えばその比、でなければ
     * {@code viewBox} の比。どちらも無ければ NaN。固有の幅・高さは {@link #of}（無い値は NaN）。
     */
    static double naturalRatio(HtmlNode svg, Size d) {
        if (d.width() > 0 && d.height() > 0) return d.width() / d.height();
        double[] vb = viewBox(svg);
        return vb != null ? vb[2] / vb[3] : Double.NaN;
    }

    /** 縦横比（無ければ NaN）。 */
    static double aspectRatio(HtmlNode svg, Size s) {
        double[] d = intrinsic(svg, s);
        if (!Double.isNaN(d[0]) && !Double.isNaN(d[1]) && d[1] > 0) return d[0] / d[1];
        double[] vb = viewBox(svg);
        return vb != null ? vb[2] / vb[3] : Double.NaN;
    }

    private static boolean hasPercent(HtmlNode svg) {
        String w = svg.getAttribute("width"), h = svg.getAttribute("height");
        return w != null && CssUnits.isPercentage(w) || h != null && CssUnits.isPercentage(h);
    }

    public static boolean isSlice(String preserveAspectRatio) {
        return preserveAspectRatio != null && preserveAspectRatio.toLowerCase(Locale.ROOT).contains("slice");
    }

    /** viewBox の座標を、{@code w × h} の領域へ写す変換（{@code preserveAspectRatio} 対応）。 */
    public static Matrix2D viewBoxTransform(double[] vb, double vbW, double vbH, double w, double h, String par) {
        double minX = vb != null ? vb[0] : 0, minY = vb != null ? vb[1] : 0;
        double sx = w / vbW, sy = h / vbH;
        String p = par == null ? "xmidymid" : par.trim().toLowerCase(Locale.ROOT);
        if (p.startsWith("defer")) p = p.substring(5).trim();
        if (p.startsWith("none")) {
            return Matrix2D.scale(sx, sy).multiply(Matrix2D.translate(-minX, -minY));
        }
        boolean slice = p.contains("slice");
        double s = slice ? Math.max(sx, sy) : Math.min(sx, sy);
        double extraX = w - vbW * s, extraY = h - vbH * s;
        double ax = p.contains("xmin") ? 0 : p.contains("xmax") ? 1 : 0.5;
        double ay = p.contains("ymin") ? 0 : p.contains("ymax") ? 1 : 0.5;
        return Matrix2D.translate(extraX * ax, extraY * ay).multiply(Matrix2D.scale(s, s))
                .multiply(Matrix2D.translate(-minX, -minY));
    }
}
