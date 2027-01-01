package io.github.bulixengine.core.l5_host.scene3d_api.scene_assets;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.material.Texture;
import java.io.IOException;

/** 1 つの場面の形・材質・画像の取っ手（番号ごとに 1 つ。取っ手の表も中身も世界の {@code GeometryPool}・{@code MaterialPool} が持つ）。 */
public final class SceneAssets {
    /** 1 枚の画像の画素の上限。 */
    private static final long MAX_TEXTURE_PIXELS = 4096L * 4096L;

    final Scene3DWorld world;

    public SceneAssets(Scene3DWorld world) {
        this.world = world;
    }

    // ---------------------------------------------------------------- 形

    public GeometryImpl geometry(int meshId) {
        GeometryPool pool = world.geometry();
        if (pool.facade(meshId) == null) pool.facade(meshId, new GeometryImpl(world.ref(), meshId));
        return (GeometryImpl) pool.facade(meshId);
    }

    public BufferGeometry shape(MeshHandle mesh) { return geometry(mesh.meshId()); }

    /** 形を世界へ入れて（まだなら）、その番号を返す。 */
    public int meshId(BufferGeometry geometry) {
        if (!(geometry instanceof GeometryImpl g) || g.world != world.ref()) throw new IllegalArgumentException("別の場面の形");
        return g.use();
    }

    // ---------------------------------------------------------------- 材質と画像

    public MaterialImpl material(int materialId) {
        MaterialPool pool = world.materials();
        if (pool.facade(materialId) == null) pool.facade(materialId, new MaterialImpl(world.ref(), materialId));
        return (MaterialImpl) pool.facade(materialId);
    }

    public int materialId(Material material) {
        if (!(material instanceof MaterialImpl m) || m.world != world.ref()) throw new IllegalArgumentException("別の場面の材質");
        return m.id();
    }

    public Texture texture(int width, int height, int[] argb) {
        if (width <= 0 || height <= 0 || (long) width * height > MAX_TEXTURE_PIXELS || argb.length != width * height) {
            throw new IllegalArgumentException("texture " + width + "x" + height + " (" + argb.length + " pixels)");
        }
        return TextureImpl.of(world, new Texture3D(width, height, argb));
    }

    public Texture texture(byte[] encoded) {
        DecodedBitmap b;
        try {
            b = ImageDecoder.standard().decode(encoded);
        } catch (IOException | RuntimeException e) {
            throw new IllegalArgumentException("cannot decode the image", e);
        }
        if (b == null) throw new IllegalArgumentException("cannot decode the image");
        return texture(b.width(), b.height(), b.argb());
    }
}
