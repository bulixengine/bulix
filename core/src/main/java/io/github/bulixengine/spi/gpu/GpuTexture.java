package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import org.jetbrains.annotations.ApiStatus;

/**
 * テクスチャ（描画先にもなる）。画素は左上原点・事前乗算アルファ。
 *
 * <p><b>物理寸法と使う範囲</b>（BX-313H。計画書 §1.3 決定 DI）: {@link #width}・{@link #height} は確保した物理寸法。描画先・鋏・領域の座標と
 * ビューポートは、使う範囲 {@link #usedWidth}×{@link #usedHeight} の大きさのテクスチャとして扱う（既定は物理寸法の全部）。使う範囲は
 * テクスチャの API の原点の側に置く（GL は下端、Vulkan は上端）ので、描画先の画素の位置 {@code gl_FragCoord} は使う範囲の画素の位置で、
 * それを物理寸法で割ればどの API でも同じ画素を引く。使う範囲の外の画素は前に使ったときの中身のままで、読む側が引かない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuTexture extends AutoCloseable {
    /** 物理寸法の幅。 */
    int width();

    /** 物理寸法の高さ。 */
    int height();

    TextureFormat format();

    /** 段の数（{@link TextureDesc#mipLevels}）。 */
    default int mipLevels() {
        return 1;
    }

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

    /**
     * 内容を読み書き（{@code writePixels}・{@code readPixels}）できる形式か確かめる: RGBA8・RGBA8_SRGB・R8 の単一サンプルだけ（実装の共通の検査。
     * BX-357 B5）。{@code samples} は実装が持つサンプル数。
     */
    static void checkContent(GpuTexture t, int samples) {
        TextureFormat f = t.format();
        if ((f != TextureFormat.RGBA8 && f != TextureFormat.RGBA8_SRGB && f != TextureFormat.R8) || samples > 1) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + f);
        }
    }

    /** {@link GpuDevice#createImage} の引数を確かめ、中身のバイトを返す（実装の共通の検査）。 */
    static int checkImage(TextureDesc desc, java.nio.ByteBuffer pixels) {
        if (desc.format() != TextureFormat.RGBA8 && desc.format() != TextureFormat.RGBA8_SRGB || desc.samples() > 1 || desc.renderTarget() || desc.mipLevels() > 1) {
            throw new IllegalArgumentException("書き換えない画像にできない: " + desc);
        }
        int bytes = Math.multiplyExact(Math.multiplyExact(desc.width(), desc.height()), 4);
        if (pixels.remaining() < bytes) throw new IllegalArgumentException("画素が足りない: " + pixels.remaining() + " < " + bytes);
        return bytes;
    }

    /** コピー・MSAA の解決の元にできる形式か確かめる。形式を問わない画素の移動なので、内容を読み書きできない RGBA16F（3D の HDR）も通す。 */
    static void checkCopyable(GpuTexture t) {
        TextureFormat f = t.format();
        if (f != TextureFormat.RGBA8 && f != TextureFormat.RGBA8_SRGB && f != TextureFormat.R8 && f != TextureFormat.RGBA16F) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + f);
        }
    }

    /** 領域 {@code (x, y, w, h)} が使う範囲（{@link #usedWidth}×{@link #usedHeight}。物理寸法ではない）の中か確かめる。 */
    static void checkRegion(GpuTexture t, int x, int y, int w, int h) {
        int uw = t.usedWidth(), uh = t.usedHeight();
        if (x < 0 || y < 0 || w < 0 || h < 0 || x + w > uw || y + h > uh) {
            throw new IllegalArgumentException("領域がテクスチャの外: " + x + "," + y + " " + w + "x" + h + " in " + uw + "x" + uh);
        }
    }

    /** 段 {@code level} の領域を確かめる（段 0 は {@link #checkRegion(GpuTexture, int, int, int, int)} と同じ）。 */
    static void checkRegion(GpuTexture t, int level, int x, int y, int w, int h) {
        if (level < 0 || level >= t.mipLevels()) throw new IllegalArgumentException("無い段: " + level + " / " + t.mipLevels());
        if (level == 0) {
            checkRegion(t, x, y, w, h);
            return;
        }
        int lw = Math.max(1, t.width() >> level), lh = Math.max(1, t.height() >> level);
        if (x < 0 || y < 0 || w < 0 || h < 0 || x + w > lw || y + h > lh) {
            throw new IllegalArgumentException("領域が段 " + level + " の外: " + x + "," + y + " " + w + "x" + h + " in " + lw + "x" + lh);
        }
    }

    /** {@link #use} の引数を確かめる（実装の共通の検査）。 */
    static void checkUse(GpuTexture t, int w, int h) {
        if (w < 1 || h < 1 || w > t.width() || h > t.height()) {
            throw new IllegalArgumentException("使う範囲が物理寸法の外: " + w + "x" + h + " in " + t.width() + "x" + t.height());
        }
    }
}
