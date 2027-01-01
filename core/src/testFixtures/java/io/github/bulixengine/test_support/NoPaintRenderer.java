package io.github.bulixengine.test_support;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;

/** 何も描かない描画器。スタイル・配置・シーンまでの仕事だけを進めたい試験と計測が使う。画素は無い。 */
public final class NoPaintRenderer implements RenderBackend {
    @Override
    public void render(PreparedFrame frame) { }

    @Override
    public Pixmap pixmap() { throw new UnsupportedOperationException("何も描かない描画器に画素は無い"); }

    @Override
    public float devicePixelRatio() { return 1f; }
}
