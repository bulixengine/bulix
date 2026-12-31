package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.property_grammar.MaskShorthand;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l1_base.resource_access.ResourceUrls;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 描く SVG の不変の写し（BX-330 ②・決定 F）: 木・要素ごとの宣言（規則と {@code style} 属性）・文書から受け取る値・内容の署名。描画はこの値を
 * 読むだけで、生きた DOM の木と文書のスタイルシートを読まない。
 *
 * <p>文書の中の {@code <svg>}（inline）は、箱の木を作るときに {@link #copyOf} が部分木を切り離して写し、規則は生きた木の祖先まで照らして
 * 写しの節に付ける（以前は描画が箱の DOM の節から部分木を辿り、描くたびに文書の {@code authorSheet} で照らし直して署名を取っていた。
 * 計画書 §1.5 ⑤）。署名が前回と同じなら前回の写しを使う（写し直さない）。画像の SVG（{@link SvgImage}）は自分の木を持つので写さない。</p>
 *
 * <p>要素のマスクの層の文書の外の画像（{@code mask-image: url(a.svg)}・{@code url(a.png)}）と {@code <image>} 要素の {@code href} の画像も、
 * 写すときに箱の組み立てがビューの画像の読み方から 1 度だけ引いて {@link #images} に載せ、描き手は写しからだけ読む（BX-323B ②。以前は描き手が
 * 画像の読み手を持たず、文書の外の画像の層を足さず、{@code <image>} を描かなかった）。引いた画像の同一性は署名に入るので、画像が届けば写しが変わる。</p>
 *
 * <p>部分木の外の要素を指す参照（隠した別の {@code <svg>} の {@code <mask>}・勾配・{@code <symbol>} など）は、引いた要素も写して描き手の id の表に
 * 足す（{@link SvgOutsideRefs}。BX-323B ②）。引いた要素の内容は署名に入り、引いた id（{@link #outsideIds}）は箱の組み立てが参照の表へ載せて、
 * 引いた要素が変われば {@code <svg>} を写し直させる。</p>
 *
 * <p>文書から受け取る値（{@link SvgContext}。継ぐ字・単位の基準・カスタムプロパティ）は、木が使うものだけを署名に入れる（BX-399B）。使う値が
 * 変われば別の写しになり、使わない値が変わっても前回の写しと画素のまま。</p>
 */
public final class SvgSnapshot {
    /**
     * 文書の外の画像 1 つ: 画像としての SVG の文書か、ラスタの画像の画素（保存された向きのまま）とファイルの向き（EXIF の値。無ければ 1）。
     */
    public record Image(SvgImage svg, Pixmap pixels, int orientation) {
        /**
         * 画像 {@code url} の画素をファイルの向きに直して使うか: ラスタの画像が向きを持ち、要素の {@code image-orientation}（{@code specified}）が
         * {@code none} でないか、画像が文書と別の出所（CSS Images 3 §5.4。{@code none} は効かない）。
         */
        boolean turned(String url, String specified) {
            return svg == null && orientation != ExifOrientation.NORMAL && (!"none".equals(specified) || ResourceUrls.isCrossOrigin(url));
        }
    }

    /** 幾何のプロパティでも提示属性でもなく、長さも参照も持てない属性（単位を探さない。長い字句を持つ）。 */
    private static final Set<String> NO_LENGTHS = Set.of("d", "points", "id", "class", "style", "href", "xlink:href", "viewbox");

    private final HtmlNode root;
    private final Map<HtmlNode, Map<String, String>> declared;
    /** 文書から受け取る値。画像としての SVG は null（描くときに自分の大きさから決める。{@link #rootStyle}）。 */
    private final SvgContext context;
    /** 木が文書の値のどれかを使うか・ビューポートの大きさを使うか（使う値が変われば写し直す）。 */
    private final boolean usesDocument, usesViewport;
    private final long signature;
    private final SvgSize.Size size;
    /** 写しの木のマスクの層と {@code <image>} が引く文書の外の画像（URL ごと。引けなかった URL は載せない）。 */
    private final Map<String, Image> images;
    /** 写しの木のマスクの層と {@code <image>} が引く文書の外の画像の名前（引けなかったものを含む。画像が届いたら写し直す。{@link #referencesImages}）。 */
    private final String[] external;
    private static final String[] NO_NAMES = new String[0];
    /** 部分木の外から引いた要素の写し（描き手が id の表に足す）。 */
    private final List<HtmlNode> outside;
    /** 部分木の外を指した id（引けなかったものを含む）。 */
    private final String[] outsideIds;

    /** 画像としての SVG の文書か（根の背景を描き手が塗る。文書の中の {@code <svg>} の背景は箱が塗る）。 */
    final boolean document;

    private SvgSnapshot(HtmlNode root, Map<HtmlNode, Map<String, String>> declared, SvgContext context, SvgContext.Uses uses, long signature,
                        Map<String, Image> images, String[] external, List<HtmlNode> outside, String[] outsideIds, boolean document) {
        this.root = root;
        this.declared = declared;
        this.context = context;
        this.usesDocument = uses.any();
        this.usesViewport = uses.viewport();
        this.signature = signature;
        this.images = images;
        this.external = external;
        this.outside = outside;
        this.outsideIds = outsideIds;
        this.document = document;
        this.size = SvgSize.of(root, rootStyle(Double.NaN, Double.NaN, 0, null).child(root));
    }

    /**
     * 文書の中の {@code svg} 要素（か参照される {@code <clipPath>}・{@code <mask>}）{@code live} の写し。{@code sheet} は文書の作者の
     * スタイルシート（無ければ null）。{@code context} は {@code live} の算出値（木が文書の値を使うときだけ聞く）。{@code images} はマスクの層と
     * {@code <image>} の文書の外の画像を引く口（箱の組み立てのビューの画像の読み方。null なら引かず、その層は透明な黒・{@code <image>} は描かない）。内容と宣言と
     * 使う文書の値と引いた画像の署名が {@code prev} と同じなら {@code prev} を返す。
     */
    public static SvgSnapshot copyOf(HtmlNode live, StyleSheet sheet, Supplier<SvgContext> context, Function<String, Image> images, SvgSnapshot prev) {
        Map<HtmlNode, Map<String, String>> liveDeclared = new IdentityHashMap<>(SvgCascade.of(live, sheet));
        SvgOutsideRefs.Result outside = SvgOutsideRefs.of(live, liveDeclared, sheet);
        long signature = signatureOf(live, liveDeclared);
        for (HtmlNode t : outside.targets()) signature = signature * 0x100000001b3L + signatureOf(t, liveDeclared);
        for (String id : outside.ids()) signature = signature * 0x100000001b3L + id.hashCode();
        SvgContext.Uses uses = new SvgContext.Uses();
        collectUses(live, liveDeclared, uses, 0);
        for (HtmlNode t : outside.targets()) collectUses(t, liveDeclared, uses, 0);
        SvgContext from = uses.any() ? context.get() : UNUSED;
        long[] mixed = {signature};
        mix(mixed, from.used(uses));
        signature = mixed[0];
        TreeSet<String> urls = new TreeSet<>();
        collectImageUrls(live, liveDeclared, urls, 0);
        for (HtmlNode t : outside.targets()) collectImageUrls(t, liveDeclared, urls, 0);
        Map<String, Image> found = Map.of();
        if (!urls.isEmpty() && images != null) {
            found = new LinkedHashMap<>();
            for (String u : urls) {
                Image img = images.apply(u);
                signature = signature * 0x100000001b3L + u.hashCode();
                if (img == null) continue;
                found.put(u, img);
                signature = signature * 0x100000001b3L + imageSignature(img);
            }
            found = found.isEmpty() ? Map.of() : Collections.unmodifiableMap(found);
        }
        if (prev != null && prev.signature == signature) return prev;
        Map<HtmlNode, Map<String, String>> declared = liveDeclared.isEmpty() ? Map.of() : new IdentityHashMap<>();
        HtmlNode copy = live.cloneNode(true);
        if (!liveDeclared.isEmpty()) remap(live, copy, liveDeclared, declared);
        List<HtmlNode> copies = new ArrayList<>(outside.targets().size());
        for (HtmlNode t : outside.targets()) {
            HtmlNode c = t.cloneNode(true);
            if (!liveDeclared.isEmpty()) remap(t, c, liveDeclared, declared);
            copies.add(c);
        }
        return new SvgSnapshot(copy, declared.isEmpty() ? Map.of() : Collections.unmodifiableMap(declared), from, uses, signature, found, urls.isEmpty() ? NO_NAMES : urls.toArray(String[]::new),
                List.copyOf(copies), outside.ids().toArray(String[]::new), false);
    }

    /** 画像の SVG の木 {@code root}（文書に属さない。写さない）と、その SVG 自身の {@code <style>} の規則。画像の文書は外の資源を引かない。 */
    static SvgSnapshot ofImage(HtmlNode root, StyleSheet sheet) {
        Map<HtmlNode, Map<String, String>> declared = SvgCascade.of(root, sheet);
        return new SvgSnapshot(root, declared, null, new SvgContext.Uses(), signatureOf(root, declared), Map.of(), NO_NAMES, List.of(), NO_NAMES, true);
    }

    /** 木が文書の値を使わないときの値（誰も読まない）。 */
    private static final SvgContext UNUSED = SvgContext.image(Double.NaN, Double.NaN, SvgStyle.INITIAL_FONT_SIZE, null);

    /** 木 {@code n} の属性と宣言が使う文書の値を {@code out} に集める。 */
    private static void collectUses(HtmlNode n, Map<HtmlNode, Map<String, String>> declared, SvgContext.Uses out, int depth) {
        if (depth > 128 || n.nodeType != NodeType.ELEMENT) return;
        if (n.tag.equals("text")) out.text();
        for (int i = 0, c = n.attributeCount(); i < c; i++) if (!NO_LENGTHS.contains(n.attributeName(i))) out.value(n.attributeValue(i));
        for (String v : declared.getOrDefault(n, Map.of()).values()) out.value(v);
        for (HtmlNode c : n.children()) collectUses(c, declared, out, depth + 1);
    }

    /** 木の根が継ぐ値。{@code w × h} は画像の具体的な大きさ（CSS px。画像としての SVG のビューポート）、{@code fonts} は画像の字を測る書体。 */
    SvgStyle rootStyle(double w, double h, int currentColor, FontResolver fonts) {
        if (!document) return SvgStyle.root(context, declared, root, currentColor);
        double rootFont = closed(Double.NaN, Double.NaN, SvgStyle.INITIAL_FONT_SIZE, currentColor, fonts).child(root).fontSize();
        return closed(w, h, rootFont, currentColor, fonts);
    }

    /** 自分だけで 1 つの文書になる SVG（画像としての SVG）の根が継ぐ値。 */
    private SvgStyle closed(double w, double h, double rootFontSize, int currentColor, FontResolver fonts) {
        return SvgStyle.root(SvgContext.image(w, h, rootFontSize, fonts), declared, null, currentColor);
    }

    /** 根の {@code svg} の {@code width}・{@code height} 属性の大きさ（置換要素の固有の寸法と、描く座標系の両方がこの値を読む）。 */
    public SvgSize.Size size() {
        return size;
    }

    /** 置換要素としての固有の比（{@link SvgSize#naturalRatio}）。 */
    public double naturalRatio() {
        return SvgSize.naturalRatio(root, size);
    }

    /** 木が文書の値（継ぐ字・単位の基準・カスタムプロパティ）を使うか。 */
    public boolean usesDocument() {
        return usesDocument;
    }

    /** 木がビューポートの大きさを使うか（大きさが変わったら箱の組み立てが写し直す）。 */
    public boolean usesViewport() {
        return usesViewport;
    }

    /**
     * 木 {@code svg} の内容（要素名・属性・文字）と {@link SvgCascade#of} で求めた要素ごとの宣言の署名。同じ署名・同じ大きさ・同じ currentColor
     * なら同じ画素になる（祖先の class など木の外の変化でも署名が変わる。ラスタライズの結果をキャッシュする鍵）。規則を照らし直さない。
     */
    static long signatureOf(HtmlNode svg, Map<HtmlNode, Map<String, String>> declared) {
        long[] h = {0xcbf29ce484222325L};
        sign(svg, h, 0, declared);
        return h[0];
    }

    private static void sign(HtmlNode n, long[] h, int depth, Map<HtmlNode, Map<String, String>> declared) {
        if (depth > 128) return;
        if (n.nodeType == NodeType.TEXT) {
            mix(h, n.text() == null ? "" : n.text());
            return;
        }
        if (n.nodeType != NodeType.ELEMENT) return;
        mix(h, n.tag);
        for (int i = 0, c = n.attributeCount(); i < c; i++) {
            mix(h, n.attributeName(i));
            mix(h, n.attributeValue(i));
        }
        Map<String, String> fromRules = declared.get(n);
        if (fromRules != null) {
            for (Map.Entry<String, String> e : fromRules.entrySet()) {
                mix(h, e.getKey());
                mix(h, e.getValue());
            }
        }
        h[0] = h[0] * 0x100000001b3L + 0x3b;
        for (HtmlNode c : n.children()) sign(c, h, depth + 1, declared);
        h[0] = h[0] * 0x100000001b3L + 0x3d;
    }

    private static void mix(long[] h, String s) {
        long v = h[0];
        for (int i = 0; i < s.length(); i++) v = (v ^ s.charAt(i)) * 0x100000001b3L;
        h[0] = (v ^ 0x1f) * 0x100000001b3L;
    }

    /** 画像の同一性の署名（SVG は内容の署名、ラスタは画素の版と大きさと向き）。 */
    private static long imageSignature(Image img) {
        if (img.svg() != null) return img.svg().snapshot().signature();
        Pixmap p = img.pixels();
        return p == null ? 0 : ((long) System.identityHashCode(p) << 32) ^ ((long) p.version() << 16) ^ p.width() * 31L ^ p.height() ^ img.orientation();
    }

    /**
     * 木 {@code n} の要素のマスクの層（{@code mask} の短縮形・{@code mask-image}。提示属性・規則・{@code style} 属性）と {@code <image>} の
     * {@code href}（{@link SvgImageElement#href}）の文書の外の URL を集める（{@code #id} は文書の中の参照なので除く）。
     */
    private static void collectImageUrls(HtmlNode n, Map<HtmlNode, Map<String, String>> declared, TreeSet<String> out, int depth) {
        if (depth > 128 || n.nodeType != NodeType.ELEMENT) return;
        if (n.tag.equals("image")) {
            String href = SvgImageElement.href(n);
            if (href != null && href.charAt(0) != '#') out.add(href);
        }
        addLayerUrls(n.getAttribute("mask"), true, out);
        addLayerUrls(n.getAttribute("mask-image"), false, out);
        Map<String, String> rules = declared.getOrDefault(n, Map.of());
        addLayerUrls(rules.get("mask"), true, out);
        addLayerUrls(rules.get("mask-image"), false, out);
        for (HtmlNode c : n.children()) collectImageUrls(c, declared, out, depth + 1);
    }

    private static void addLayerUrls(String value, boolean shorthand, TreeSet<String> out) {
        if (value == null || !value.toLowerCase(Locale.ROOT).contains("url(")) return;
        String images = shorthand ? MaskShorthand.longhands(value).get("mask-image") : value;
        ImageLayers layers = ImageLayers.parse(images);
        if (layers == null) return;
        List<String> urls = new ArrayList<>(2);
        layers.collectUrls(urls);
        for (String u : urls) if (u != null && !u.isEmpty() && u.charAt(0) != '#') out.add(u);
    }

    /** マスクの層か {@code <image>} が文書の外の画像を引くか（画像が届いたら箱の組み立てが写し直す。{@code V3Frame#imageLayerElements}）。 */
    public boolean referencesImages() {
        return external.length > 0;
    }

    /** マスクの層と {@code <image>} が引く文書の外の画像の名前を {@code out} へ渡す（まだ引けていないものも。BX-404）。 */
    public void imageNames(java.util.function.Consumer<String> out) {
        for (String name : external) out.accept(name);
    }

    /** 部分木の外を指した id（引けなかったものを含む。無ければ空）。箱の組み立てが参照の表へ載せる（引いた要素が変われば写し直す）。 */
    public String[] outsideIds() {
        return outsideIds.clone();
    }

    /** 部分木の外から引いた要素の写し（描き手が id の表に足す）。 */
    List<HtmlNode> outside() {
        return outside;
    }

    /** マスクの層か {@code <image>} の文書の外の画像 {@code url}。引けなかった（読み込み中・失敗）・引いていなければ null。 */
    Image image(String url) {
        return images.get(url);
    }

    /** 生きた木の節の宣言を、同じ形の写しの木の節へ付け替える（{@code cloneNode(true)} は子の並びを保つ）。 */
    private static void remap(HtmlNode live, HtmlNode copy, Map<HtmlNode, Map<String, String>> from, Map<HtmlNode, Map<String, String>> to) {
        Map<String, String> d = from.get(live);
        if (d != null) to.put(copy, d);
        List<HtmlNode> a = live.children(), b = copy.children();
        for (int i = 0, n = Math.min(a.size(), b.size()); i < n; i++) remap(a.get(i), b.get(i), from, to);
    }

    /** 写しの木の根（{@link SvgReference} が {@code <clipPath>}・{@code <mask>} の中身を読む）。 */
    HtmlNode root() {
        return root;
    }

    /** 写しの節ごとの規則の提示属性の宣言。 */
    Map<HtmlNode, Map<String, String>> declared() {
        return declared;
    }

    /** 内容（要素名・属性・文字・規則の宣言）の署名。同じ署名・同じ大きさ・同じ currentColor なら同じ画素になる。 */
    public long signature() {
        return signature;
    }

    /** {@code pxW × pxH} に描く（{@code SvgRenderer#renderDeclared}。{@code gradients} は CSS の勾配の層を塗る口〈null なら塗れない〉）。 */
    public Pixmap render(int pxW, int pxH, int currentColor, FontResolver fonts, GradientPainter gradients) {
        return render(pxW, pxH, Double.NaN, Double.NaN, currentColor, fonts, gradients);
    }

    /** 具体的な大きさ {@code cssW × cssH}（CSS px。文書が寸法を持たないときのビューポート）の画像を {@code pxW × pxH} に描く（BX-323B ②）。 */
    public Pixmap render(int pxW, int pxH, double cssW, double cssH, int currentColor, FontResolver fonts, GradientPainter gradients) {
        return SvgRenderer.renderDeclared(root, pxW, pxH, cssW, cssH, currentColor, fonts, gradients, this);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SvgSnapshot s && s.signature == signature;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(signature);
    }
}
