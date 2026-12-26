package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.kernel.Lease;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.TextureFilter;

/** {@link Texture} の実装: 大きさと引き方だけを持ち、画素は場面から借りる（場面が終われば、取っ手が残っていても消える）。 */
final class TextureImpl implements Texture {
    final Lease<Scene3DWorld> world;
    private final int width, height;
    private final TextureFilter filter;
    /** 画素（捨てたら null）。 */
    private Lease<Texture3D> pixels;

    private TextureImpl(Lease<Scene3DWorld> world, Lease<Texture3D> pixels, int width, int height, TextureFilter filter) {
        this.world = world;
        this.pixels = pixels;
        this.width = width;
        this.height = height;
        this.filter = filter;
    }

    static TextureImpl of(Scene3DWorld world, Texture3D image) {
        return new TextureImpl(world.ref(), world.lend(image), image.width(), image.height(), image.isNearest() ? TextureFilter.NEAREST : TextureFilter.LINEAR);
    }

    /** 画素（場面が終わっている・捨てたなら {@link IllegalStateException}）。 */
    Texture3D image() {
        Texture3D image = pixels == null ? null : pixels.get();
        if (image == null || image.isDisposed()) throw new IllegalStateException("捨てた画像");
        return image;
    }

    /** 画素 {@code image} の取っ手か。 */
    boolean shows(Texture3D image) { return pixels != null && pixels.orNull() == image; }

    @Override public int getWidth() { return width; }

    @Override public int getHeight() { return height; }

    @Override public TextureFilter getFilter() { return filter; }

    @Override
    public Texture withFilter(TextureFilter next) {
        return next == filter ? this : of(world.get(), image().nearest(next == TextureFilter.NEAREST));
    }

    @Override
    public void dispose() {
        Texture3D image = pixels == null ? null : pixels.orNull();
        pixels = null;
        if (image != null && !image.isDisposed()) world.get().disposeTexture(image);
    }
}
