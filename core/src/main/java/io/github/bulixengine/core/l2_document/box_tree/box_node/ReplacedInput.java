package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;

import io.github.bulixengine.core.l2_document.box_tree.box_types.CanvasContext2D;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedContent;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.element_definitions.HostDrawer;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l2_document.css.stylesheet.SourceSizes;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l2_document.svg.SvgSize;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;

import java.util.List;
import java.util.Objects;

/**
 * 置換要素・部品の大きさを決める入力の写し（Engine v3 BX-181）。不変の値で、{@link BoxNode#replaced} に載る。
 *
 * <p>置換要素の内在の大きさは属性（{@code canvas} の {@code width}・{@code img} の {@code src} / {@code srcset}・{@code input} の
 * {@code type} / {@code size}・{@code svg} の {@code viewBox}）や子（{@code select} の選択肢の文字）で決まり、スタイルには現れない。
 * レイアウトが生きた DOM を読むと、属性だけが変わったときに {@code BoxNode} が前回と同じ参照のままで、キャッシュが古い大きさを返す。
 * そこで入力側（{@code BoxTreeCompiler}）がコンパイルのときに写しを作り、値が前回と同じなら前回の参照を使う（入力は不変・
 * 参照の同一性で照合。計画書 §2.1）。レイアウト（{@code ReplacedFlow}）はこの写しだけを読む。</p>
 *
 * @param def      要素の定義（置換の種類 {@link ElementDefinition#replaced} とホストの差し込み。箱を作るときに引いたもの。BX-323C）
 * @param size     {@code input}・{@code select} の {@code size} 属性（無ければ -1。{@code multiple} の select は既定の表示の行数 4。HTML §4.10.7）
 * @param width    {@code canvas} / {@code svg} / {@code img} の固有の幅（CSS px。持たない・分からなければ NaN。SVG は {@code width} の絶対の長さが
 *                 無ければ持たない。BX-323B ②）
 * @param height   固有の高さ（持たない・分からなければ NaN）
 * @param ratio    固有の縦横比（幅 / 高さ。持たなければ NaN: 大きさも {@code viewBox} も無い {@code svg} は比も持たない。SVG は幅と高さが揃えば
 *                 その比、でなければ {@code viewBox} の比。CSS Images 3 §4.1）。固有の大きさの欠けた分はレイアウトが既定の大きさの決め方
 *                 （CSS Images 3 §5.2。比だけなら包含ブロックの幅）で補う
 * @param pending  大きさを外部の解決に待つ画像（リモート・SVG のファイルで、まだ読めていないもの）か
 * @param labels   {@code select} の選択肢の文字（他は空）
 * @param source   描く中身の出どころ（BX-323B ②）: {@code img} は {@code srcset}・{@code sizes} から実際の DPR とビューポートで選んだ候補
 *                 （無ければ {@code src}）、ホストの要素はホストが解いた参照先、{@code video} は {@code src}。
 *                 他は空。寸法（{@link #width}）・描画・透過の当たり判定がこの 1 つを読む
 * @param density  {@link #source} の候補の密度（画像の画素数をこれで割って CSS px の固有の大きさにする。既定 1）
 * @param gif      動画の復号器で動かす遠くの GIF の {@code img} か（パスが {@code .gif} の http(s) の URL）
 * @param svg      {@link #source} が画像としての SVG なら、ビューの画像の読み方から引いた文書（寸法と描画が同じ文書を読む。BX-323B ②）。
 *                 他・読めない・読み込み中は null
 * @param poster   {@link #source} が動画の無い {@code video} のポスターの画像か（描画は動画でなく画像として描く）
 * @param orientation ラスタの画像のファイルが持つ向き（EXIF の値 1〜8。{@code ExifOrientation}。他は 1）。{@link #width}・{@link #height} は
 *                 保存された向きの寸法で、{@code image-orientation: from-image} の要素はレイアウトが 5〜8 の向きで幅と高さを入れ替える
 *                 （{@link #naturalWidth}。向きの指定は継承されるので、写しには入れない。BX-323B ②）
 * @param fills    ホストの場面の要素の幅が auto なら包含ブロックの幅いっぱいに広がるか（{@link #width} は最小の幅。拡張の固有の大きさ
 *                 {@code HostSize#fillsWidth}。BX-363C）。他は偽
 * @param canvas   {@code canvas} の描く文脈から写した確定の画素（BX-366B。描いていない・他は null。描くたびに要素が台帳の
 *                 {@link io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind#REPLACED} で知らせ、箱を作り直してここへ写す）
 * @param drawer   ホストの場面の要素の描き手（要素が持つ実体の参照。描画の側が呼ぶ。BX-382）。描き手の無い・他の要素は null
 */
