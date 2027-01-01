package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 材質に貼る画像（{@link io.github.bulixengine.api.scene3d.Scene#createTexture Scene#createTexture}。大きさは変えられない。中身は {@link #update} で書き換える）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Texture {

    int getWidth();

    int getHeight();

    TextureFilter getFilter();

    /** 同じ画像を {@code filter} で引く画像（初めは {@link TextureFilter#LINEAR}）。 */
    Texture withFilter(TextureFilter filter);

    /** 縮小した画像の数（{@link #withMipmaps}。無ければ 0）。 */
    @ApiStatus.AvailableSince("2.0")
    int getMipmapLevels();

    /**
     * 同じ画像に、幅と高さを半分ずつに縮めた画像を {@code levels} 枚付けたもの。遠くや斜めの面で画素より細かくなる所は縮めた画像を引き、
     * ちらつかない。大きすぎる値は 1 × 1 になる数に丸める（全て付けるなら {@link Integer#MAX_VALUE}）。縮めるときは線形の光の量で平均し、
     * 透明な画素の色は混ぜない。{@link #withFilter} と同じく別の画像で、メモリは最大で 3 分の 1 増える。
     */
    @ApiStatus.AvailableSince("2.0")
    Texture withMipmaps(int levels);

    /**
     * 左上が {@code (x, y)} の {@code width} × {@code height} の範囲を、{@code argb}（非事前乗算の ARGB。左上から行ごとに詰める）に書き換える。
     * 貼っている全ての材質にすぐ効き、GPU へは変わった所の周りだけを送る（動く絵・書き足す文字の表。毎回新しい画像を作らない）。
     * {@link #withMipmaps} の縮めた画像も合わせる。描いている途中のフレームは前の中身のまま描き終える。{@link #withFilter}・{@link #withMipmaps} で
     * 作った画像は別の物で、片方の書き換えはもう片方に効かない。
     *
     * @throws IllegalArgumentException 範囲が画像の外・{@code argb} の長さが違う
     */
    @ApiStatus.AvailableSince("2.0")
    void update(int x, int y, int width, int height, int[] argb);

    /**
     * 画像を捨て、画素と GPU のメモリを手放す（描き終えていないフレームが読み終えた後に）。貼っている（光の表にしている）材質は、画像の無い材質になる。もう 1 度呼んでも
     * 何も起きず、捨てた画像を使うと {@link IllegalStateException}。大きさの変わる画像は、新しい画像を {@link Material#setMap} した後に前の画像を
     * 捨てる（捨てなければ、使わなくなってからもしばらく GPU に残る）。{@link #withFilter}・{@link #withMipmaps} で作った画像は別の物で、それぞれを捨てる。
     */
    @ApiStatus.AvailableSince("2.0")
    void dispose();
}
