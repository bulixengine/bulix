package io.github.bulixengine.api.scene3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.View;
import io.github.bulixengine.api.scene3d.material.Blending;
import io.github.bulixengine.api.scene3d.material.DepthFunc;
import io.github.bulixengine.api.scene3d.material.FogShape;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.material.Texture;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/** BX-213M・BX-213N: 材質の設定の口。どの設定も、変えた物だけが変わり、他の設定を消さない。描いた色は {@code SceneMaterialCheck}。 */
class MaterialApiTest {
    /** 設定 1 つ: 読み方・変え方・初めの値・別の値。 */
    private record Setting<T>(Function<Material, T> get, BiConsumer<Material, T> set, T initial, T other) {
        void change(Material m, boolean on) { set.accept(m, on ? other : initial); }
    }

    private static Map<String, Setting<?>> settings(Texture map, Texture lightMap) {
        Map<String, Setting<?>> s = new LinkedHashMap<>();
        s.put("color", new Setting<>(Material::getColor, Material::setColor, 0xFFFFFF, 0x123456));
        s.put("opacity", new Setting<>(Material::getOpacity, Material::setOpacity, 1.0, 0.2));
        s.put("transparent", new Setting<>(Material::isTransparent, Material::setTransparent, false, true));
        s.put("blending", new Setting<>(Material::getBlending, Material::setBlending, Blending.NORMAL, Blending.MULTIPLY));
        s.put("depthFunc", new Setting<>(Material::getDepthFunc, Material::setDepthFunc, DepthFunc.LESS_EQUAL, DepthFunc.GREATER));
        s.put("colorWrite", new Setting<>(Material::isColorWrite, Material::setColorWrite, true, false));
        s.put("polygonOffset", new Setting<>(m -> List.of(m.getPolygonOffsetFactor(), m.getPolygonOffsetUnits()), (m, v) -> m.setPolygonOffset(v.get(0), v.get(1)),
                List.of(0.0, 0.0), List.of(-1.5, 3.0)));
        s.put("metalness", new Setting<>(Material::getMetalness, Material::setMetalness, 0.0, 0.25));
        s.put("roughness", new Setting<>(Material::getRoughness, Material::setRoughness, 1.0, 0.5));
        s.put("emissive", new Setting<>(Material::getEmissive, Material::setEmissive, 0, 0x654321));
        s.put("emissiveIntensity", new Setting<>(Material::getEmissiveIntensity, Material::setEmissiveIntensity, 1.0, 2.0));
        s.put("emissiveVertexColors", new Setting<>(Material::isEmissiveVertexColors, Material::setEmissiveVertexColors, false, true));
        s.put("unlit", new Setting<>(Material::isUnlit, Material::setUnlit, false, true));
        s.put("doubleSided", new Setting<>(Material::isDoubleSided, Material::setDoubleSided, false, true));
        s.put("map", new Setting<>(Material::getMap, Material::setMap, null, map));
        s.put("mapRepeat", new Setting<>(Material::isMapRepeat, Material::setMapRepeat, false, true));
        s.put("lightMap", new Setting<>(Material::getLightMap, Material::setLightMap, null, lightMap));
        s.put("fog", new Setting<>(Material::isFog, Material::setFog, true, false));
        s.put("alphaTest", new Setting<>(Material::getAlphaTest, Material::setAlphaTest, 0.0, 0.5));
        return s;
    }

    @Test
    void changingOneSettingKeepsAllTheOthers() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            Map<String, Setting<?>> all = settings(s.createTexture(1, 1, new int[] {-1}), s.createTexture(16, 16, new int[256]));
            for (boolean others : new boolean[] {false, true}) {
                Material m = s.createMaterial();
                all.values().forEach(x -> x.change(m, others));
                all.forEach((name, x) -> {
                    x.change(m, !others);
                    all.forEach((other, y) -> {
                        Object want = other.equals(name) != others ? y.other : y.initial, got = y.get.apply(m);
                        if (want instanceof Double d) assertEquals(d, (Double) got, 1e-6, name + " を変えた後の " + other);
                        else assertEquals(want, got, name + " を変えた後の " + other);
                    });
                    x.change(m, others);
                });
            }
        }
    }

    /** 奥行きを書くかは、決めるまで、透ける物として描くかに従う。 */
    @Test
    void depthWriteFollowsTheWayItIsDrawnUntilItIsSet() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Material m = SceneApiTest.scene(v).createMaterial();
            assertTrue(m.isDepthWrite());
            assertFalse(m.setTransparent(true).isDepthWrite());
            assertTrue(m.setTransparent(false).isDepthWrite());
            assertFalse(m.setBlending(Blending.ADDITIVE).isDepthWrite());
            assertTrue(m.setDepthWrite(true).isDepthWrite());
            assertFalse(m.setBlending(Blending.NORMAL).setDepthWrite(false).isDepthWrite());
            assertThrows(NullPointerException.class, () -> m.setBlending(null));
            assertThrows(NullPointerException.class, () -> m.setDepthFunc(null));
            assertThrows(IllegalArgumentException.class, () -> m.setPolygonOffset(Double.NaN, 0));
            assertThrows(IllegalArgumentException.class, () -> m.setPolygonOffset(0, Double.POSITIVE_INFINITY));
            assertEquals(DepthFunc.LESS_EQUAL, m.getDepthFunc());
        }
    }

    /** 同じ画像を材質の画像と光の表の両方に使える。別の場面の画像・捨てた画像は断り、前の表を残す。 */
    @Test
    void theLightMapTakesOnlyALiveTextureOfTheSameScene() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v), other = v.extensions().require(Scene3D.class).createScene();
            Texture t = s.createTexture(1, 1, new int[] {-1}), gone = s.createTexture(1, 1, new int[] {-1});
            Material m = s.createMaterial().setMap(t).setLightMap(t);
            gone.dispose();
            assertThrows(IllegalArgumentException.class, () -> m.setLightMap(other.createTexture(1, 1, new int[] {-1})));
            assertThrows(IllegalStateException.class, () -> m.setLightMap(gone));
            assertSame(t, m.getLightMap());
            assertNull(m.setMap(null).getMap());
            assertSame(t, m.getLightMap(), "材質の画像を外しても、光の表は残る");
            t.dispose();
            assertNull(m.getLightMap());
        }
    }

    @Test
    void theWorkingColorSpaceIsNotNull() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            assertThrows(NullPointerException.class, () -> SceneApiTest.scene(v).setWorkingColorSpace(null));
        }
    }

    @Test
    void theFogShapeIsChecked() {
        try (View v = SceneApiTest.view(SceneApiTest.EMPTY)) {
            Scene s = SceneApiTest.scene(v);
            s.setFog(0x808080, 1, 2, FogShape.CYLINDER);
            assertThrows(NullPointerException.class, () -> s.setFog(0x808080, 1, 2, null));
            assertThrows(IllegalArgumentException.class, () -> s.setFog(0, 2, 2, FogShape.CYLINDER));
        }
    }
}
