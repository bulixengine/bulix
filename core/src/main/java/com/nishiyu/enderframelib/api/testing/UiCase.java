package com.nishiyu.enderframelib.api.testing;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.WebViewSurface;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.ApiStatus;

/**
 * 比べる 1 つの版: 文書・面の大きさ・Java の配線（イベントの登録・状態の結び付け）・面の組み立ての指定。
 * 面は必ず時刻を注入する面（{@link EnderEngine.Builder#manualTime}）で、既定は OS の書体を使わない（環境に依らない画素。
 * {@code options} で {@code systemFonts(true)} にできる）・白の背景・CPU の描画。
 *
 * @param html    文書
 * @param width   面の幅（CSS px）
 * @param height  面の高さ（CSS px）
 * @param setup   開いた直後に 1 回呼ぶ配線（最初のフレームの前）
 * @param options 面の組み立ての指定（書体・画像の出所など）
 */
@ApiStatus.Experimental
public record UiCase(String html, int width, int height, Consumer<WebViewSurface> setup, UnaryOperator<EnderEngine.Builder> options) {

    public UiCase {
        Objects.requireNonNull(html, "html");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size must be positive");
        Objects.requireNonNull(setup, "setup");
        Objects.requireNonNull(options, "options");
    }

    /** 800×600・配線なしの版。 */
    public static UiCase of(String html) {
        return new UiCase(html, 800, 600, s -> { }, UnaryOperator.identity());
    }

    public UiCase size(int widthCss, int heightCss) {
        return new UiCase(html, widthCss, heightCss, setup, options);
    }

    /** 開いた直後の配線を差し替える。 */
    public UiCase setup(Consumer<WebViewSurface> wiring) {
        return new UiCase(html, width, height, wiring, options);
    }

    /** 面の組み立ての指定を差し替える。 */
    public UiCase options(UnaryOperator<EnderEngine.Builder> builderOptions) {
        return new UiCase(html, width, height, setup, builderOptions);
    }

    /** 面を開いて配線する（呼び出し側が閉じる）。 */
    WebViewSurface open() {
        EnderEngine.Builder b = EnderEngine.html(html).size(width, height).systemFonts(false).clearColor(0xFFFFFFFF);
        WebViewSurface s = options.apply(b).manualTime().build();
        try {
            setup.accept(s);
            return s;
        } catch (RuntimeException e) {
            s.close();
            throw e;
        }
    }
}
