package io.github.bulixengine.api.html;

import org.jetbrains.annotations.ApiStatus;

/**
 * {@code <img>}（HTML §4.8.3 HTMLImageElement）。
 *
 * <p>画像が読めると {@code load}、無い・取れない・画像でないと {@code error} が、この要素だけに届く（伝播しない）。表示していない要素・木の外の要素の画像も
 * 読む。候補の属性（{@code src}・{@code srcset}・{@code sizes}）を書き換えると、前の画像の結果は届かず、書き換えを終えた後に 1 度だけ選び直す。{@code <template>} の
 * 中の画像は、外へ出すまで読まない。読めたかは画像の頭（形式と寸法）で決める: 途中で切れた画像も、頭が読めれば {@code load} になる。</p>
 *
 * <p>候補を書き換えても、選び直すまでは前の画像の {@code naturalWidth} と {@code currentSrc} を答える（{@code complete} は false）。</p>
 *
 * <p>標準との違い: {@code complete} は、前に読んだ画像でも、結果を知らせるときに true になる。{@code loading="lazy"} は見ずに、すぐに読む。{@code Window} の {@code load} は、画像を待たない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLImageElement extends HTMLElement {

    /** 画像の URL（{@code src} 属性を映す。書かれたままで、絶対の URL に直さない）。 */
    String getSrc();

    /** 画像を替える。同じ値でも読み直し、結果をもう 1 度知らせる。 */
    void setSrc(String src);

    /** 画面の細かさか幅で選ぶ候補の並び（{@code srcset} 属性を映す）。 */
    String getSrcset();

    void setSrcset(String srcset);

    /** 候補を幅で選ぶときの、描く幅（{@code sizes} 属性を映す）。 */
    String getSizes();

    void setSizes(String sizes);

    /** 画像の代わりの文（{@code alt} 属性を映す）。 */
    String getAlt();

    void setAlt(String alt);

    /** 結果の出た候補の URL（{@code currentSrc}。書かれたまま。読んでいる途中なら空）。 */
    String getCurrentSrc();

    /** 結果が出たか（{@code complete}）。読めた・失敗した・画像の指定が無いなら true、読んでいる途中なら false。 */
    boolean isComplete();

    /** 画像の固有の幅（CSS px。{@code naturalWidth}。候補の密度で割り、EXIF の向きを直した値。寸法の無い SVG は 300 × 150 に収まる大きさ）。まだ・失敗なら 0。 */
    int getNaturalWidth();

    /** 画像の固有の高さ（{@code naturalHeight}）。 */
    int getNaturalHeight();
}
