package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.RenderBackend;

/**
 * 窓へ出す描画先（計画書 §3.8 M6c ①）: 描画器 {@link #backend()} に描いたフレームを {@link #present()} で窓へ出す。
 * CPU で描いて画素を窓へ写すもの（{@link #software}）と、GPU で窓の面へ直に描くもの（LWJGL のモジュールの GL ほか）がある。
 * 窓の実装が作って持ち、窓と一緒に閉じる。窓を開いたスレッドだけが触る。
 */
public interface PresentTarget extends AutoCloseable {
    /** 描き方の種類。 */
    enum Kind { SOFTWARE, GPU }

    Kind kind();

    /** 今の描画器（{@link #resize} で作り直すことがあるので、描くたびに読む）。 */
    RenderBackend backend();

    /** 描画先を {@code cssW × cssH} CSS px・倍率 {@code scale} にする。 */
    void resize(int cssW, int cssH, float scale);

    /** 最後に描いたフレームを窓へ出す。 */
    void present();

    @Override
    void close();

    /** CPU の描画器で描き、画素（事前乗算 ARGB・行は上から）を {@code blit} で窓へ写す描画先。 */
    static PresentTarget software(int cssW, int cssH, float scale, WindowSpec spec, Blit blit) {
        return new SoftwarePresent(cssW, cssH, scale, spec, blit);
    }

    /** 画素を窓へ写す口（{@code argb} は {@code width × height}。次の写しまで窓が持ってよい）。 */
    @FunctionalInterface
    interface Blit {
        void blit(int[] argb, int width, int height);
    }
}
