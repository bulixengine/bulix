package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * 描き手（{@link ElementRenderer}）が返す要素の中身。エンジンは内容の矩形へ貼り、角の丸み・切り抜き・変形・不透明度・フィルター・
 * 重なりの順を 1 回だけ合わせる。
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface HostDrawing permits HostDrawing.Pixels, HostDrawing.Texture {

    /**
     * 画素（CPU と GPU のどちらの描画器でも貼る）。同じ中身は同じ {@link SurfaceImage} の参照で返すと、エンジンは変換と転送を使い回す。
     */
    static HostDrawing pixels(SurfaceImage image) {
        return new Pixels(image);
    }

    /**
     * ホストが持つ GPU のテクスチャ（GL はテクスチャの名前、Vulkan は描画器が受ける画像の持ち手）。GPU の描画器だけが貼り、CPU の描画器では
     * 何も描かない。テクスチャは描画が終わるまで貸したままにし、上書き・解放しない。
     */
    static HostDrawing texture(long handle, int width, int height) {
        return new Texture(handle, width, height, 0L, false);
    }

    /**
     * {@link #texture(long, int, int)} と同じく、ホストが自分の描画の文脈でこのフレームに描いたテクスチャを貼る。エンジンはテクスチャを
     * 読む前に GPU の側で同期 {@code fence}（GL は {@code glFenceSync} の {@code GLsync}）を待つ（CPU は止めない）。同期はホストが持ち、
     * このフレームの {@code View#render}・{@code frame} から戻った後に消してよい（エンジンは次のフレームでは待たない）。Vulkan はホストと同じ
     * キューに出すので同期は要らない（0）。
     */
    @ApiStatus.AvailableSince("2.0")
    static HostDrawing texture(long handle, int width, int height, long fence) {
        return new Texture(handle, width, height, fence, false);
    }

    /**
     * {@link #texture(long, int, int, long)} と同じく、ホストがこのフレームに描いたテクスチャを貼る。{@code bottomUp} なら行が下から上へ
     * 並んでいる（GL の描画先〈フレームバッファ〉へ描いたテクスチャ）とみて上下を返して貼る（M6f-7F）。
     */
    @ApiStatus.AvailableSince("2.0")
    static HostDrawing texture(long handle, int width, int height, long fence, boolean bottomUp) {
        return new Texture(handle, width, height, fence, bottomUp);
    }

    /** 画素。 */
    record Pixels(SurfaceImage image) implements HostDrawing {
        public Pixels {
            java.util.Objects.requireNonNull(image, "image");
        }
    }

    /** GPU のテクスチャ（{@code fence} は待つ同期。無ければ 0。{@code bottomUp} は行が下から上へ並ぶ）。 */
    record Texture(long handle, int width, int height, long fence, boolean bottomUp) implements HostDrawing {
        public Texture {
            // Vulkan の持ち手は 64 ビットの番地で、符号つきの long では負になりうる。断るのは「無い」の 0 だけ
            if (handle == 0 || width <= 0 || height <= 0) throw new IllegalArgumentException("テクスチャの持ち手は 0 以外、大きさは正の値");
        }
    }
}
