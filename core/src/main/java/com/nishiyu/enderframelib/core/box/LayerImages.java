package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;
import com.nishiyu.enderframelib.core.raster.svg.SvgReference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * 箱の背景・マスクの層が引く画像の写し（M9-3B）: URL ごとの固有の大きさ（{@link NaturalSize}）と、画像としての SVG の文書。置換要素の写し（{@link ReplacedInput}）と
 * 同じく、箱を作るときにビューの画像の読み方（{@link ViewImages}）から 1 度だけ引いて箱に載せ、描画は箱からだけ読む。画像が届いたらビューが
 * 台帳の {@code REPLACED} で知らせ、箱を作り直す。文書の中の {@code <mask>} を指す {@code url(#id)} は参照先の写し（{@link SvgReference}。
 * {@code <mask>} でない・無い要素は null で、何も通さない層）を持つ（M9-3B ②。参照先が変わったら箱の組み立てが作り直す。{@link PaintReferences}）。
 *
 * <p>何が壊れていたか: 以前は描画がホストの解決（MOD の画像の登録簿）だけを引いたので、単体のビュー（ホストの解決の無い窓・WPT）では背景の
 * 画像の大きさが分からず、{@code no-repeat} の小さな画像が配置領域いっぱいに伸び、{@code background-size}・{@code background-position} の
 * 割合が画像の大きさを使えなかった。SVG の文書も描画が文脈の差し込み口だけから引き、ファイルの SVG のマスクは掛からなかった（M9-3B ②）。</p>
 */
public final class LayerImages {

    private final String[] urls;
    /** URL ごとの {@code [幅, 高さ, 比]}（ラスタは画素数。SVG は {@link SvgImage#naturalWidth} ほか。無い値は NaN）。 */
    private final float[] sizes;
    /** URL ごとの SVG の文書（ラスタの画像は null）。 */
    private final SvgImage[] svgs;
    /** URL ごとの文書の中の参照先（{@code #id} の URL だけ。{@code <mask>} でない・無ければ null）。 */
    private final SvgReference[] refs;

    private LayerImages(String[] urls, float[] sizes, SvgImage[] svgs, SvgReference[] refs) {
        this.urls = urls;
        this.sizes = sizes;
        this.svgs = svgs;
        this.refs = refs;
    }

    /**
     * スタイル {@code style} の背景・マスクの層の画像を {@code images} で引く（null なら {@code data:} の SVG だけ）。{@code url()} の層が無い・
     * どの画像も分からなければ null。値が {@code prev} と同じなら {@code prev}（箱の希少な入力は参照で比べる）。{@code local} は文書の中の
     * {@code #id} の参照先を写す口（null なら参照を読まない）。
     */
    static LayerImages of(Style style, ViewImages images, Function<String, SvgReference> local, LayerImages prev) {
        if (style == null) return null;
        ImageLayers bg = style.visual.backgroundImage, mask = style.visual.maskImage;
        if (!hasUrl(bg) && !hasUrl(mask)) return null;
        List<String> refs = new ArrayList<>(2);
        if (bg != null) bg.collectUrls(refs);
        if (mask != null) mask.collectUrls(refs);
        List<String> known = new ArrayList<>(refs.size());
        float[] px = new float[refs.size() * 3];
        SvgImage[] docs = new SvgImage[refs.size()];
        SvgReference[] locals = new SvgReference[refs.size()];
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
            }
            px[known.size() * 3] = s.width();
            px[known.size() * 3 + 1] = s.height();
            px[known.size() * 3 + 2] = s.ratio();
            docs[known.size()] = svg;
            known.add(u);
        }
        if (known.isEmpty()) return null;
        int n = known.size();
        LayerImages out = new LayerImages(known.toArray(String[]::new), Arrays.copyOf(px, n * 3), Arrays.copyOf(docs, n), Arrays.copyOf(locals, n));
        return out.equals(prev) ? prev : out;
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

    /** {@code url()} か {@code image-set()} の層を持つか。 */
    static boolean hasUrl(ImageLayers l) {
        if (l == null) return false;
        for (int i = 0; i < l.size(); i++) {
            ImageLayers.Kind k = l.kind(i);
            if (k == ImageLayers.Kind.URL || k == ImageLayers.Kind.IMAGE_SET) return true;
        }
        return false;
    }

    /** スタイルの背景かマスクが画像の URL を引くか（画像が届いたときに箱を作り直す要素。{@code EngineView#imagesArrived}）。 */
    public static boolean referencesImages(Style style) {
        return style != null && (hasUrl(style.visual.backgroundImage) || hasUrl(style.visual.maskImage));
    }

    /** {@code url} の固有の大きさ。分からなければ null。 */
    public NaturalSize of(String url) {
        int i = indexOf(url);
        return i < 0 ? null : new NaturalSize(sizes[i * 3], sizes[i * 3 + 1], sizes[i * 3 + 2]);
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
        if (!(o instanceof LayerImages l) || !Arrays.equals(urls, l.urls) || !Arrays.equals(sizes, l.sizes)) return false;
        for (int i = 0; i < svgs.length; i++) if (svgs[i] != l.svgs[i] || refs[i] != l.refs[i]) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(urls) + Arrays.hashCode(sizes);
    }
}
