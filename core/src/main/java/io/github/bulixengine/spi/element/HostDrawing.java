package io.github.bulixengine.spi.element;

import io.github.bulixengine.spi.image.SurfaceImage;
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
     * ホストが持つ GPU のテクスチャ。GPU の描画器だけが貼り、CPU の描画器では何も描かない。
     * <ul>
     *   <li><b>GL</b>: テクスチャの名前（{@code HostGpu} で渡したホストの文脈か、それと物を分け合う文脈のもの）。名前になりえない値は、描くフレームが
     *       {@link IllegalArgumentException} を投げる。</li>
     *   <li><b>Vulkan</b>: ビューと同じ {@code VkDevice} の {@code VkImage}（{@code VK_FORMAT_R8G8B8A8_UNORM}・
     *       {@code VK_IMAGE_USAGE_SAMPLED_BIT}・1 枚・1 段・標本 1）。{@code VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL} の配置で渡す
     *       （エンジンは配置を変えない）。持ち手が正しいかは確かめられない。</li>
     * </ul>
     * 同じエンジンの、同じ API の別のビューの {@code View#texture()} の持ち手も、そのまま渡せる。エンジンは描き手を全て呼び終えてからまとめて読むので、
     * 同じフレームのほかの要素のために同じテクスチャを上書きせず、要素ごとに分ける。GPU がこのフレームを描き終えるまで貸したままにし、上書き・解放しない（Vulkan なら、{@code View#render}・{@code frame} から戻った後に同じキューへ出したフェンスが済むまで）。
     */
    static HostDrawing texture(long handle, int width, int height) {
        return new Texture(handle, width, height, 0L, false);
    }

    /**
     * {@link #texture(long, int, int)} と同じく、ホストが<b>別の文脈</b>（物を分け合うもの）でこのフレームに描いたテクスチャを貼る。
     * {@code HostGpu} で渡した文脈の中で描いたなら、命令は出した順に動くので同期は要らない（0）。エンジンはテクスチャを読む前に GPU の側で同期 {@code fence}（GL は {@code glFenceSync} の {@code GLsync}）を待つ（CPU は止めない）。同期はホストが持ち、
     * このフレームの {@code View#render}・{@code frame} から戻った後に消してよい（エンジンは次のフレームでは待たない）。Vulkan はホストと同じ
     * キューに出すので同期は要らない（0）。
     */
    @ApiStatus.AvailableSince("2.0")
    static HostDrawing texture(long handle, int width, int height, long fence) {
        return new Texture(handle, width, height, fence, false);
    }

    /**
     * {@link #texture(long, int, int, long)} と同じく、ホストがこのフレームに描いたテクスチャを貼る。{@code bottomUp} なら行が下から上へ
     * 並んでいる（GL の描画先〈フレームバッファ〉へ描いたテクスチャ）とみて上下を返して貼る（BX-365F）。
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
