package io.github.bulixengine.core.l5_host.scene3d_api.scene_assets;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.core.l1_base.scene3d.material.TextureSlot;
import io.github.bulixengine.api.scene3d.material.Texture;
import io.github.bulixengine.api.scene3d.material.TextureFilter;

/** {@link Texture} の実装: 大きさと引き方だけを持ち、画素は場面から借りる（場面が終われば、取っ手が残っていても消える）。 */
final class TextureImpl implements Texture {
    final Lease<Scene3DWorld> world;
    private final int width, height, mipmapLevels;
    private final TextureFilter filter;
    /** 画像の持ち場（捨てたら null）。 */
    private Lease<TextureSlot> slot;

    private TextureImpl(Lease<Scene3DWorld> world, Lease<TextureSlot> slot, Texture3D image) {
        this.world = world;
        this.slot = slot;
        this.width = image.width();
        this.height = image.height();
        this.mipmapLevels = image.levels() - 1;
        this.filter = image.isNearest() ? TextureFilter.NEAREST : TextureFilter.LINEAR;
    }

    static TextureImpl of(Scene3DWorld world, Texture3D image) { return new TextureImpl(world.ref(), world.lend(image.slot()), image); }

    /** 持ち場（場面が終わっている・捨てたなら {@code IllegalStateException}）。 */
    private TextureSlot slot() {
        TextureSlot live = slot == null ? null : slot.get();
        if (live == null || live.isDisposed()) throw new IllegalStateException("捨てた画像");
        return live;
    }

    /** 今の中身。 */
    Texture3D image() { return slot().now(); }

    /** 画像 {@code image}（どの版でもよい）の取っ手か。 */
    boolean shows(Texture3D image) { return slot != null && slot.orNull() == image.slot(); }

    @Override public int getWidth() { return width; }

    @Override public int getHeight() { return height; }

    @Override public TextureFilter getFilter() { return filter; }

    @Override
    public Texture withFilter(TextureFilter next) {
        return next == filter ? this : of(world.get(), image().nearest(next == TextureFilter.NEAREST));
    }

    @Override public int getMipmapLevels() { return mipmapLevels; }

    @Override
    public Texture withMipmaps(int levels) {
        if (levels < 0) throw new IllegalArgumentException("levels: " + levels);
        Texture3D now = image(), next = now.mipmaps(levels);
        return next == now ? this : of(world.get(), next);
    }

    @Override
    public void update(int x, int y, int width, int height, int[] argb) {
        TextureSlot live = slot();
        if (x < 0 || y < 0 || width < 1 || height < 1 || width > this.width - x || height > this.height - y || argb.length != width * height) {
            throw new IllegalArgumentException("update " + x + "," + y + " " + width + "x" + height + " (" + argb.length + " pixels) of " + this.width + "x" + this.height);
        }
        world.get().updateTexture(live, x, y, width, height, argb);
    }

    @Override
    public void dispose() {
        TextureSlot live = slot == null ? null : slot.orNull();
        slot = null;
        if (live != null && !live.isDisposed()) world.get().disposeTexture(live);
    }
}
