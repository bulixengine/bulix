package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.kernel.Lease;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.TextureFilter;

/** {@link Texture} の実装: 大きさと引き方だけを持ち、画素は場面から借りる（場面が終われば、取っ手が残っていても消える）。 */
record TextureImpl(Lease<Scene3DWorld> world, Lease<Texture3D> pixels, int width, int height, TextureFilter filter) implements Texture {
    static TextureImpl of(Scene3DWorld world, Texture3D image) {
        return new TextureImpl(world.ref(), world.lend(image), image.width(), image.height(), image.isNearest() ? TextureFilter.NEAREST : TextureFilter.LINEAR);
    }

    /** 画素（場面が終わっていれば {@link IllegalStateException}）。 */
    Texture3D image() { return pixels.get(); }

    @Override public int getWidth() { return width; }

    @Override public int getHeight() { return height; }

    @Override public TextureFilter getFilter() { return filter; }

    @Override
    public Texture withFilter(TextureFilter next) {
        return next == filter ? this : of(world.get(), image().nearest(next == TextureFilter.NEAREST));
    }
}
