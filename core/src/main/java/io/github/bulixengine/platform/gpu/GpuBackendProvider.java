package io.github.bulixengine.platform.gpu;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.HostGpu;
import org.jetbrains.annotations.ApiStatus;

/**
 * GPU の装置の実装（OpenGL・Vulkan など）を {@link java.util.ServiceLoader} で見つける口（M6f-7A で装置の契約にした）。エンジンは実装の
 * クラスを持たず、実装のモジュール（{@code bulix-lwjgl}・{@code bulix-vulkan}）が自分を登録する。実装は装置（{@link GpuDevice}）と面
 * （{@link GpuSurface}）だけを作り、その上の描画器はエンジンが組む。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuBackendProvider {

    /** 実装の識別名（{@code "gl"}・{@code "vulkan"}）。 */
    String id();

    /** この実装の API（{@link GpuApi#GL} か {@link GpuApi#VULKAN}。{@link GpuApi#AUTO} は返さない）。 */
    GpuApi api();

    /**
     * {@link GpuApi#AUTO} で試す順: 大きいほど先（{@link io.github.bulixengine.platform.window.WindowSystem#priority} と同じ向き。同じ値なら
     * {@link #id} の名前順）。公式の実装は GL が 20、Vulkan が 10。{@code gpu(GpuApi)} で API を名指しすればこの値に依らない。
     */
    int priority();

    /** 副作用なしの安い確認（必要なクラスやローダがあるか）。作れるかどうかは {@link #openContext}・{@link #openSurface} が決める。 */
    boolean available();

    /**
     * エンジンが持つ文脈を開く（{@link SurfaceRequest#shared} に渡して面を作る。作れなければ例外で、{@link GpuApi#AUTO} は次の実装へ
     * 進む）。文脈はエンジンが閉じる。
     */
    GpuContext openContext();

    /** 窓の無い面（描いた結果は色のテクスチャに残る）を作る。作れなければ例外（{@link GpuApi#AUTO} は次の実装へ進む）。 */
    GpuSurface openSurface(SurfaceRequest request);

    /**
     * 面の作り方。
     *
     * @param pixelWidth  描画先の画素の幅（CSS px × 倍率を丸めたもの）
     * @param pixelHeight 描画先の画素の高さ
     * @param host        ホストが持つ GPU の装置。{@code null} なら {@code shared} か自前
     * @param shared      エンジンが持つ文脈（{@link #openContext} で開いたもの。面は壊さない）。{@code null} なら自前で作る（試験・計測）
     */
    record SurfaceRequest(int pixelWidth, int pixelHeight, HostGpu host, GpuContext shared) {
        public SurfaceRequest {
            if (pixelWidth <= 0 || pixelHeight <= 0) throw new IllegalArgumentException("面の大きさは正: " + pixelWidth + "x" + pixelHeight);
        }
    }
}