public record ReplacedInput(ElementDefinition def, int size, float width, float height, float ratio, boolean pending, List<String> labels,
                            String source, double density, boolean gif, SvgImage svg, boolean poster, int orientation,
                            boolean fills, io.github.bulixengine.core.l1_base.raster.CanvasPixels canvas, HostDrawer drawer) {

    /** 要素の {@code image-orientation} が向きに従う（{@code from-image}）とき、ファイルの向きで幅と高さが入れ替わるか。 */
    public boolean turned(io.github.bulixengine.core.l2_document.css.computed_style.Style style) {
        return ExifOrientation.swapsAxes(orientation) && fromImage(style, source);
    }

    /**
     * 画像 {@code url} をファイルの向きに直して使うか: {@code style} の {@code image-orientation} が {@code from-image}（初期値）か、画像が文書と
     * 別の出所（{@link ResourceUrls#isCrossOrigin}。{@code none} は効かない: 保存の向きは、読めないはずの画像の中身の情報になる。CSS Images 3
     * §5.4）。寸法・背景・枠の画像・描画の全てがこの 1 つを読む（BX-323B の 3）。
     */
    public static boolean fromImage(io.github.bulixengine.core.l2_document.css.computed_style.Style style, String url) {
        return style == null || style.inherited.imageOrientation != PropertyKeywords.ImageOrientation.NONE || ResourceUrls.isCrossOrigin(url);
    }

    /** 向きを直した固有の幅（{@link #turned} なら保存の高さ）。 */
    public float naturalWidth(io.github.bulixengine.core.l2_document.css.computed_style.Style style) {
        return turned(style) ? height : width;
    }

    /** 向きを直した固有の高さ。 */
    public float naturalHeight(io.github.bulixengine.core.l2_document.css.computed_style.Style style) {
        return turned(style) ? width : height;
    }

    /** 向きを直した固有の比。 */
    public float naturalRatio(io.github.bulixengine.core.l2_document.css.computed_style.Style style) {
        return turned(style) && ratio > 0 ? 1f / ratio : ratio;
    }

    /**
     * 固有の大きさの欠けた分を、一辺 {@code size} の正方形の既定の大きさで補った写し（既定の大きさの決め方。CSS Images 3 §5.2。画像のマーカーの既定の
     * 大きさは置換要素の 300 x 150 ではない）: 片方だけ持てば比か {@code size}、比だけなら正方形に収まる大きさ、何も無ければ正方形。読めていない画像は補わない。
     * {@code per} は {@code image-set()} の候補の解像度（固有の大きさを割る。1 はそのまま）。
     */
    public ReplacedInput within(float size, double per) {
        boolean noW = Float.isNaN(width), noH = Float.isNaN(height), byRatio = ratio > 0;
        if (pending || !noW && !noH && per == 1) return this;
        float iw = (float) (width / per), ih = (float) (height / per);
        float w = !noW ? iw : !noH ? (byRatio ? ih * ratio : size) : byRatio ? Math.min(size, size * ratio) : size;
        float h = !noH ? ih : byRatio ? w / ratio : size;
        return new ReplacedInput(def, this.size, w, h, ratio, false, labels, source, density * per, gif, svg, poster, orientation, fills, canvas, drawer);
    }

    /**
     * 幅が auto なら包含ブロックの幅いっぱいに広がる置換要素（ホストの 3D の場面と、比だけを持つ SVG）か。インラインの中でも縮小して合わせない
     * （比だけの置換要素は CSS 2 §10.3.2 の「包含ブロックの幅が置換要素の幅に依らないなら、流れの中のブロックの式で決める」）。
     */
    public boolean fillsWidth() {
        return kind() == ReplacedContent.HOST_SCENE ? fills : ratioOnly();
    }

    /** 固有の寸法を部分的に持ち得る画像（文書の中の {@code svg} と画像としての SVG。読めた文書）か。 */
    public boolean vector() {
        return kind() == ReplacedContent.SVG || svg != null;
    }

    /** 固有の比だけを持ち、固有の幅も高さも持たない SVG か（{@code viewBox} だけの SVG）。 */
    public boolean ratioOnly() {
        return vector() && !(width >= 0) && !(height >= 0) && ratio > 0;
    }

    /** 置換の種類（{@link ElementDefinition#replaced}）。 */
    public ReplacedContent kind() {
        return def.replaced();
    }

    /**
     * 値・選択肢の文字を 1 行で描く部品か（文字の入力欄・ボタンの入力・行の並びでない {@code select}。チェック類・range・色の入力・ゲージ・画像類は描かない）。
     * レイアウトはこの部品の断片に文字のベースラインを記録する（BX-330 ⑤）。
     */
    public boolean drawsTextLine() {
        return switch (def.replaced()) {
            case SELECT -> size <= 1; // 行の並び（listbox）はスクロールコンテナで、文字のベースラインを持たない（Chrome と同じ）
            case FIELD -> true;
            default -> false;
        };
    }

    /**
     * {@link #of} の写しがビューポートの大きさか DPR に依るか（{@code img} の {@code srcset} は {@code sizes} と候補をビューポートと DPR で選ぶ）。
     * DPR の変化でも、ビューは文書を組み直さずにこの要素だけを解き直す（BX-323B ②。以前は解き方ごと全体を組み直した）。
     */
    public static boolean dependsOnViewport(HtmlNode n) {
        if (n == null || n.nodeType != NodeType.ELEMENT || n.definition().replaced() != ReplacedContent.IMAGE) return false;
        String srcset = n.getAttribute("srcset");
        return srcset != null && !srcset.isBlank();
    }

    /**
     * 置換要素なら写しを作る（{@code button} は中身を持つので作らない）。そうでなければ null。{@code dppx} は候補を選ぶ DPR。{@code images} は画像の固有の画素数
     * {@code [w, h]} と SVG の文書を答える口（ビューの画像の読み方とホストの解決。BX-290・BX-323B。null なら {@code data:} の SVG だけ）で、{@code img} の大きさに
     * 候補の密度で割って使う。{@code inline} は文書の中の {@code <svg>} の写し（ほかの要素は null）。
     */
    public static ReplacedInput of(HtmlNode n, float viewportW, float viewportH, float dppx,
                            ViewImages images, SvgSnapshot inline) {
        if (n.nodeType != NodeType.ELEMENT) return null;
        ElementDefinition def = n.definition();
        ReplacedContent kind = def.replaced();
        if (kind == ReplacedContent.NONE) return null; // button は中身を持つので置換要素でない
        int size = -1;
        String sz = n.getAttribute("size");
        if (sz != null) {
            try {
                size = Integer.parseInt(sz.trim());
            } catch (NumberFormatException ignored) {
                // 既定の幅
            }
        }
        if (size < 0 && kind == ReplacedContent.SELECT && n.hasAttribute("multiple")) size = 4;
        float w = Float.NaN, h = Float.NaN, ratio = Float.NaN;
        boolean pending = false;
        String source = "";
        double density = 1;
        SvgImage svg = null;
        int orientation = ExifOrientation.NORMAL;
        if (kind == ReplacedContent.CANVAS || kind == ReplacedContent.EMBED) { // 既定の物体の大きさ 300 x 150（CSS Images 3 §4.1）
            w = attr(n, "width", 300);
            h = attr(n, "height", 150);
        } else if (kind == ReplacedContent.SVG) {
            // 文書の中の svg: 画像としての SVG と同じ固有の寸法と比。欠けた分は持たない（以前は viewBox の数か 300 x 150 で埋め、viewBox だけの
            // svg が包含ブロックの幅に広がらなかった）
            SvgSize.Size d = inline.size(); // 描くときと同じ写しの大きさ（単位は要素の字とビューで解く。BX-399B）
            w = Double.isNaN(d.width()) ? Float.NaN : (float) Math.round(d.width());
            h = Double.isNaN(d.height()) ? Float.NaN : (float) Math.round(d.height());
            ratio = (float) inline.naturalRatio();
        } else if (kind == ReplacedContent.IMAGE) {
            // 画像の候補を選ぶ唯一の所（寸法・描画・透過の当たり判定がこの値を読む。BX-323B ②）
            ImageChoice sel = SourceSizes.forImg(n.getAttribute("src"), n.getAttribute("srcset"), n.getAttribute("sizes"), viewportW, viewportH, dppx);
            String src = sel != null ? sel.url() : n.getAttributeOr("src", "");
            density = sel != null && sel.density() > 0 ? sel.density() : 1;
            source = src;
            Natural nat = natural(src, density, images);
            svg = nat.svg();
            w = nat.w();
            h = nat.h();
            ratio = nat.ratio();
            orientation = nat.orientation();
            pending = !nat.known() && (ResourceUrls.isHttp(src) || SvgImage.looksLikeSvg(src));
        }
        boolean poster = false;
        if (kind == ReplacedContent.EMBED || kind == ReplacedContent.HOST_IMAGE) {
            source = n.getAttributeOr("src", "");
            if (def.host() != null) source = def.host().resolveSrc(n.attributesCopy(), source);
            String posterUrl = def.role() == ElementRole.VIDEO && source.isBlank() ? n.getAttribute("poster") : null;
            if (posterUrl != null && !posterUrl.isBlank()) {
                // 動画の無い video はポスターの画像を描き、固有の大きさもポスターから（HTML §4.8.9.15。幅・高さの属性があればそちら）
                poster = true;
                source = posterUrl.strip();
                Natural nat = natural(source, 1, images);
                svg = nat.svg();
                if (!Float.isNaN(nat.w()) && !Float.isNaN(nat.h()) && !n.hasAttribute("width") && !n.hasAttribute("height")) {
                    w = nat.w();
                    h = nat.h();
                }
            }
        }
        boolean fills = false;
        if (kind == ReplacedContent.HOST_SCENE) { // 場面の固有の大きさは拡張が属性から決める（箱を作るときに 1 度だけ。属性が変われば作り直す。BX-363C）
            io.github.bulixengine.core.l2_document.dom.element_definitions.HostSize hs = def.host().sceneSize(java.util.Collections.unmodifiableMap(n.attributesCopy()));
            w = hs.width();
            h = hs.height();
            ratio = hs.ratio();
            fills = hs.fillsWidth();
        }
        boolean gif = kind == ReplacedContent.IMAGE && isRemoteGif(source);
        List<String> labels = List.of();
        if (kind == ReplacedContent.SELECT) {
            labels = SelectOptions.of(n).stream().map(SelectOptions::label).toList();
        }
        if (kind != ReplacedContent.SVG && kind != ReplacedContent.HOST_SCENE && svg == null && w > 0 && h > 0) ratio = w / h; // canvas・ラスタの画像は大きさの比
        io.github.bulixengine.core.l1_base.raster.CanvasPixels canvas = kind == ReplacedContent.CANVAS
                && n instanceof io.github.bulixengine.core.l2_document.dom.html_elements.CanvasElement c
                && c.backing() instanceof CanvasContext2D k ? k.snapshot() : null;
        HostDrawer drawer = kind == ReplacedContent.HOST_SCENE && n instanceof HtmlElement el ? el.hostDrawer() : null;
        return new ReplacedInput(def, size, w, h, ratio, pending, labels, source, density, gif, svg, poster, orientation, fills, canvas, drawer);
    }

    /**
     * 画像 {@code src} の SVG の文書と固有の大きさ（CSS px。密度 {@code density} で割る。持たない値は NaN）と比。{@code known} は画像が読めたか
     * （SVG は固有の大きさを持たなくても読めた画像。読めていない画像は寸法を外部の解決に待つ）。
     */
    private record Natural(SvgImage svg, float w, float h, float ratio, boolean known, int orientation) {
        static final Natural UNKNOWN = new Natural(null, Float.NaN, Float.NaN, Float.NaN, false, ExifOrientation.NORMAL);
    }

    private static Natural natural(String src, double density, ViewImages images) {
        if (SvgImage.looksLikeSvg(src)) { // 画像としての SVG: 文書の固有の大きさ（描画も同じ文書を読む。CSS Images 3 §4.1 の欠けた値は NaN のまま）
            SvgImage svg = ViewImages.svgOf(images, src);
            if (svg == null) return Natural.UNKNOWN;
            return new Natural(svg, naturalLength(svg.naturalWidth(), density), naturalLength(svg.naturalHeight(), density),
                    (float) svg.naturalRatio(), true, ExifOrientation.NORMAL);
        }
        int[] px = images != null && !src.isBlank() ? images.pixelSize(src) : null; // ラスタの画像: 頭から読んだ・取得して復号した画素数（BX-290）
        if (px == null || px[0] <= 0 || px[1] <= 0) return Natural.UNKNOWN;
        return new Natural(null, (float) Math.max(1, Math.round(px[0] / density)), (float) Math.max(1, Math.round(px[1] / density)), Float.NaN, true,
                px.length > 2 ? px[2] : ExifOrientation.NORMAL);
    }

    /** SVG の固有の長さ {@code v}（無ければ NaN）を密度で割り、1 以上の整数の CSS px にする。 */
    private static float naturalLength(double v, double density) {
        return Double.isNaN(v) ? Float.NaN : (float) Math.max(1, Math.round(Math.round(v) / density));
    }

    /** 動画の復号器で再生する GIF（パスが .gif の http(s) の URL。問い合わせ・断片は見ない）。それ以外は静止画。 */
    public static boolean isRemoteGif(String src) {
        if (!ResourceUrls.isHttp(src)) return false;
        int end = src.length();
        int cut = src.indexOf('?');
        if (cut >= 0) end = cut;
        cut = src.indexOf('#');
        if (cut >= 0 && cut < end) end = cut;
        return src.substring(0, end).toLowerCase(java.util.Locale.ROOT).endsWith(".gif");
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

    /** 最初のフレームで呼ばれるので手で書く（record の自動の比較は、初めて呼ぶと JVM が比べるためのクラスを作り、起動が遅くなる）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof ReplacedInput r && Objects.equals(def, r.def) && size == r.size && Float.compare(width, r.width) == 0
                && Float.compare(height, r.height) == 0 && Float.compare(ratio, r.ratio) == 0 && pending == r.pending
                && Objects.equals(labels, r.labels) && Objects.equals(source, r.source) && Double.compare(density, r.density) == 0 && gif == r.gif
                && Objects.equals(svg, r.svg) && poster == r.poster && orientation == r.orientation && fills == r.fills
                && Objects.equals(canvas, r.canvas) && Objects.equals(drawer, r.drawer);
    }

    @Override
    public int hashCode() {
        int h = Objects.hashCode(def);
        h = 31 * h + size;
        h = 31 * h + Float.hashCode(width);
        h = 31 * h + Float.hashCode(height);
        h = 31 * h + Float.hashCode(ratio);
        h = 31 * h + Boolean.hashCode(pending);
        h = 31 * h + Objects.hashCode(labels);
        h = 31 * h + Objects.hashCode(source);
        h = 31 * h + Double.hashCode(density);
        h = 31 * h + Boolean.hashCode(gif);
        h = 31 * h + Objects.hashCode(svg);
        h = 31 * h + Boolean.hashCode(poster);
        h = 31 * h + orientation;
        h = 31 * h + Boolean.hashCode(fills);
        h = 31 * h + Objects.hashCode(canvas);
        h = 31 * h + Objects.hashCode(drawer);
        return h;
    }
}
