package io.github.bulixengine.spi.window;

import org.jetbrains.annotations.ApiStatus;

/**
 * 開く窓の求め（計画書 §3.8 BX-259 ①③）。{@code width}・{@code height} は CSS px（窓の実装が倍率を掛けた画素で開く）。
 * {@code clearColor} は描画先の地の色（ARGB。エンジンの描画器が塗る）、
 * {@code render} は描き方の選び（{@link Render}）、{@code decorated} は OS の枠と題の棒を付けるか（偽なら窓の全面が頁で、題の棒は頁が
 * {@code app-region: drag} で描く。大きさを変えられる窓は縁で大きさを変えられる。BX-259 ②。枠なしを描けない窓の系は枠を付ける）。
 * 不変の値で、{@link #of} から始めて {@code spec.visible(false)} のように 1 つずつ替える（項目は後の版で増えるので record にしない。BX-374）。
 */
@ApiStatus.AvailableSince("2.0")
public final class WindowSpec {
    /** 描き方の選び。 */
    public enum Render {
        /**
         * GPU で描けるならそうし、描画先を作れなければ CPU で描く（既定）。後から替えられる窓の系（{@link WindowSystem#gpuUpgrade()}）では、エンジンは
         * CPU で開いて先に見せ、GPU の用意が済んだら替える（BX-407C）。
         */
        AUTO,
        /** CPU で描いて画素を窓へ写す（GPU で描けない窓の系は開かない）。 */
        SOFTWARE,
        /** GPU（OpenGL 3.2）で描く（描画先を作れなければ開かない）。 */
        GPU,
        /** Vulkan 1.1 で描く（Win32 の窓と {@code :core-vulkan}。描画先を作れなければ開かない。計画書 §3.8 BX-259 ⑤）。 */
        VULKAN
    }

    private final String title;
    private final int width;
    private final int height;
    private final boolean resizable;
    private final boolean visible;
    private final int clearColor;
    private final Render render;
    private final boolean decorated;

    private WindowSpec(String title, int width, int height, boolean resizable, boolean visible, int clearColor, Render render, boolean decorated) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("窓の大きさは正: " + width + "x" + height);
        this.title = title == null ? "Bulix" : title;
        this.width = width;
        this.height = height;
        this.resizable = resizable;
        this.visible = visible;
        this.clearColor = clearColor;
        this.render = render == null ? Render.AUTO : render;
        this.decorated = decorated;
    }

    public String title() { return title; }

    public int width() { return width; }

    public int height() { return height; }

    public boolean resizable() { return resizable; }

    public boolean visible() { return visible; }

    public int clearColor() { return clearColor; }

    public Render render() { return render; }

    public boolean decorated() { return decorated; }

    /** 題 {@code title}・{@code width × height} CSS px・大きさを変えられる・見える・白地・描き方は {@link Render#AUTO}・枠つきの窓。 */
    public static WindowSpec of(String title, int width, int height) {
        return new WindowSpec(title, width, height, true, true, 0xFFFFFFFF, Render.AUTO, true);
    }

    public WindowSpec resizable(boolean on) {
        return new WindowSpec(title, width, height, on, visible, clearColor, render, decorated);
    }

    public WindowSpec visible(boolean on) {
        return new WindowSpec(title, width, height, resizable, on, clearColor, render, decorated);
    }

    public WindowSpec clearColor(int argb) {
        return new WindowSpec(title, width, height, resizable, visible, argb, render, decorated);
    }

    public WindowSpec render(Render how) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, how, decorated);
    }

    public WindowSpec decorated(boolean on) {
        return new WindowSpec(title, width, height, resizable, visible, clearColor, render, on);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof WindowSpec s && title.equals(s.title) && width == s.width && height == s.height && resizable == s.resizable
                && visible == s.visible && clearColor == s.clearColor && render == s.render && decorated == s.decorated;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(title, width, height, resizable, visible, clearColor, render, decorated);
    }

    @Override
    public String toString() {
        return "WindowSpec[" + title + " " + width + "x" + height + ", resizable=" + resizable + ", visible=" + visible
                + ", clearColor=#" + Integer.toHexString(clearColor) + ", render=" + render + ", decorated=" + decorated + "]";
    }
}
