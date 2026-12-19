package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.core.paint.RenderBackend;

/**
 * GPU 描画の実装（OpenGL・Vulkan など）を {@link java.util.ServiceLoader} で見つけるための SPI。
 * {@code :core} は実装のクラスを持たず、実装モジュール（{@code core-gl}・{@code core-vulkan}）が自分を登録する。
 */
public interface GpuBackendProvider {

    /** 実装の識別名（{@code "gl"}・{@code "vulkan"}）。 */
    String id();

    /** {@link GpuApiKind} のうち、この実装がどれか。 */
    GpuApiKind api();

    /** 小さいほど先に試す（{@code AUTO} の順）。 */
    int priority();

    /** 副作用なしの安い確認（必要なクラスがクラスパスにあるか）。作れるかどうかは {@link #create} が決める。 */
    boolean available();

    /**
     * エンジンが持つ装置を開く（{@link Request#shared} にして描画器を作る。作れなければ例外で、{@code AUTO} は次の実装へ進む）。
     * 装置はエンジンが閉じる。
     */
    GpuDevice openDevice();

    /** 描画先を作る。作れなければ例外（{@code AUTO} は次の実装へ進む）。 */
    RenderBackend create(Request request);

    /** 結果の色テクスチャのネイティブハンドル（{@link #create} で作ったバックエンドのもの。行は上から: v = 0 が面の上の辺）。 */
    long colorTexture(RenderBackend backend);

    /**
     * 作成の指定。
     *
     * @param host   ホストが持つ GPU デバイス。{@code null} なら {@code shared} か自前
     * @param shared エンジンが持つ装置（{@link #openDevice} で開いたもの。描画器は壊さない）。{@code null} なら自前で作る（試験・計測）
     */
    record Request(int widthCss, int heightCss, float devicePixelRatio, FontResolver fonts,
                   io.github.bulixengine.core.paint.resource.ImageProvider images, HostDevice host, GpuDevice shared) {

        public Request(int widthCss, int heightCss, float devicePixelRatio, FontResolver fonts,
                       io.github.bulixengine.core.paint.resource.ImageProvider images, HostDevice host) {
            this(widthCss, heightCss, devicePixelRatio, fonts, images, host, null);
        }

        /** ホストデバイスなし。3D ワールドは描画器へ渡さない（フレームの値が写しを持つ。M4-5b）。 */
        public Request(int widthCss, int heightCss, float devicePixelRatio, FontResolver fonts,
                       io.github.bulixengine.core.paint.resource.ImageProvider images) {
            this(widthCss, heightCss, devicePixelRatio, fonts, images, null, null);
        }
    }
}
