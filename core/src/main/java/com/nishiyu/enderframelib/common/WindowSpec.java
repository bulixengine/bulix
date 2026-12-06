package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;

/**
 * 開く窓の求め（計画書 §3.8 M6c ①）。{@code width}・{@code height} は CSS px（窓の実装が倍率を掛けた画素で開く）。
 * {@code clearColor} は描画先の地の色（ARGB）、{@code images} は描画先の画像の読み方（{@code null} なら描画先の既定）。
 */
public record WindowSpec(String title, int width, int height, boolean resizable, boolean visible, int clearColor,
                         ImageProvider.Web images) {
    public WindowSpec {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("窓の大きさは正: " + width + "x" + height);
        if (title == null) title = "EnderFrameLib";
    }

    /** 題 {@code title}・{@code width × height} CSS px・大きさを変えられる・見える・白地の窓。 */
    public static WindowSpec of(String title, int width, int height) {
        return new WindowSpec(title, width, height, true, true, 0xFFFFFFFF, null);
    }

    public WindowSpec resizable(boolean on) {
        return new WindowSpec(title, width, height, on, visible, clearColor, images);
    }

    public WindowSpec visible(boolean on) {
        return new WindowSpec(title, width, height, resizable, on, clearColor, images);
    }

    public WindowSpec clearColor(int argb) {
        return new WindowSpec(title, width, height, resizable, visible, argb, images);
    }

    public WindowSpec images(ImageProvider.Web provider) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, provider);
    }
}
