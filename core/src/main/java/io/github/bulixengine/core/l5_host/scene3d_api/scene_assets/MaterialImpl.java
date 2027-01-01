package io.github.bulixengine.core.l5_host.scene3d_api.scene_assets;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.DrawState;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialPool;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.material.Texture3D;
import io.github.bulixengine.api.scene3d.material.Blending;
import io.github.bulixengine.api.scene3d.math.Color;
import io.github.bulixengine.api.scene3d.material.DepthFunc;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.material.Texture;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;

/** {@link Material} の実装: 世界への道と材質の番号だけを持ち、変えるたびに不変の {@link MaterialDesc} を差し替える。 */
final class MaterialImpl implements Material {
    final Lease<Scene3DWorld> world;
    private final int id;
    /** 今貼っている画像と光の表の取っ手（同じものを返す。glTF の画像は聞かれたときに作る）。 */
    private TextureImpl map, lightMap;

    MaterialImpl(Lease<Scene3DWorld> world, int id) {
        this.world = world;
        this.id = id;
    }

    private MaterialPool pool() { return world.get().materials(); }

    /** 世界の材質の番号。捨てた材質・終わった場面なら {@code IllegalStateException}。 */
    int id() {
        if (pool().facade(id) != this) throw new IllegalStateException("捨てた材質");
        return id;
    }

    private MaterialDesc now() { return pool().get(id()); }

    private Material set(MaterialDesc next) {
        pool().replace(id, next);
        return this;
    }

    private Material state(DrawState next) { return set(now().withState(next)); }

    private static double unit(double v, String what) {
        if (!(v >= 0 && v <= 1)) throw new IllegalArgumentException(what + ": " + v);
        return v;
    }

    private static float finite(double v, String what) {
        float x = (float) v;
        if (!Float.isFinite(x)) throw new IllegalArgumentException(what + ": " + v);
        return x;
    }

    @Override public int getColor() { return now().baseColorArgb() & 0xFFFFFF; }

    @Override public Material setColor(int rgb) { return set(now().withColor(now().baseColorArgb() & 0xFF000000 | rgb & 0xFFFFFF)); }

    @Override public Material setColor(Color color) { return setColor(color.getHex()); }

    @Override public double getOpacity() { return (now().baseColorArgb() >>> 24) / 255.0; }

    @Override
    public Material setOpacity(double opacity) {
        return set(now().withColor((int) Math.round(unit(opacity, "opacity") * 255) << 24 | now().baseColorArgb() & 0xFFFFFF));
    }

    @Override public boolean isTransparent() { return now().blendMode() == BlendMode3D.TRANSPARENT; }

    @Override
    public Material setTransparent(boolean transparent) {
        float cutoff = now().alphaCutoff();
        return set(now().withMode(transparent ? BlendMode3D.TRANSPARENT : solid(cutoff), cutoff));
    }

    /** 透けない材質の描き方（切り抜くなら、色の不透明さも比べる）。 */
    private static BlendMode3D solid(float cutoff) { return cutoff > 0 ? BlendMode3D.MASK : BlendMode3D.OPAQUE; }

    @Override public Blending getBlending() { return Blending.valueOf(named(now().state().blending())); }

    /** 公開の名前（内側の「事前乗算の重ね合わせ」は、材質では「ふつう」）。 */
    private static String named(BlendOp mode) { return mode == BlendOp.PREMULTIPLIED ? "NORMAL" : mode.name(); }

    @Override
    public Material setBlending(Blending blending) {
        return state(now().state().withBlending(switch (blending) {
            case NORMAL -> BlendOp.PREMULTIPLIED;
            case ADDITIVE -> BlendOp.ADDITIVE;
            case MULTIPLY -> BlendOp.MULTIPLY;
        }));
    }

    @Override public DepthFunc getDepthFunc() { return DepthFunc.valueOf(now().state().depthFunc().name()); }

    @Override public Material setDepthFunc(DepthFunc func) { return state(now().state().withDepthFunc(CompareOp.valueOf(func.name()))); }

    @Override public boolean isDepthWrite() { return now().writesDepth(); }

