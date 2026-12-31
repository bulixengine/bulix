package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.box_tree.box_types.NaturalSize;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l2_document.svg.SvgReference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * 箱の背景・マスクの層が引く画像の写し（BX-323B）: URL ごとの固有の大きさ（{@link NaturalSize}）と、画像としての SVG の文書。置換要素の写し（{@link ReplacedInput}）と
 * 同じく、箱を作るときにビューの画像の読み方（{@link ViewImages}）から 1 度だけ引いて箱に載せ、描画は箱からだけ読む。画像が届いたらビューが
 * 台帳の {@code REPLACED} で知らせ、箱を作り直す。文書の中の {@code <mask>} を指す {@code url(#id)} は参照先の写し（{@link SvgReference}。
 * {@code <mask>} でない・無い要素は null で、何も通さない層）を持つ（BX-323B ②。参照先が変わったら箱の組み立てが作り直す。{@code PaintReferences}）。
 *
 * <p>何が壊れていたか: 以前は描画がホストの解決（MOD の画像の登録簿）だけを引いたので、単体のビュー（ホストの解決の無い窓・WPT）では背景の
 * 画像の大きさが分からず、{@code no-repeat} の小さな画像が配置領域いっぱいに伸び、{@code background-size}・{@code background-position} の
 * 割合が画像の大きさを使えなかった。SVG の文書も描画が文脈の差し込み口だけから引き、ファイルの SVG のマスクは掛からなかった（BX-323B ②）。</p>
 */
public final class LayerImages {

    private final String[] urls;
    /** URL ごとの {@code [幅, 高さ, 比]}（ラスタは画素数。SVG は {@link SvgImage#naturalWidth} ほか。無い値は NaN）。 */
    private final float[] sizes;
    /** URL ごとの SVG の文書（ラスタの画像は null）。 */
    private final SvgImage[] svgs;
    /** URL ごとの文書の中の参照先（{@code #id} の URL だけ。{@code <mask>} でない・無ければ null）。 */
    private final SvgReference[] refs;
    /**
     * URL ごとのラスタの画像のファイルの向き（EXIF の値。無ければ 1）。{@link #sizes} は保存された向きの寸法で、{@code image-orientation} は
     * 継承されて写しを作り直さずに変わりうるので、入れ替えは描画が要素のスタイルで決める（{@link #of(String, boolean)}。BX-323B ②）。
     */
    private final int[] orientations;

    private LayerImages(String[] urls, float[] sizes, SvgImage[] svgs, SvgReference[] refs, int[] orientations) {
        this.urls = urls;
        this.sizes = sizes;
        this.svgs = svgs;
        this.refs = refs;
        this.orientations = orientations;
    }

    /**
     * スタイル {@code style} と、その箱の {@code ::first-line}（{@code line}）・{@code ::first-letter}（{@code letter}。どちらも無ければ null）の背景・マスクの
     * 層の画像を {@code images} で引く（null なら {@code data:} の SVG だけ）。{@code url()} の層が無い・どの画像も分からなければ null。値が {@code prev} と
     * 同じなら {@code prev}（箱の希少な入力は参照で比べる）。{@code local} は文書の中の {@code #id} の参照先を写す口（null なら参照を読まない）。
     * 疑似要素の画像も持ち主の 1 つの写しに載せ、その箱はこの写しを共有する（BX-345 ㉓。以前は写さず、画像が領域いっぱいに伸びた）。
     */
    public static LayerImages of(Style style, Style line, Style letter, ViewImages images, Function<String, SvgReference> local, LayerImages prev) {
        List<String> refs = urls(letter, urls(line, urls(style, null)));
        if (refs == null) return null;
        List<String> known = new ArrayList<>(refs.size());
        float[] px = new float[refs.size() * 3];
        SvgImage[] docs = new SvgImage[refs.size()];
        SvgReference[] locals = new SvgReference[refs.size()];
        int[] turns = new int[refs.size()];
        Arrays.fill(turns, ExifOrientation.NORMAL);
        for (String u : refs) {
            if (known.contains(u)) continue;
            String id = local != null ? fragment(u) : null;
            if (id != null) { // 文書の中の <mask>（固有の大きさは無い）
                Arrays.fill(px, known.size() * 3, known.size() * 3 + 3, Float.NaN);
                locals[known.size()] = local.apply(id);
                known.add(u);
                continue;
            }
            SvgImage svg = SvgImage.looksLikeSvg(u) ? ViewImages.svgOf(images, u) : null;
            NaturalSize s;
            if (svg != null) {
                s = new NaturalSize((float) svg.naturalWidth(), (float) svg.naturalHeight(), (float) svg.naturalRatio());
            } else {
                int[] p = images != null ? images.pixelSize(u) : null;
                if (p == null || p.length < 2 || p[0] <= 0 || p[1] <= 0) continue;
                s = NaturalSize.ofPixels(p[0], p[1]);
                if (p.length > 2) turns[known.size()] = p[2];
            }
            px[known.size() * 3] = s.width();
            px[known.size() * 3 + 1] = s.height();
            px[known.size() * 3 + 2] = s.ratio();
            docs[known.size()] = svg;
            known.add(u);
        }
        if (known.isEmpty()) return null;
        int n = known.size();
        LayerImages out = new LayerImages(known.toArray(String[]::new), Arrays.copyOf(px, n * 3), Arrays.copyOf(docs, n), Arrays.copyOf(locals, n),
                Arrays.copyOf(turns, n));
        return out.equals(prev) ? prev : out;
    }

    /** スタイル {@code st}（無ければ null）の背景・マスクの層が引く URL を {@code into}（null ならまだ無い）へ足した列。 */
    private static List<String> urls(Style st, List<String> into) {
        if (st == null) return into;
        List<String> out = into;
        for (ImageLayers l : new ImageLayers[]{st.visual.backgroundImage, st.visual.maskImage}) {
            if (!hasUrl(l)) continue;
            if (out == null) out = new ArrayList<>(2);
            l.collectUrls(out);
        }
        return out;
    }

    /** 文書の中の参照 {@code #id} の id。そうでない URL は null。 */
    public static String fragment(String url) {
        return url != null && url.length() > 1 && url.charAt(0) == '#' ? url.substring(1) : null;
    }

    /** {@code url} が指す文書の中の {@code <mask>} の写し。{@code <mask>} でない・無い・{@code #id} でなければ null。 */
    public SvgReference reference(String url) {
        int i = indexOf(url);
        return i < 0 ? null : refs[i];
    }

    /** 文書の中の参照先（{@link #reference}）の中身が引く画像の名前を {@code out} へ渡す。 */
    public void referencedNames(java.util.function.Consumer<String> out) {
        for (SvgReference r : refs) if (r != null) r.imageNames(out);
    }

    /** {@code url()} か {@code image-set()} の層を持つか。 */
    public static boolean hasUrl(ImageLayers l) {
        if (l == null) return false;
        for (int i = 0; i < l.size(); i++) {
            ImageLayers.Kind k = l.kind(i);
            if (k == ImageLayers.Kind.URL || k == ImageLayers.Kind.IMAGE_SET) return true;
        }
        return false;
    }

    /**
     * 箱 {@code b} が画像の URL を引くか（画像が届いたときに箱を作り直す。{@code EngineView#imagesArrived}）: 自分と {@code ::first-line}・
     * {@code ::first-letter} の背景かマスク、項目の {@code list-style-image}、{@code ::before}・{@code ::after} の {@code content}、マーカーの中の画像の箱
     * （生成した画像は文書に無いので、文書の画像の要素としては知らされない。まだ読めない画像は箱も作らないので、値で見る。BX-345 ㉓）。
     * LIMITATION(制約): {@code ::marker} の {@code content} が読めない画像だけのマーカーは箱が無いので、後から読めるようになっても作り直さない
     * （取得の途中の {@code http(s)} の画像は箱を持つので作り直す）。
     */
    public static boolean referencesImages(BoxNode b) {
        return references(b.style) || references(b.extras.firstLine()) || references(b.extras.firstLetter())
                || MarkerRules.listItem(b.style) && hasUrl(b.style.inherited.listStyleImage)
                || b.pseudo != BoxNode.Pseudo.NONE && (b.style.rare.content != null && b.style.rare.content.toLowerCase(Locale.ROOT).contains("url(")
                || b.pseudo.marker() && holdsImage(b.children));
    }

    private static boolean holdsImage(BoxChildren kids) {
        for (int i = 0, n = kids.size(); i < n; i++) if (kids.get(i).replaced() != null) return true;
        return false;
    }

    private static boolean references(Style style) {
        return style != null && (hasUrl(style.visual.backgroundImage) || hasUrl(style.visual.maskImage));
    }

    /**
     * {@code url} の固有の大きさ。分からなければ null。{@code fromImage}（要素の {@code image-orientation: from-image}）ならファイルの向きで
     * 幅と高さを入れ替える（5〜8 の向き。CSS Images 3 §5.4）。
     */
    public NaturalSize of(String url, boolean fromImage) {
        int i = indexOf(url);
        if (i < 0) return null;
        float w = sizes[i * 3], h = sizes[i * 3 + 1], ratio = sizes[i * 3 + 2];
        if (fromImage && ExifOrientation.swapsAxes(orientations[i])) return new NaturalSize(h, w, ratio > 0 ? 1f / ratio : ratio);
        return new NaturalSize(w, h, ratio);
    }

    /** {@code url} の SVG の文書。ラスタの画像・分からなければ null。 */
    public SvgImage svg(String url) {
        int i = indexOf(url);
        return i < 0 ? null : svgs[i];
    }

    private int indexOf(String url) {
        for (int i = 0; i < urls.length; i++) if (urls[i].equals(url)) return i;
        return -1;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof LayerImages l) || !Arrays.equals(urls, l.urls) || !Arrays.equals(sizes, l.sizes)
                || !Arrays.equals(orientations, l.orientations)) return false;
        for (int i = 0; i < svgs.length; i++) if (svgs[i] != l.svgs[i] || refs[i] != l.refs[i]) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(urls) + Arrays.hashCode(sizes);
    }
}
