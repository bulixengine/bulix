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
        return new Texture(handle, width, height);
    }

    /** 画素。 */
    record Pixels(SurfaceImage image) implements HostDrawing {
        public Pixels {
            java.util.Objects.requireNonNull(image, "image");
        }
    }

    /** GPU のテクスチャ。 */
    record Texture(long handle, int width, int height) implements HostDrawing {
        public Texture {
            if (handle <= 0 || width <= 0 || height <= 0) throw new IllegalArgumentException("テクスチャの持ち手と大きさは正の値");
        }
    }
}
