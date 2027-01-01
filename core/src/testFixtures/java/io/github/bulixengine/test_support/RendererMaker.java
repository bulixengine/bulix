package io.github.bulixengine.test_support;

import io.github.bulixengine.core.l4_paint.RenderBackend;

/** 描画器を作る口（幅・高さは CSS px、{@code dpr} は画素比）。 */
@FunctionalInterface
public interface RendererMaker {
    RenderBackend make(int width, int height, float dpr);
}
