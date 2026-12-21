/**
 * OpenGL 3.2 の描画器（{@code bulix-gl}）。GL の口 {@code GlApi} だけを呼び、ネイティブの束縛を持たない。利用者が直に使う型は無く、
 * 描画器のパッケージは GL の口を実装するモジュール（LWJGL 版と FFM 版のデスクトップ）にだけ出す（計画書 PUBLIC_API_DESIGN の M6f-7H-4）。
 */
module io.github.bulixengine.gl {
    requires io.github.bulixengine.core;

    exports io.github.bulixengine.gl to io.github.bulixengine.lwjgl, io.github.bulixengine.desktop;
}
