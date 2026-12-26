package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 材質に貼る画像（{@link Scene#createTexture}。中身は変えられない）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Texture {

    int getWidth();

    int getHeight();

    TextureFilter getFilter();

    /** 同じ画像を {@code filter} で引く画像（初めは {@link TextureFilter#LINEAR}）。 */
    Texture withFilter(TextureFilter filter);

    /**
     * 画像を捨て、画素と GPU のメモリを手放す（描き終えていないフレームが読み終えた後に）。貼っている材質は、画像の無い材質になる。もう 1 度呼んでも
     * 何も起きず、捨てた画像を使うと {@link IllegalStateException}。中身を変え続ける画像は、新しい画像を {@link Material#setMap} した後に前の画像を
     * 捨てる（捨てなければ、使わなくなってからもしばらく GPU に残る）。{@link #withFilter} で作った画像は別の物で、それぞれを捨てる。
     */
    @ApiStatus.AvailableSince("2.0")
    void dispose();
}
