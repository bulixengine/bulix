package com.nishiyu.enderframelib.core.kernel.gpu.rhi;

/**
 * テクスチャ（描画先にもなる）。画素は左上原点・事前乗算アルファ。
 *
 * <p><b>物理寸法と使う範囲</b>（M9-2H。計画書 §1.3 決定 DI）: {@link #width}・{@link #height} は確保した物理寸法。描画先・鋏・領域の座標と
 * ビューポートは、使う範囲 {@link #usedWidth}×{@link #usedHeight} の大きさのテクスチャとして扱う（既定は物理寸法の全部）。使う範囲は
 * テクスチャの API の原点の側に置く（GL は下端、Vulkan は上端）ので、描画先の画素の位置 {@code gl_FragCoord} は使う範囲の画素の位置で、
 * それを物理寸法で割ればどの API でも同じ画素を引く。使う範囲の外の画素は前に使ったときの中身のままで、読む側が引かない。</p>
 */
public interface GpuTexture extends AutoCloseable {
    /** 物理寸法の幅。 */
    int width();

    /** 物理寸法の高さ。 */
    int height();

    TextureFormat format();

    /** 使う範囲の幅（{@link #use}。既定は物理寸法）。 */
    default int usedWidth() {
        return width();
    }

    /** 使う範囲の高さ（{@link #use}。既定は物理寸法）。 */
    default int usedHeight() {
        return height();
    }

    /**
     * 使う範囲を {@code w}×{@code h}（1 以上・物理寸法以下）にする（作業用の層を別の大きさで使い回す。中身は変えない）。以後の命令は
     * この大きさのテクスチャとして記録する（記録済みの命令は変わらない）。使う範囲を変えられない実装は物理寸法と同じ大きさだけを受け取る。
     */
    default void use(int w, int h) {
        if (w != width() || h != height()) throw new UnsupportedOperationException("使う範囲を変えられないテクスチャ: " + w + "x" + h);
    }

    @Override
    void close();

    /** {@link #use} の引数を確かめる（実装の共通の検査）。 */
    static void checkUse(GpuTexture t, int w, int h) {
        if (w < 1 || h < 1 || w > t.width() || h > t.height()) {
            throw new IllegalArgumentException("使う範囲が物理寸法の外: " + w + "x" + h + " in " + t.width() + "x" + t.height());
        }
    }
}
