package io.github.bulixengine.core.l1_base.raster.image_decoding;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.LinkedHashMap;
import java.util.Map;

/** 画素と版。版が変わったらテクスチャを上げ直す。 */
public record RasterImageEntry(Pixmap pixmap, long version) {}
