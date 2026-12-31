package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.stylesheet.SheetAssembly;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l1_base.resource_access.DataUri;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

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
        StyleSheet sheet = sheetOf(svg);
        SvgSnapshot snapshot = SvgSnapshot.ofImage(svg, sheet);
        SvgSize.Size declared = snapshot.size();
        double[] d = SvgSize.intrinsic(svg, declared);
        double w = d[0], h = d[1];
        double ratio = SvgSize.aspectRatio(svg, declared);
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
        image.naturalWidth = declared.width();
        image.naturalHeight = declared.height();
        image.naturalRatio = snapshot.naturalRatio(); // 幅と高さが揃えばその比、でなければ viewBox の比（SVG 2 §8.2 の固有の比）
        image.sheet = sheet;
        image.snapshot = snapshot;
        return image;
    }

    /** 画像の中の {@code <style>} を 1 枚ずつ解析して重ねたシート（無ければ null。画像の文書は外の CSS を読まない）。 */
    private static StyleSheet sheetOf(HtmlNode svg) {
        List<HtmlNode> styles = new ArrayList<>(0);
        collectStyles(svg, styles, 0);
        if (styles.isEmpty()) return null;
        SheetAssembly out = SheetAssembly.inline(800);
        for (int i = 0; i < styles.size(); i++) {
            HtmlNode style = styles.get(i);
            out.author(style.getTextContent(), style.getAttribute("media"), i);
        }
        return out.build();
    }

    private static void collectStyles(HtmlNode n, List<HtmlNode> styles, int depth) {
        if (depth > 64) return;
        for (HtmlNode c : n.children()) {
            if (c.nodeType != io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT) continue;
            if ("style".equals(c.tag)) styles.add(c);
            else collectStyles(c, styles, depth + 1);
        }
    }

    /** SVG 自身の {@code <style>} の規則。無ければ null。 */
    private StyleSheet sheet;

    public StyleSheet sheet() {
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
     * 呼ばれるので、URL を写さず調べる（以前は {@code data:} の本文ごと小文字に写し、70 KB の画像で 1 回 0.2 ms。BX-313K の重さ「中」の不具合）。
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
        byte[] bytes = DataUri.decode(uri, MAX_BYTES); // 復号の前に長さで断る（BX-263 ⑤）
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String stripProlog(String t) {
        String s = t.startsWith("﻿") ? t.substring(1) : t;
        return s.replaceFirst("^\\s*<\\?xml[^>]*\\?>", "");
    }

    private static HtmlNode findSvg(HtmlNode n) {
        if (n.nodeType == NodeType.ELEMENT && n.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SVG)) return n;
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
     * 層の大きさはこれで決める（{@link #width}・{@link #height} は寸法の無い SVG に 300×150 を当てた置換要素の大きさ。BX-323B ②）。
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

    /**
     * 画像の文書の根の背景の色（{@code background-color}・{@code background} の色だけの値）で画像の全体を塗る: 根の要素の背景は、CSS の文書と同じく
     * キャンバスを塗る（CSS Backgrounds 3 §2.11.1。BX-345 ㉓。以前は読まず、{@code <svg style="background: red">} の画像が透明だった。WPT css-pseudo の
     * marker-content-012・css-lists の list-style-image-gradients）。
     */
    static void paintCanvas(io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D ctx, SvgStyle root, int w, int h) {
        for (String name : new String[]{"background", "background-color"}) {
            String v = root.local(name);
            if (v == null || !io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser.isColor(v)) continue;
            ctx.fillStyle(v.equalsIgnoreCase("currentcolor") ? root.get("color") : v);
            ctx.fillRect(0, 0, w, h);
            return;
        }
    }

    /** {@code pxW × pxH}（一辺は {@link #MAX_RASTER} まで）に描く。 */
    public Pixmap rasterize(int pxW, int pxH, int currentColor, FontResolver fonts, GradientPainter gradients) {
        return snapshot.render(Math.min(MAX_RASTER, pxW), Math.min(MAX_RASTER, pxH), currentColor, fonts, gradients);
    }
}
