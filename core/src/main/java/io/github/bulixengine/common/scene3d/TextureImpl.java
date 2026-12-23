package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.MaterialPool;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.extension.scene3d.Texture;

/** {@link Texture} の実装（{@code owner} は属する場面の材質の表）。 */
record TextureImpl(MaterialPool owner, Texture3D image) implements Texture {
    @Override public int getWidth() { return image.width(); }

    @Override public int getHeight() { return image.height(); }
}
