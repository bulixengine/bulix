package io.github.bulixengine.core.l4_paint.software.raster;

/** 局所座標 {@code (lx, ly)} の事前乗算の色。0 は何も塗らない。 */
@FunctionalInterface
interface Shader {
    int shade(float lx, float ly);
}
