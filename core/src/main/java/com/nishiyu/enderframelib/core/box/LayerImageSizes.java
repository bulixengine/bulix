package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.ImageLayers;
import com.nishiyu.enderframelib.core.css.Style;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * 箱の背景・マスクの層が引く画像の固有の画素数の写し（M9-3B）。置換要素の大きさ（{@link ReplacedInput}）と同じく、箱を作るときにビューの画像の
 * 読み方（ホストの解決が先、無ければビューの読み手。{@code EngineView#imageSize}）から 1 度だけ引いて箱に載せ、描画は箱からだけ読む。画像が
 * 届いたらビューが台帳の {@code REPLACED} で知らせ、箱を作り直す。
 *
 * <p>何が壊れていたか: 以前は描画がホストの解決（MOD の画像の登録簿）だけを引いたので、単体のビュー（ホストの解決の無い窓・WPT）では背景の
 * 画像の大きさが分からず、{@code no-repeat} の小さな画像が配置領域いっぱいに伸び、{@code background-size}・{@code background-position} の
 * 割合が画像の大きさを使えなかった。</p>
 */
public final class LayerImageSizes {

    private final String[] urls;
    /** URL ごとの {@code [幅, 高さ]}（画素）。 */
    private final int[] sizes;

    private LayerImageSizes(String[] urls, int[] sizes) {
        this.urls = urls;
        this.sizes = sizes;
    }

    /**
     * スタイル {@code style} の背景・マスクの層の画像の大きさを {@code imageSizes} で引く。引く口が無い・{@code url()} の層が無い・どの
     * 大きさも分からなければ null。値が {@code prev} と同じなら {@code prev}（箱の希少な入力は参照で比べる）。
     */
    static LayerImageSizes of(Style style, Function<String, int[]> imageSizes, LayerImageSizes prev) {
        if (imageSizes == null || style == null) return null;
        ImageLayers bg = style.visual.backgroundImage, mask = style.visual.maskImage;
        if (!hasUrl(bg) && !hasUrl(mask)) return null;
        List<String> refs = new ArrayList<>(2);
        if (bg != null) bg.collectUrls(refs);
        if (mask != null) mask.collectUrls(refs);
        List<String> known = new ArrayList<>(refs.size());
        int[] px = new int[refs.size() * 2];
        for (String u : refs) {
            if (known.contains(u)) continue;
            int[] s = imageSizes.apply(u);
            if (s == null || s.length < 2 || s[0] <= 0 || s[1] <= 0) continue;
            px[known.size() * 2] = s[0];
            px[known.size() * 2 + 1] = s[1];
            known.add(u);
        }
        if (known.isEmpty()) return null;
        LayerImageSizes out = new LayerImageSizes(known.toArray(String[]::new), Arrays.copyOf(px, known.size() * 2));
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
        for (int i = 0; i < urls.length; i++) {
            if (urls[i].equals(url)) return new int[]{sizes[i * 2], sizes[i * 2 + 1]};
        }
        return null;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LayerImageSizes l && Arrays.equals(urls, l.urls) && Arrays.equals(sizes, l.sizes);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(urls) + Arrays.hashCode(sizes);
    }
}
