package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;
import com.nishiyu.enderframelib.core.replaced.ReplacedElements;
import com.nishiyu.enderframelib.core.media.ImageChoice;
import com.nishiyu.enderframelib.core.css.SourceSizes;
import com.nishiyu.enderframelib.core.raster.svg.SvgSize;

import java.util.ArrayList;
import java.util.List;

/**
 * 置換要素・部品の大きさを決める入力の写し（Engine v3 M2b-1）。不変の値で、{@link BoxNode#replaced} に載る。
 *
 * <p>置換要素の内在の大きさは属性（{@code canvas} の {@code width}・{@code img} の {@code src} / {@code srcset}・{@code input} の
 * {@code type} / {@code size}・{@code svg} の {@code viewBox}）や子（{@code select} の選択肢の文字）で決まり、スタイルには現れない。
 * レイアウトが生きた DOM を読むと、属性だけが変わったときに {@code BoxNode} が前回と同じ参照のままで、キャッシュが古い大きさを返す。
 * そこで入力側（{@link BoxTreeCompiler}）がコンパイルのときに写しを作り、値が前回と同じなら前回の参照を使う（入力は不変・
 * 参照の同一性で照合。計画書 §2.1）。レイアウト（{@code ReplacedFlow}）はこの写しだけを読む。</p>
 *
 * @param tag      要素名
 * @param kind     部品・置換要素の種類（要素名と {@code input} の {@code type} から {@link #of} が 1 回決める。レイアウトは名前の文字列を読まない）
 * @param size     {@code input}・{@code select} の {@code size} 属性（無ければ -1。{@code multiple} の select は既定の表示の行数 4。HTML §4.10.7）
 * @param width    {@code canvas} / {@code svg} / {@code img} の固有の幅（CSS px。分からなければ NaN）
 * @param height   固有の高さ（分からなければ NaN）
 * @param ratio    固有の縦横比（幅 / 高さ。持たなければ NaN: 大きさも {@code viewBox} も無い {@code svg} は既定の 300 x 150 でも比を持たない。
 *                 CSS Images 3 §4.1）
 * @param pending  大きさを外部の解決に待つ画像（リモート・SVG のファイル）か
 * @param labels   {@code select} の選択肢の文字（他は空）
 */
public record ReplacedInput(String tag, Kind kind, int size, float width, float height, float ratio, boolean pending, List<String> labels) {

    /**
     * 値・選択肢の文字を 1 行で描く部品か（文字の入力欄・ボタンの入力・行の並びでない {@code select}。チェック類・range・色の入力・ゲージ・画像類は描かない）。
     * レイアウトはこの部品の断片に文字のベースラインを記録する（M8-8 ⑤）。
     */
    public boolean drawsTextLine() {
        return switch (kind) {
            case SELECT -> size <= 1; // 行の並び（listbox）はスクロールコンテナで、文字のベースラインを持たない（Chrome と同じ）
            case FIELD -> true;
            default -> false;
        };
    }

    /**
     * 部品・置換要素の種類。{@code input} の {@code type} は ASCII の大文字小文字を区別しない列挙の属性（HTML §2.3.3）で、読み違えた値は
     * 文字の入力欄（{@link #FIELD}）。
     */
    public enum Kind {
        /** {@code video}・{@code iframe}（読み込み前の既定の大きさ）。 */
        MEDIA,
        /** {@code img}・{@code canvas}・{@code svg}。 */
        IMAGE,
        SELECT,
        /** {@code progress}・{@code meter}。 */
        GAUGE,
        /** チェックボックス・ラジオボタン。 */
        CHECK,
        RANGE,
        COLOR,
        /** 他の {@code input}（文字・ボタンの入力欄）。 */
        FIELD,
        /** ホストの要素ほか。 */
        OTHER;

        static Kind of(String tag, String type) {
            if (ElementTraits.isEmbeddedMedia(tag)) return MEDIA;
            if (ElementTraits.isBuiltinReplacedImage(tag)) return IMAGE;
            if (ElementTraits.isSelect(tag)) return SELECT;
            if (ElementTraits.isGauge(tag)) return GAUGE;
            if (!ElementTraits.isInputTag(tag)) return OTHER;
            return switch (type.toLowerCase(java.util.Locale.ROOT)) {
                case "checkbox", "radio" -> CHECK;
                case "range" -> RANGE;
                case "color" -> COLOR;
                default -> FIELD;
            };
        }
    }

    /** {@link #of} の写しがビューポートの大きさに依るか（{@code img} の {@code srcset} は {@code sizes} と候補をビューポートで選ぶ）。 */
    static boolean dependsOnViewport(HtmlNode n) {
        if (n == null || n.nodeType != NodeType.ELEMENT || !ElementTraits.isImage(n.tag)) return false;
        String srcset = n.getAttribute("srcset");
        return srcset != null && !srcset.isBlank();
    }

