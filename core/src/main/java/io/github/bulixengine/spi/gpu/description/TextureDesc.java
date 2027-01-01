package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;

/**
 * テクスチャの記述。
 *
 * @param mipLevels 縮小した画像も含めた段の数（1 なら元の大きさだけ）。段 {@code k} の大きさは、元を {@code 2^k} で割って切り捨てた値（1 以上）。
 *                  2 以上なら、読むときに 2 つの段の間を混ぜる。中身は段ごとに {@link io.github.bulixengine.spi.gpu.GpuFrame#upload GpuFrame#upload} で入れる
 */
@ApiStatus.AvailableSince("2.0")
public record TextureDesc(int width, int height, TextureFormat format, boolean renderTarget, int samples, FilterMode filter, int mipLevels) {
    public TextureDesc {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size: " + width + "x" + height);
        if (samples < 1) throw new IllegalArgumentException("samples: " + samples);
        if (format == TextureFormat.RGBA8_SRGB && (renderTarget || samples > 1)) throw new IllegalArgumentException("RGBA8_SRGB は描画先にできない");
        if (mipLevels < 1 || mipLevels > maxMipLevels(width, height)) throw new IllegalArgumentException("mipLevels: " + mipLevels);
        if (mipLevels > 1 && (renderTarget || samples > 1)) throw new IllegalArgumentException("描画先は 1 段だけ");
        if (filter == null) filter = FilterMode.NEAREST;
    }

    public TextureDesc(int width, int height, TextureFormat format, boolean renderTarget, int samples, FilterMode filter) {
        this(width, height, format, renderTarget, samples, filter, 1);
    }

    /** {@code w}×{@code h} の画像に作れる段の数（1×1 まで）。 */
    public static int maxMipLevels(int w, int h) { return 32 - Integer.numberOfLeadingZeros(Math.max(w, h)); }

    public TextureDesc(int width, int height, TextureFormat format, boolean renderTarget, int samples) {
        this(width, height, format, renderTarget, samples, FilterMode.NEAREST);
    }

    public static TextureDesc rgba8(int w, int h, boolean renderTarget) {
        return new TextureDesc(w, h, TextureFormat.RGBA8, renderTarget, 1, FilterMode.NEAREST);
    }

    public static TextureDesc rgba8Linear(int w, int h, boolean renderTarget) {
        return new TextureDesc(w, h, TextureFormat.RGBA8, renderTarget, 1, FilterMode.LINEAR);
    }

    public static TextureDesc r8(int w, int h) {
        return new TextureDesc(w, h, TextureFormat.R8, false, 1, FilterMode.NEAREST);
    }
}
