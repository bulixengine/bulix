package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.kernel.Lease;
import io.github.bulixengine.core.scene3d.BlendMode3D;
import io.github.bulixengine.core.scene3d.MaterialDesc;
import io.github.bulixengine.core.scene3d.MaterialPool;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Texture3D;
import io.github.bulixengine.extension.scene3d.Color;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Texture;

/** {@link Material} の実装: 世界への道と材質の番号だけを持ち、変えるたびに不変の {@link MaterialDesc} を差し替える。 */
final class MaterialImpl implements Material {
    final Lease<Scene3DWorld> world;
    private final int id;
    /** 今貼っている画像の取っ手（同じものを返す。glTF の画像は聞かれたときに作る）。 */
    private TextureImpl map;

    MaterialImpl(Lease<Scene3DWorld> world, int id) {
        this.world = world;
        this.id = id;
    }

    private MaterialPool pool() { return world.get().materials(); }

    /** 世界の材質の番号。捨てた材質・終わった場面なら {@link IllegalStateException}。 */
    int id() {
        if (pool().facade(id) != this) throw new IllegalStateException("捨てた材質");
        return id;
    }

    private MaterialDesc now() { return pool().get(id()); }

    private Material set(int argb, double metallic, double roughness, int emissive, double strength, BlendMode3D blend, boolean doubleSided,
                         boolean unlit, Texture3D image, boolean repeat) {
        pool().replace(id, new MaterialDesc(id, argb, (float) metallic, (float) roughness, emissive, (float) strength, blend,
                now().alphaCutoff(), doubleSided, unlit, image, repeat, now().fog()));
        return this;
    }

    private Material color(MaterialDesc m, int argb) {
        return set(argb, m.metallic(), m.roughness(), m.emissiveRgb(), m.emissiveStrength(), m.blendMode(), m.doubleSided(), m.unlit(),
                m.baseColorMap(), m.mapRepeat());
    }

    private Material surface(MaterialDesc m, double metallic, double roughness) {
        return set(m.baseColorArgb(), metallic, roughness, m.emissiveRgb(), m.emissiveStrength(), m.blendMode(), m.doubleSided(), m.unlit(),
                m.baseColorMap(), m.mapRepeat());
    }

    private Material glow(MaterialDesc m, int rgb, double strength) {
        return set(m.baseColorArgb(), m.metallic(), m.roughness(), rgb & 0xFFFFFF, strength, m.blendMode(), m.doubleSided(), m.unlit(),
                m.baseColorMap(), m.mapRepeat());
    }

    private Material mode(MaterialDesc m, BlendMode3D blend, boolean doubleSided, boolean unlit) {
        return set(m.baseColorArgb(), m.metallic(), m.roughness(), m.emissiveRgb(), m.emissiveStrength(), blend, doubleSided, unlit,
                m.baseColorMap(), m.mapRepeat());
    }

    private Material image(MaterialDesc m, Texture3D image, boolean repeat) {
        return set(m.baseColorArgb(), m.metallic(), m.roughness(), m.emissiveRgb(), m.emissiveStrength(), m.blendMode(), m.doubleSided(), m.unlit(),
                image, repeat);
    }

    private static double unit(double v, String what) {
        if (!(v >= 0 && v <= 1)) throw new IllegalArgumentException(what + ": " + v);
        return v;
    }

    @Override public int getColor() { return now().baseColorArgb() & 0xFFFFFF; }

    @Override
    public Material setColor(int rgb) {
        MaterialDesc m = now();
        return color(m, m.baseColorArgb() & 0xFF000000 | rgb & 0xFFFFFF);
    }

    @Override public Material setColor(Color color) { return setColor(color.getHex()); }

    @Override public double getOpacity() { return (now().baseColorArgb() >>> 24) / 255.0; }

    @Override
    public Material setOpacity(double opacity) {
        MaterialDesc m = now();
        return color(m, (int) Math.round(unit(opacity, "opacity") * 255) << 24 | m.baseColorArgb() & 0xFFFFFF);
    }

