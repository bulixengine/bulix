package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.raster.DecodedBitmap;
import io.github.bulixengine.core.raster.ImageDecoder;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Texture;
import java.io.IOException;
import java.util.Arrays;

/** 1 つの場面の形・材質・画像の取っ手（番号ごとに 1 つ。中身は世界の {@code GeometryPool}・{@code MaterialPool} が持つ）。 */
final class SceneAssets {
    /** 1 枚の画像の画素の上限。 */
    private static final long MAX_TEXTURE_PIXELS = 4096L * 4096L;

    final Scene3DWorld world;
    private GeometryImpl[] geometries = {};
    private MaterialImpl[] materials = {};

    SceneAssets(Scene3DWorld world) {
        this.world = world;
    }

    // ---------------------------------------------------------------- 形

    GeometryImpl geometry(int meshId) {
        if (meshId >= geometries.length) geometries = Arrays.copyOf(geometries, Math.max(meshId + 1, geometries.length * 2));
        if (geometries[meshId] == null) geometries[meshId] = new GeometryImpl(world.geometry(), world.geometry().mesh(meshId));
        return geometries[meshId];
    }

    BufferGeometry empty() {
        return new GeometryImpl(world.geometry(), null);
    }

    BufferGeometry shape(MeshHandle mesh) {
        return geometry(mesh.meshId());
    }

    /** 形を世界へ入れて（まだなら）、その番号を返す。 */
    int meshId(BufferGeometry geometry) {
        if (!(geometry instanceof GeometryImpl g) || g.owner != world.geometry()) throw new IllegalArgumentException("別の場面の形");
        boolean known = g.isFrozen();
        int id = g.register();
        if (!known) {
            if (id >= geometries.length) geometries = Arrays.copyOf(geometries, Math.max(id + 1, geometries.length * 2));
            geometries[id] = g;
        }
        return id;
    }

    // ---------------------------------------------------------------- 材質と画像

    MaterialImpl material(int materialId) {
        if (materialId >= materials.length) materials = Arrays.copyOf(materials, Math.max(materialId + 1, materials.length * 2));
        if (materials[materialId] == null) materials[materialId] = new MaterialImpl(world.materials(), materialId);
        return materials[materialId];
    }

    int materialId(Material material) {
        if (!(material instanceof MaterialImpl m) || m.owner != world.materials()) throw new IllegalArgumentException("別の場面の材質");
        return m.id;
    }

    Texture texture(int width, int height, int[] argb) {
        if (width <= 0 || height <= 0 || (long) width * height > MAX_TEXTURE_PIXELS || argb.length != width * height) {
            throw new IllegalArgumentException("texture " + width + "x" + height + " (" + argb.length + " pixels)");
        }
        return new TextureImpl(world.materials(), new Texture3D(width, height, argb));
    }

    Texture texture(byte[] encoded) {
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
