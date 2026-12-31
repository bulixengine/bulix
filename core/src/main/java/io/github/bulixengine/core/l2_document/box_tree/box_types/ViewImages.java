package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;

import java.util.function.Function;

/**
 * 箱の組み立てが画像について引く口（ビューの画像の読み方。ホストの解決が先、無ければビューの読み手。{@code EngineView}）。置換要素の写し
 * （{@code ReplacedInput}）と背景・マスクの層の写し（{@code LayerImages}）を作るときに 1 度だけ引き、寸法・描画・当たり判定は箱から読む。
 *
 * <p>何が壊れていたか（BX-323B ②）: 画像としての SVG の文書は、寸法（{@code <img>} は {@code data:} だけ）と描画（文脈の差し込み口だけ）が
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
     * ラスタの画像 {@code src} の画素（事前乗算。保存された向きのまま）。inline の SVG の要素のマスクの層と {@code <image>} が文書の外の画像を
     * 描くのに引く（{@link #externalImage}。BX-323B ②）。読み込み中・読めない・画素を持たない（ホストが描く画像）なら null。既定は持たない。
     */
    default Pixmap pixels(String src) {
        return null;
    }

    /**
     * inline の SVG の写しが引く文書の外の画像 {@code src}（{@link SvgSnapshot#copyOf(io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode,
     * io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet, Function, SvgSnapshot)}）: SVG の文書か、ラスタの画素と向き。口が無ければ {@code data:} の SVG
     * だけ。引けなければ null。
     */
    static SvgSnapshot.Image externalImage(ViewImages images, String src) {
        if (SvgImage.looksLikeSvg(src)) {
            SvgImage svg = svgOf(images, src);
            return svg == null ? null : new SvgSnapshot.Image(svg, null, 1);
        }
        Pixmap p = images != null ? images.pixels(src) : null;
        if (p == null) return null;
        int[] size = images.pixelSize(src);
        return new SvgSnapshot.Image(null, p, size != null && size.length > 2 ? size[2] : 1);
    }

    /**
     * {@code images} で SVG の文書 {@code src} を引く。口が無ければ {@code data:} の SVG だけ（ビューを持たない 1 回の描画。{@code FrameRender}）。
     */
    static SvgImage svgOf(ViewImages images, String src) {
        if (images != null) return images.svg(src);
        return SvgImage.isSvgDataUri(src) ? SvgImage.cachedFromDataUri(src) : null;
    }

    /**
     * 3 つの口から作る（{@code ImageProvider} なら {@code of(p::intrinsicSize, p::svg, src -> p.load(src, 0, 0) の画素)}。{@code pixels} は画素を
     * 持たなければ null を返す）。
     */
    static ViewImages of(Function<String, int[]> pixelSizes, Function<String, SvgImage> svgs, Function<String, Pixmap> pixels) {
        return new ViewImages() {
            @Override public int[] pixelSize(String src) { return pixelSizes.apply(src); }

            @Override public SvgImage svg(String src) { return svgs.apply(src); }

            @Override public Pixmap pixels(String src) { return pixels.apply(src); }
        };
    }
}