    @Override public boolean isTransparent() { return now().blendMode() == BlendMode3D.TRANSPARENT; }

    @Override
    public Material setTransparent(boolean transparent) {
        MaterialDesc m = now();
        return mode(m, transparent ? BlendMode3D.TRANSPARENT : solid(m.alphaCutoff()), m.doubleSided(), m.unlit());
    }

    @Override public double getMetalness() { return now().metallic(); }

    @Override public Material setMetalness(double metalness) { return surface(now(), unit(metalness, "metalness"), now().roughness()); }

    @Override public double getRoughness() { return now().roughness(); }

    @Override public Material setRoughness(double roughness) { return surface(now(), now().metallic(), unit(roughness, "roughness")); }

    @Override public int getEmissive() { return now().emissiveRgb() & 0xFFFFFF; }

    @Override public Material setEmissive(int rgb) { return glow(now(), rgb, now().emissiveStrength()); }

    @Override public double getEmissiveIntensity() { return now().emissiveStrength(); }

    @Override
    public Material setEmissiveIntensity(double intensity) {
        if (!(intensity >= 0 && intensity <= 4)) throw new IllegalArgumentException("emissiveIntensity: " + intensity);
        return glow(now(), now().emissiveRgb(), intensity);
    }

    @Override public boolean isUnlit() { return now().unlit(); }

    @Override public Material setUnlit(boolean unlit) { return mode(now(), now().blendMode(), now().doubleSided(), unlit); }

    @Override public boolean isDoubleSided() { return now().doubleSided(); }

    @Override public Material setDoubleSided(boolean doubleSided) { return mode(now(), now().blendMode(), doubleSided, now().unlit()); }

    @Override
    public Texture getMap() {
        Texture3D image = now().baseColorMap();
        if (image == null) return null;
        if (map == null || !map.shows(image)) map = TextureImpl.of(world.get(), image);
        return map;
    }

    @Override
    public Material setMap(Texture texture) {
        if (texture != null && (!(texture instanceof TextureImpl t) || t.world != world)) throw new IllegalArgumentException("別の場面の画像");
        TextureImpl next = (TextureImpl) texture;
        Material set = image(now(), next == null ? null : next.image(), now().mapRepeat()); // 捨てた画像なら、何も変えずに投げる
        map = next;
        return set;
    }

    @Override public boolean isMapRepeat() { return now().mapRepeat(); }

    @Override public Material setMapRepeat(boolean repeat) { return image(now(), now().baseColorMap(), repeat); }

    /** 透けない材質の描き方（切り抜くなら、色の不透明さも比べる）。 */
    private static BlendMode3D solid(float cutoff) { return cutoff > 0 ? BlendMode3D.MASK : BlendMode3D.OPAQUE; }

    @Override public boolean isFog() { return now().fog(); }

    @Override
    public Material setFog(boolean fog) {
        MaterialDesc m = now();
        pool().replace(id, new MaterialDesc(id, m.baseColorArgb(), m.metallic(), m.roughness(), m.emissiveRgb(), m.emissiveStrength(),
                m.blendMode(), m.alphaCutoff(), m.doubleSided(), m.unlit(), m.baseColorMap(), m.mapRepeat(), fog));
        return this;
    }

    @Override public double getAlphaTest() { return now().alphaCutoff(); }

    @Override
    public Material setAlphaTest(double alphaTest) {
        MaterialDesc m = now();
        float cutoff = (float) unit(alphaTest, "alphaTest");
        pool().replace(id, new MaterialDesc(id, m.baseColorArgb(), m.metallic(), m.roughness(), m.emissiveRgb(), m.emissiveStrength(),
                m.blendMode() == BlendMode3D.TRANSPARENT ? m.blendMode() : solid(cutoff), cutoff, m.doubleSided(), m.unlit(), m.baseColorMap(), m.mapRepeat(), m.fog()));
        return this;
    }

    @Override
    public void dispose() {
        map = null;
        if (!world.isClosed() && pool().facade(id) == this) world.get().disposeMaterial(id);
    }
}
