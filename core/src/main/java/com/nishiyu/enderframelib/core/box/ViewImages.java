package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.raster.svg.SvgImage;

import java.util.function.Function;

/**
 * 箱の組み立てが画像について引く口（ビューの画像の読み方。ホストの解決が先、無ければビューの読み手。{@code EngineView}）。置換要素の写し
 * （{@link ReplacedInput}）と背景・マスクの層の写し（{@link LayerImages}）を作るときに 1 度だけ引き、寸法・描画・当たり判定は箱から読む。
 *
 * <p>何が壊れていたか（M9-3B ②）: 画像としての SVG の文書は、寸法（{@code <img>} は {@code data:} だけ）と描画（文脈の差し込み口だけ）が
 * 別々に引き、ビューの画像の読み手（ファイル・クラスパス・取得した {@code http(s)}）を通らなかった。単体のビューと WPT の道具では
 * {@code mask-image: url(a.svg)} が掛からず要素がそのまま見え、{@code background-image: url(a.svg)} は描かれなかった。</p>
 */
public interface ViewImages {

    /**
     * ラスタの画像 {@code src} の固有の画素数 {@code [w, h]}（保存された向き。ファイルが向きを持てば {@code [w, h, EXIF の向き]}。
     * {@code ImageProvider#intrinsicSize}）。分からない・読み込み中・SVG なら null。
     */
    int[] pixelSize(String src);

    /** 画像としての SVG の文書 {@code src}。読めない・読み込み中・SVG でなければ null。 */
    SvgImage svg(String src);

    /**
     * {@code images} で SVG の文書 {@code src} を引く。口が無ければ {@code data:} の SVG だけ（ビューを持たない 1 回の描画。{@code FrameRender}）。
     */
    static SvgImage svgOf(ViewImages images, String src) {
        if (images != null) return images.svg(src);
        return SvgImage.isSvgDataUri(src) ? SvgImage.cachedFromDataUri(src) : null;
    }

    /** 2 つの口から作る（{@code ImageProvider} なら {@code of(p::intrinsicSize, p::svg)}）。 */
    static ViewImages of(Function<String, int[]> pixelSizes, Function<String, SvgImage> svgs) {
        return new ViewImages() {
            @Override public int[] pixelSize(String src) { return pixelSizes.apply(src); }

            @Override public SvgImage svg(String src) { return svgs.apply(src); }
        };
    }
}
