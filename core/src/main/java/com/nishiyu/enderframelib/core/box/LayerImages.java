package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.raster.svg.SvgImage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 箱の背景・マスクの層が引く画像の写し（M9-3B）: URL ごとの固有の画素数と、画像としての SVG の文書。置換要素の写し（{@link ReplacedInput}）と
 * 同じく、箱を作るときにビューの画像の読み方（{@link ViewImages}）から 1 度だけ引いて箱に載せ、描画は箱からだけ読む。画像が届いたらビューが
 * 台帳の {@code REPLACED} で知らせ、箱を作り直す。
 *
 * <p>何が壊れていたか: 以前は描画がホストの解決（MOD の画像の登録簿）だけを引いたので、単体のビュー（ホストの解決の無い窓・WPT）では背景の
 * 画像の大きさが分からず、{@code no-repeat} の小さな画像が配置領域いっぱいに伸び、{@code background-size}・{@code background-position} の
 * 割合が画像の大きさを使えなかった。SVG の文書も描画が文脈の差し込み口だけから引き、ファイルの SVG のマスクは掛からなかった（M9-3B ②）。</p>
 */
public final class LayerImages {

    private final String[] urls;
    /** URL ごとの {@code [幅, 高さ]}（画素。SVG は文書の固有の大きさ）。 */
    private final int[] sizes;
    /** URL ごとの SVG の文書（ラスタの画像は null）。 */
    private final SvgImage[] svgs;

    private LayerImages(String[] urls, int[] sizes, SvgImage[] svgs) {
        this.urls = urls;
        this.sizes = sizes;
        this.svgs = svgs;
    }

    /**
     * スタイル {@code style} の背景・マスクの層の画像を {@code images} で引く（null なら {@code data:} の SVG だけ）。{@code url()} の層が無い・
     * どの画像も分からなければ null。値が {@code prev} と同じなら {@code prev}（箱の希少な入力は参照で比べる）。
     */
    static LayerImages of(Style style, ViewImages images, LayerImages prev) {
        if (style == null) return null;
        ImageLayers bg = style.visual.backgroundImage, mask = style.visual.maskImage;
        if (!hasUrl(bg) && !hasUrl(mask)) return null;
        List<String> refs = new ArrayList<>(2);
        if (bg != null) bg.collectUrls(refs);
        if (mask != null) mask.collectUrls(refs);
        List<String> known = new ArrayList<>(refs.size());
        int[] px = new int[refs.size() * 2];
        SvgImage[] docs = new SvgImage[refs.size()];
        for (String u : refs) {
            if (known.contains(u)) continue;
            SvgImage svg = SvgImage.looksLikeSvg(u) ? ViewImages.svgOf(images, u) : null;
            int[] s = svg != null ? new int[]{(int) Math.max(1, Math.round(svg.width())), (int) Math.max(1, Math.round(svg.height()))}
                    : images != null ? images.pixelSize(u) : null;
            if (s == null || s.length < 2 || s[0] <= 0 || s[1] <= 0) continue;
            px[known.size() * 2] = s[0];
            px[known.size() * 2 + 1] = s[1];
            docs[known.size()] = svg;
            known.add(u);
        }
        if (known.isEmpty()) return null;
        int n = known.size();
        LayerImages out = new LayerImages(known.toArray(String[]::new), Arrays.copyOf(px, n * 2), Arrays.copyOf(docs, n));
        return out.equals(prev) ? prev : out;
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

    /** {@code url} の {@code [幅, 高さ]}（画素）。分からなければ null。 */
    public int[] of(String url) {
        int i = indexOf(url);
        return i < 0 ? null : new int[]{sizes[i * 2], sizes[i * 2 + 1]};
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
        for (int i = 0; i < svgs.length; i++) if (svgs[i] != l.svgs[i]) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(urls) + Arrays.hashCode(sizes);
    }
}
