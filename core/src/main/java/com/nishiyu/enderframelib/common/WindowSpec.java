package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;

/**
 * 開く窓の求め（計画書 §3.8 M6c ①③）。{@code width}・{@code height} は CSS px（窓の実装が倍率を掛けた画素で開く）。
 * {@code clearColor} は描画先の地の色（ARGB）、{@code images} は描画先の画像の読み方（{@code null} なら描画先の既定）、
 * {@code render} は描き方の選び（{@link Render}）、{@code decorated} は OS の枠と題の棒を付けるか（偽なら窓の全面が頁で、題の棒は頁が
 * {@code app-region: drag} で描く。大きさを変えられる窓は縁で大きさを変えられる。M6c ②。枠なしを描けない窓の系は枠を付ける）。
 */
public record WindowSpec(String title, int width, int height, boolean resizable, boolean visible, int clearColor,
                         ImageProvider.Web images, Render render, boolean decorated) {
    /** 描き方の選び。 */
    public enum Render {
        /** GPU で描けるならそうし、描画先を作れなければ CPU で描く（既定）。 */
        AUTO,
        /** CPU で描いて画素を窓へ写す（GPU で描けない窓の系は開かない）。 */
        SOFTWARE,
        /** GPU（OpenGL 3.2）で描く（描画先を作れなければ開かない）。 */
        GPU,
        /** Vulkan 1.1 で描く（Win32 の窓と {@code :core-vulkan}。描画先を作れなければ開かない。計画書 §3.8 M6c ⑤）。 */
        VULKAN
    }

    public WindowSpec {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("窓の大きさは正: " + width + "x" + height);
        if (title == null) title = "EnderFrameLib";
        if (render == null) render = Render.AUTO;
    }

    /** 題 {@code title}・{@code width × height} CSS px・大きさを変えられる・見える・白地・描き方は {@link Render#AUTO}・枠つきの窓。 */
    public static WindowSpec of(String title, int width, int height) {
        return new WindowSpec(title, width, height, true, true, 0xFFFFFFFF, null, Render.AUTO, true);
    }

    public WindowSpec resizable(boolean on) {
        return new WindowSpec(title, width, height, on, visible, clearColor, images, render, decorated);
    }

    public WindowSpec visible(boolean on) {
        return new WindowSpec(title, width, height, resizable, on, clearColor, images, render, decorated);
    }

    public WindowSpec clearColor(int argb) {
        return new WindowSpec(title, width, height, resizable, visible, argb, images, render, decorated);
    }

    public WindowSpec images(ImageProvider.Web provider) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, provider, render, decorated);
    }

    public WindowSpec render(Render how) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, images, how, decorated);
    }

    public WindowSpec decorated(boolean on) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, images, render, on);
    }
}
