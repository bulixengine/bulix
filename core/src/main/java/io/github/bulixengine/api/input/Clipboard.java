package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * クリップボード（テキスト欄の Ctrl+C / X / V が使う）。窓の系は自分の窓のクリップボードを {@link io.github.bulixengine.spi.window.PlatformWindow#clipboard() PlatformWindow#clipboard()} で渡し、
 * ビューを埋め込むホストは {@code view.input().setClipboard} で本物のクリップボードへつなぐ。既定はビューごとのメモリ内（{@link #inMemory()}）。
 * BX-365A で旧 {@code host.SurfaceClipboard} と窓の系の内部の口を 1 つにした。
 */
@ApiStatus.AvailableSince("2.0")
public interface Clipboard {

    /** 現在の文字列。無ければ空文字。 */
    String get();

    void set(String text);

    /** メモリ内だけのクリップボード（呼ぶたびに新しいもの。{@code null} を置くと空文字）。 */
    static Clipboard inMemory() {
        return new Clipboard() {
            private String held = "";

            @Override
            public String get() {
                return held;
            }

            @Override
            public void set(String text) {
                held = text != null ? text : "";
            }
        };
    }
}