    /**
     * 置換要素なら写しを作る（{@code button} は中身を持つので作らない）。そうでなければ null。{@code imageSizes} は画像の固有の画素数
     * {@code [w, h]} を答える口（ビューの画像の読み方とホストの解決。M3f-8。null なら引かない）で、{@code img} の大きさに候補の密度で割って使う。
     */
    static ReplacedInput of(HtmlNode n, float viewportW, float viewportH, java.util.function.Function<String, int[]> imageSizes) {
        if (n.nodeType != NodeType.ELEMENT) return null;
        String tag = n.tag;
        if (ElementTraits.isButton(tag) || !(ReplacedElements.isReplacedTag(tag) || ElementTraits.isEmbeddedMedia(tag))) return null;
        String type = n.getAttributeOr("type", "text");
        int size = -1;
        String sz = n.getAttribute("size");
        if (sz != null) {
            try {
                size = Integer.parseInt(sz.trim());
            } catch (NumberFormatException ignored) {
                // 既定の幅
            }
        }
        if (size < 0 && ElementTraits.isSelect(tag) && n.hasAttribute("multiple")) size = 4;
        float w = Float.NaN, h = Float.NaN, ratio = Float.NaN;
        boolean pending = false;
        if (ElementTraits.isCanvas(tag) || ElementTraits.isEmbeddedMedia(tag)) { // 既定の物体の大きさ 300 x 150（CSS Images 3 §4.1）
            w = attr(n, "width", 300);
            h = attr(n, "height", 150);
        } else if (ElementTraits.isSvg(tag)) {
            double[] d = SvgSize.intrinsic(n);
            w = (float) Math.max(1, Math.round(Double.isNaN(d[0]) ? 300 : d[0]));
            h = (float) Math.max(1, Math.round(Double.isNaN(d[1]) ? 150 : d[1]));
            ratio = (float) SvgSize.aspectRatio(n);
        } else if (ElementTraits.isImage(tag)) {
            ImageChoice sel = SourceSizes.forImg(n.getAttribute("src"), n.getAttribute("srcset"), n.getAttribute("sizes"), viewportW, viewportH, 1f);
            String src = sel != null ? sel.url() : n.getAttributeOr("src", "");
            double density = sel != null ? sel.density() : 1;
            if (com.nishiyu.enderframelib.core.raster.svg.SvgImage.isSvgDataUri(src)) {
                var svg = com.nishiyu.enderframelib.core.raster.svg.SvgImage.cachedFromDataUri(src);
                if (svg != null) {
                    w = (float) Math.max(1, Math.round(Math.round(svg.width()) / density));
                    h = (float) Math.max(1, Math.round(Math.round(svg.height()) / density));
                }
            } else if (imageSizes != null && !src.isBlank()) { // ラスタの画像: 頭から読んだ・取得して復号した画素数（M3f-8）
                int[] px = imageSizes.apply(src);
                if (px != null && px[0] > 0 && px[1] > 0) {
                    w = (float) Math.max(1, Math.round(px[0] / density));
                    h = (float) Math.max(1, Math.round(px[1] / density));
                }
            }
            pending = Float.isNaN(w) && (src.startsWith("http://") || src.startsWith("https://")
                    || com.nishiyu.enderframelib.core.raster.svg.SvgImage.looksLikeSvg(src));
        }
        List<String> labels = List.of();
        if (ElementTraits.isSelect(tag)) {
            List<String> out = new ArrayList<>();
            for (HtmlNode c : n.children()) {
                if ("optgroup".equals(c.tag)) {
                    for (HtmlNode o : c.children()) if (ElementTraits.isOption(o.tag)) out.add(label(o));
                } else if (ElementTraits.isOption(c.tag)) {
                    out.add(label(c));
                }
            }
            labels = List.copyOf(out);
        }
        if (!ElementTraits.isSvg(tag) && w > 0 && h > 0) ratio = w / h; // canvas・画像は大きさの比
        return new ReplacedInput(tag, Kind.of(tag, type), size, w, h, ratio, pending, labels);
    }

    private static String label(HtmlNode o) {
        String l = o.hasAttribute("label") ? o.getAttribute("label") : o.getTextContent();
        return l == null ? "" : l.strip().replaceAll("\\s+", " ");
    }

    private static float attr(HtmlNode n, String name, int def) {
        String v = n.getAttribute(name);
        if (v == null) return def;
        try {
            int i = Integer.parseInt(v.trim());
            return i >= 0 && i <= 32767 ? i : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
