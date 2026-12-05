package com.nishiyu.enderframelib.core.paint.gl.lwjgl;

import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;

/**
 * LWJGL（GLFW + OpenGL 3.2 core）で GL の描画器 {@link GlRenderBackend} を作る工場（計画書 §3.8 M6c ③・M6d）。窓なしの描画（見えない窓の
 * コンテキスト）・窓に出す描画・ホストの GLFW の窓とコンテキストを共有する描画（MOD）の 3 つ。
 */
public final class LwjglGl {
    private LwjglGl() {}

    /** 窓なしで {@code cssW × cssH} を描く（倍率 1）。 */
    public static GlRenderBackend backend(int cssW, int cssH) {
        return backend(cssW, cssH, 1f, false, "EnderFrame", false);
    }

    /** 窓なしで {@code cssW × cssH} を倍率 {@code devicePixelRatio} の画素で描く。 */
    public static GlRenderBackend backend(int cssW, int cssH, float devicePixelRatio) {
        return backend(cssW, cssH, devicePixelRatio, false, "EnderFrame", false);
    }

    /** {@code visible} なら窓に出す（題 {@code title}・大きさは変えられない）。 */
    public static GlRenderBackend backend(int cssW, int cssH, float devicePixelRatio, boolean visible, String title) {
        return backend(cssW, cssH, devicePixelRatio, visible, title, false);
    }

    /** {@code visible} なら窓に出す（題 {@code title}・{@code resizable} で枠のドラッグと最大化を許す）。 */
    public static GlRenderBackend backend(int cssW, int cssH, float devicePixelRatio, boolean visible, String title, boolean resizable) {
        return create(cssW, cssH, devicePixelRatio, visible, title, 0L, resizable);
    }

    /** ホストの GLFW の窓 {@code hostWindow} のコンテキストと物を共有して描く（窓は持たない。MOD）。 */
    public static GlRenderBackend sharedWith(long hostWindow, int cssW, int cssH, float devicePixelRatio) {
        if (hostWindow == 0L) throw new IllegalArgumentException("hostWindow is null");
        return create(cssW, cssH, devicePixelRatio, false, "EnderFrame", hostWindow, false);
    }

    private static GlRenderBackend create(int cssW, int cssH, float dpr, boolean visible, String title, long shareWith, boolean resizable) {
        if (!(dpr > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        int widthPx = Math.max(1, Math.round(cssW * dpr));
        int heightPx = Math.max(1, Math.round(cssH * dpr));
        return new GlRenderBackend(new GlfwGlPlatform(widthPx, heightPx, dpr, visible, title, shareWith, resizable), cssW, cssH, dpr);
    }
}
