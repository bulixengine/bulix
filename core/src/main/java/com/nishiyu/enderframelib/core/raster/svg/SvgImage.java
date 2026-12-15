package com.nishiyu.enderframelib.core.raster.svg;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.dom.parser.HtmlParser;
import com.nishiyu.enderframelib.core.net.DataUri;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.nio.charset.StandardCharsets;

/**
 * 画像としての SVG（{@code <img src="*.svg">}・{@code background-image: url(*.svg)}）。
 * ファイルの文字列を HTML パーサで木にし、{@link SvgRenderer} で描く。
 */
public final class SvgImage {

    /** デコードしてよい SVG ファイルの最大バイト数。 */
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    /** ラスタライズの一辺の上限（px）。巨大な指定でメモリを使い切らない。 */
    public static final int MAX_RASTER = 2048;

    private final HtmlNode root;
    private final double width;
    private final double height;

    /** 画像としての固有の幅・高さ（{@code width}・{@code height} の絶対の長さ）と比（幅と高さ、無ければ {@code viewBox}）。無い値は NaN。 */
    private double naturalWidth = Double.NaN, naturalHeight = Double.NaN, naturalRatio = Double.NaN;

    private SvgImage(HtmlNode root, double width, double height) {
        this.root = root;
        this.width = width;
        this.height = height;
    }

    /** 文書の最初の {@code svg} 要素を取る。無ければ null。 */
    public static SvgImage parse(String text) {
        if (text == null || text.length() > MAX_BYTES) return null;
        HtmlNode tree = HtmlParser.parse(stripProlog(text));
        HtmlNode svg = findSvg(tree);
        if (svg == null) return null;
        double[] d = SvgSize.intrinsic(svg);
        double w = d[0], h = d[1];
        double ratio = SvgSize.aspectRatio(svg);
        // 寸法が無い SVG は 300×150（比があれば幅 300 で比に合わせる）
        if (Double.isNaN(w) && Double.isNaN(h)) {
            w = 300;
            h = Double.isNaN(ratio) ? 150 : 300 / ratio;
        } else if (Double.isNaN(w)) {
            w = Double.isNaN(ratio) ? 300 : h * ratio;
        } else if (Double.isNaN(h)) {
            h = Double.isNaN(ratio) ? 150 : w / ratio;
        }
        SvgImage image = new SvgImage(svg, w, h);
        SvgSize.Size declared = SvgSize.of(svg);
        double[] vb = SvgSize.viewBox(svg);
        image.naturalWidth = declared.width();
        image.naturalHeight = declared.height();
        // 比は幅と高さが揃えばその比、でなければ viewBox の比（SVG 2 §8.2 の固有の比）
        image.naturalRatio = declared.width() > 0 && declared.height() > 0 ? declared.width() / declared.height()
                : vb != null ? vb[2] / vb[3] : Double.NaN;
        StringBuilder css = new StringBuilder();
        collectStyles(svg, css, 0);
        if (css.length() > 0) image.sheet = com.nishiyu.enderframelib.core.css.CssParser.parse(css.toString(), 800);
        image.snapshot = SvgSnapshot.ofImage(svg, image.sheet);
        return image;
    }

    private static void collectStyles(HtmlNode n, StringBuilder css, int depth) {
        if (depth > 64) return;
        for (HtmlNode c : n.children()) {
            if (c.nodeType != com.nishiyu.enderframelib.core.dom.node.NodeType.ELEMENT) continue;
            if ("style".equals(c.tag)) css.append(c.getTextContent()).append('\n');
            else collectStyles(c, css, depth + 1);
        }
    }

    /** SVG 自身の {@code <style>} の規則。無ければ null。 */
    private com.nishiyu.enderframelib.core.css.StyleSheet sheet;

    public com.nishiyu.enderframelib.core.css.StyleSheet sheet() {
        return sheet;
    }

    /** 描く写し（木と規則の宣言と署名。{@link #parse} で 1 回だけ作る）。 */
    private SvgSnapshot snapshot;

    public SvgSnapshot snapshot() {
        return snapshot;
    }

    /** {@code data:image/svg+xml[;base64],...} の中身。SVG でない・読めないなら null。 */
    public static SvgImage fromDataUri(String uri) {
        String text = decodeDataUri(uri);
        return text == null ? null : parse(text);
    }

    private static final java.util.Map<String, SvgImage> DATA_CACHE = new java.util.LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, SvgImage> eldest) {
            return size() > 64;
        }
    };

    /** {@link #fromDataUri} の結果を使い回す（レイアウトと描画が毎回解析し直さないため）。読めない URI は null。 */
    public static SvgImage cachedFromDataUri(String uri) {
        synchronized (DATA_CACHE) {
            SvgImage hit = DATA_CACHE.get(uri);
            if (hit != null) return hit;
        }
        SvgImage parsed = fromDataUri(uri);
        if (parsed != null) {
            synchronized (DATA_CACHE) {
                DATA_CACHE.put(uri, parsed);
            }
        }
        return parsed;
    }

    public static boolean isSvgDataUri(String src) {
        return src != null && src.regionMatches(true, 0, "data:image/svg+xml", 0, 18);
    }

    /**
     * URL かパスが SVG らしいか（拡張子か data URI）。{@code data:} は種類だけで決まる（本文は拡張子を持たない）。描くたびに画像を引くときに
     * 呼ばれるので、URL を写さず調べる（以前は {@code data:} の本文ごと小文字に写し、70 KB の画像で 1 回 0.2 ms。M9-2K P2）。
     */
    public static boolean looksLikeSvg(String src) {
        if (src == null) return false;
        if (isSvgDataUri(src)) return true;
        if (DataUri.is(src)) return false;
        int end = src.indexOf('?');
        if (end < 0) end = src.length();
        int first = src.indexOf('#');
        if (first >= 0 && first < end) end = first;
        return end >= 4 && src.regionMatches(true, end - 4, ".svg", 0, 4);
    }

    static String decodeDataUri(String uri) {
        if (!isSvgDataUri(uri)) return null;
        byte[] bytes = DataUri.decode(uri, MAX_BYTES); // 復号の前に長さで断る（M6g ⑤）
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String stripProlog(String t) {
        String s = t.startsWith("﻿") ? t.substring(1) : t;
        return s.replaceFirst("^\\s*<\\?xml[^>]*\\?>", "");
    }

    private static HtmlNode findSvg(HtmlNode n) {
        if (n.nodeType == NodeType.ELEMENT && n.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.SVG)) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode f = findSvg(c);
            if (f != null) return f;
        }
        return null;
    }

    public HtmlNode root() {
        return root;
    }

    /** 固有の幅（px）。 */
    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    /**
     * CSS の固有の大きさ（CSS Images 3 §5.1）: {@code width}・{@code height} の絶対の長さと {@code viewBox} の比だけ（無い値は NaN）。背景・マスクの
     * 層の大きさはこれで決める（{@link #width}・{@link #height} は寸法の無い SVG に 300×150 を当てた置換要素の大きさ。M9-3B ②）。
     */
    public double naturalWidth() {
        return naturalWidth;
    }

    public double naturalHeight() {
        return naturalHeight;
    }

    public double naturalRatio() {
        return naturalRatio;
    }

    /** {@code pxW × pxH}（一辺は {@link #MAX_RASTER} まで）に描く。 */
    public Pixmap rasterize(int pxW, int pxH, int currentColor, FontResolver fonts) {
        return snapshot.render(Math.min(MAX_RASTER, pxW), Math.min(MAX_RASTER, pxH), currentColor, fonts);
    }
}
