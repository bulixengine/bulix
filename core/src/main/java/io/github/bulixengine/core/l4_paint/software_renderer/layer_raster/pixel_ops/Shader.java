package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

/** 局所座標 {@code (lx, ly)} の事前乗算の色。0 は何も塗らない。 */
@FunctionalInterface
public interface Shader {
    int shade(float lx, float ly);
}