    @Override public Material setDepthWrite(boolean depthWrite) { return state(now().state().withDepthWrite(depthWrite)); }

    @Override public boolean isColorWrite() { return now().state().colorWrite(); }

    @Override public Material setColorWrite(boolean colorWrite) { return state(now().state().withColorWrite(colorWrite)); }

    @Override public double getPolygonOffsetFactor() { return now().state().offsetFactor(); }

    @Override public double getPolygonOffsetUnits() { return now().state().offsetUnits(); }

    @Override
    public Material setPolygonOffset(double factor, double units) {
        return state(now().state().withOffset(finite(factor, "factor"), finite(units, "units")));
    }

    @Override public double getMetalness() { return now().metallic(); }

    @Override public Material setMetalness(double metalness) { return set(now().withSurface((float) unit(metalness, "metalness"), now().roughness())); }

    @Override public double getRoughness() { return now().roughness(); }

    @Override public Material setRoughness(double roughness) { return set(now().withSurface(now().metallic(), (float) unit(roughness, "roughness"))); }

    @Override public int getEmissive() { return now().emissiveRgb() & 0xFFFFFF; }

    @Override public Material setEmissive(int rgb) { return set(now().withGlow(rgb, now().emissiveStrength(), now().emissiveVertexColors())); }

    @Override public double getEmissiveIntensity() { return now().emissiveStrength(); }

    @Override
    public Material setEmissiveIntensity(double intensity) {
        if (!(intensity >= 0 && intensity <= 4)) throw new IllegalArgumentException("emissiveIntensity: " + intensity);
        return set(now().withGlow(now().emissiveRgb(), (float) intensity, now().emissiveVertexColors()));
    }

    @Override public boolean isEmissiveVertexColors() { return now().emissiveVertexColors(); }

    @Override
    public Material setEmissiveVertexColors(boolean vertexColors) {
        return set(now().withGlow(now().emissiveRgb(), now().emissiveStrength(), vertexColors));
    }

    @Override public boolean isUnlit() { return now().unlit(); }

    @Override public Material setUnlit(boolean unlit) { return set(now().withUnlit(unlit)); }

    @Override public boolean isDoubleSided() { return now().doubleSided(); }

    @Override public Material setDoubleSided(boolean doubleSided) { return set(now().withDoubleSided(doubleSided)); }

    @Override
    public Texture getMap() {
        Texture3D image = now().baseColorMap();
        if (image == null) return null;
        if (map == null || !map.shows(image)) map = TextureImpl.of(world.get(), image);
        return map;
    }

    @Override
    public Material setMap(Texture texture) {
        TextureImpl next = mine(texture);
        set(now().withMap(next == null ? null : next.image())); // 捨てた画像なら、何も変えずに投げる
        map = next;
        return this;
    }

    private TextureImpl mine(Texture texture) {
        if (texture != null && (!(texture instanceof TextureImpl t) || t.world != world)) throw new IllegalArgumentException("別の場面の画像");
        return (TextureImpl) texture;
    }

    @Override
    public Texture getLightMap() { return now().lightMap() == null ? null : lightMap; } // 光の表は setLightMap だけが入れる

    @Override
    public Material setLightMap(Texture table) {
        TextureImpl next = mine(table);
        set(now().withLightMap(next == null ? null : next.image()));
        lightMap = next;
        return this;
    }

    @Override public boolean isMapRepeat() { return now().mapRepeat(); }

    @Override public Material setMapRepeat(boolean repeat) { return set(now().withMapRepeat(repeat)); }

    @Override public boolean isFog() { return now().fog(); }

    @Override public Material setFog(boolean fog) { return set(now().withFog(fog)); }

    @Override public double getAlphaTest() { return now().alphaCutoff(); }

    @Override
    public Material setAlphaTest(double alphaTest) {
        float cutoff = (float) unit(alphaTest, "alphaTest");
        return set(now().withMode(isTransparent() ? BlendMode3D.TRANSPARENT : solid(cutoff), cutoff));
    }

    @Override
    public void dispose() {
        map = lightMap = null;
        if (!world.isClosed() && pool().facade(id) == this) world.get().disposeMaterial(id);
    }
}
