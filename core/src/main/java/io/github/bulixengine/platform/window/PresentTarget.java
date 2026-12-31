package io.github.bulixengine.platform.window;

import io.github.bulixengine.platform.gpu.GpuSurface;
import org.jetbrains.annotations.ApiStatus;

/**
 * 窓へ出す描画先（計画書 §3.8 BX-259 ①、BX-365A で装置の契約にした）。窓の系はどう出すかだけを持ち、描画器はエンジンが作る:
 * GPU で窓の面へ直に描くもの（{@link #surface()} の面の上にエンジンが描画器を載せ、面の {@link GpuSurface#present} で出す）と、CPU で
 * 描いた画素を窓へ写すもの（{@link #software}。エンジンが描いた事前乗算 ARGB を {@link #blit} で受ける）がある。
 * 窓の実装が作って持ち、窓と一緒に閉じる。窓を開いたスレッドだけが触る。
 */
@ApiStatus.AvailableSince("2.0")
public interface PresentTarget extends AutoCloseable {
    /** 描き方の種類。 */
    enum Kind { SOFTWARE, GPU }

    Kind kind();

    /**
     * {@link Kind#GPU}: エンジンが描画器を載せる窓の面（窓の大きさは面が提示のときに合わせる）。エンジンは描画器を閉じるときに面を閉じる。
     * {@link Kind#SOFTWARE} は {@code null}。
     */
    GpuSurface surface();

    /** {@link Kind#SOFTWARE}: 描いた画素（事前乗算 ARGB・行は上から、{@code width × height}）を窓へ写す。次の写しまで窓が持ってよい。 */
    default void blit(int[] argb, int width, int height) {
        throw new UnsupportedOperationException("GPU の描画先は画素を受けない");
    }

    /** 描画先の資源を消す（GPU の面はエンジンの描画器が先に閉じている）。 */
    @Override
    void close();

    /** CPU で描いた画素を {@code blit} で窓へ写す描画先。 */
    static PresentTarget software(Blit blit) {
        return new PresentTarget() {
            @Override public Kind kind() { return Kind.SOFTWARE; }
            @Override public GpuSurface surface() { return null; }
            @Override public void blit(int[] argb, int width, int height) { blit.blit(argb, width, height); }
            @Override public void close() { }
        };
    }

    /** 画素を窓へ写す口（{@code argb} は {@code width × height}。次の写しまで窓が持ってよい）。 */
    @FunctionalInterface
    interface Blit {
        void blit(int[] argb, int width, int height);
    }
}
