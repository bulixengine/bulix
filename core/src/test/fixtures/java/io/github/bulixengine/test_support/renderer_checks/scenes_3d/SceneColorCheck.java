package io.github.bulixengine.test_support.renderer_checks.scenes_3d;

import static io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMaterialCheck.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.scene3d.material.Blending;
import io.github.bulixengine.api.scene3d.material.BufferAttribute;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.ColorSpace;
import io.github.bulixengine.api.scene3d.light.DirectionalLight;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.Panel3D;
import io.github.bulixengine.api.scene3d.light.PointLight;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.material.Texture;
import io.github.bulixengine.api.scene3d.material.TextureFilter;
import io.github.bulixengine.api.scene3d.material.ToneMapping;
import io.github.bulixengine.api.scene3d.Viewport3D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.DoubleBinaryOperator;

/**
 * BX-213N: 色を計算するときの値（{@link Scene#setWorkingColorSpace}）と光の表（{@link Material#setLightMap}）を、公開 API で組んだ場面を描いて確かめる
 * （CPU・GL・Vulkan の試験が同じ場面を使う）。期待する色は、線形の光の量でも表示の値でも、同じ式から求める。
 */
public final class SceneColorCheck {
    private static final int BASE = 0x80A0C0, TOP = 0xC04080, HAZE = 0x8090A0;
    /** 不透明さは 8 bit で持つ。 */
    private static final double HALF = 128 / 255.0;

    private SceneColorCheck() { }

    // ---------------------------------------------------------------- 式

    /** 色の成分（0〜255）と計算の値の間の変換。 */
    private record Space(ColorSpace id) {
        double in(int v) {
            double x = v / 255.0;
            return id == ColorSpace.SRGB ? x : x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
        }

        static double srgb(double v) { return v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055; }

        int out(double v) {
            double x = Math.clamp(v, 0, 1);
            return (int) Math.round(255 * (id == ColorSpace.SRGB ? x : srgb(x)));
        }

        /** 2 つの色の成分ごとの計算の値を合わせた、表示の色。 */
        int mix(int a, int b, DoubleBinaryOperator f) {
            int rgb = 0;
            for (int shift = 16; shift >= 0; shift -= 8) rgb = rgb << 8 | out(f.applyAsDouble(in(a >> shift & 255), in(b >> shift & 255)));
            return rgb;
        }

        Case scene(String name, Build build, Want... wants) {
            return new Case(name + " " + id, (s, v) -> {
                s.setWorkingColorSpace(id);
                build.into(s, v);
            }, wants);
        }
    }

    // ---------------------------------------------------------------- 場面

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        for (ColorSpace id : ColorSpace.values()) {
            Space c = new Space(id);
            blending(out, c);
            shading(out, c);
            images(out, c);
            finishing(out, c);
            lightMaps(out, c);
            out.add(c.scene("いろいろ混ぜた場面", (s, v) -> mixture(s, v, 0)));
        }
        return out;
    }

    private static void blending(List<Case> out, Space c) {
        out.add(c.scene("半分の重ね", (s, v) -> {
            full(s, 0, flat(s, BASE));
            full(s, 1, flat(s, TOP).setTransparent(true).setOpacity(0.5));
        }, mid(c.mix(BASE, TOP, (a, b) -> a * (1 - HALF) + b * HALF))));
        out.add(c.scene("足し算", (s, v) -> {
            full(s, 0, flat(s, 0x404040));
            full(s, 1, flat(s, 0x8020C0).setBlending(Blending.ADDITIVE).setOpacity(0.5));
        }, mid(c.mix(0x404040, 0x8020C0, (a, b) -> a + b * HALF))));
        out.add(c.scene("掛け算", (s, v) -> {
            full(s, 0, flat(s, BASE));
            full(s, 1, flat(s, TOP).setBlending(Blending.MULTIPLY).setOpacity(0.5));
        }, mid(c.mix(BASE, TOP, (a, b) -> a * (b * HALF + 1 - HALF)))));
        out.add(c.scene("背景への重ね", (s, v) -> {
            s.setBackground(0xFF000000 | BASE);
            full(s, 1, flat(s, TOP).setTransparent(true).setOpacity(0.5));
        }, mid(c.mix(BASE, TOP, (a, b) -> a * (1 - HALF) + b * HALF))));
        out.add(c.scene("文書の板の重ね", (s, v) -> {
            full(s, 0, flat(s, 0x0000FF));
            Panel3D p = s.createPanel();
            p.getElement().setInnerHTML("<div style='width:200px;height:200px;background:rgba(255,0,0,0.5)'></div>");
            p.setPosition(0, 0, 1);
            s.add(p);
        }, mid(c.mix(0x0000FF, 0xFF0000, (a, b) -> a * (1 - HALF) + b * HALF))));
        out.add(c.scene("頂点の色の間", (s, v) -> {
            BufferGeometry g = quad(s, -1, -1, 1, 1, 0);
            g.setAttribute("color", new BufferAttribute(new float[] {0, 0, 0, 1, 1, 1, 1, 1, 1, 0, 0, 0}, 3));
            g.update();
            s.add(s.createMesh(g, flat(s, 0xFFFFFF)));
        }, across(20, c), across(45, c)));
        out.add(c.scene("霧", (s, v) -> {
            s.setFog(HAZE, 0, 10);
            full(s, 0, flat(s, 0x402010));
        }, mid(c.mix(0x402010, HAZE, (a, b) -> (a + b) / 2))));
    }

    /** 黒から白へ横に変わる絵の、画素 {@code x} の色。 */
    private static Want across(int x, Space c) {
        int gray = c.out((x + 0.5) / SIZE);
        return new Want(x, MID, gray * 0x010101);
    }

    /** 正面から見た粗さ 1 の面: 周りの光は (基本色 + 0.02)、正面の光は (0.96 × 基本色 + 0.01) に掛かる。 */
    private static void shading(List<Case> out, Space c) {
        out.add(c.scene("環境光", (s, v) -> {
            s.add(s.createAmbientLight(TOP, 0.75));
            full(s, 0, rough(s));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * 0.75 * (a + 0.02)))));
        out.add(c.scene("平行な光", (s, v) -> {
            DirectionalLight sun = s.createDirectionalLight(TOP, 0.75);
            sun.setDirection(0, 0, -1);
            s.add(sun);
            full(s, 0, rough(s));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * 0.75 * (0.96 * a + 0.01)))));
        double reach = Math.pow(1 - 0.04 * 0.04, 2) / 4; // 距離 2・範囲 10
        out.add(c.scene("点の光", (s, v) -> {
            PointLight lamp = s.createPointLight(TOP, 3, 10);
            lamp.setPosition(0, 0, 2);
            s.add(lamp);
            full(s, 0, rough(s));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * 3 * reach * (0.96 * a + 0.01)))));
        out.add(c.scene("ブロックの光", (s, v) -> {
            s.add(s.createAmbientLight(0xFFFFFF, 1));
            s.setBlockLight(TOP, 0.75);
            s.add(s.createMesh(lit(s, -1, -1, 1, 1, 0, 1), rough(s)));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * 0.75 * (a + 0.02)))));
        double glow = Math.round(255 / 4.0) / 255.0 * 4; // 強さは 8 bit で持つ
        out.add(c.scene("光る色", (s, v) -> full(s, 0, flat(s, BASE).setEmissive(0x104060).setEmissiveIntensity(1)),
                mid(c.mix(BASE, 0x104060, (a, b) -> a + b * glow))));
        out.add(c.scene("環境光と光る色と金属", (s, v) -> { // 金属らしさは 8 bit で持つ
            s.add(s.createAmbientLight(0xFFFFFF, 0.5));
            full(s, 0, rough(s).setMetalness(HALF).setEmissive(0x104060).setEmissiveIntensity(1));
        }, mid(c.mix(BASE, 0x104060, (a, b) -> 0.5 * (a * (1 - HALF) + (0.04 * (1 - HALF) + a * HALF) * 0.5) + b * glow))));
        out.add(c.scene("粗さ 1 でない面の環境光", (s, v) -> { // 正面では、照り返しは面の向きの分を含まない
            s.add(s.createAmbientLight(TOP, 0.75));
            full(s, 0, rough(s).setRoughness(HALF));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * 0.75 * (a + 0.04 * (1 - HALF * 0.5))))));
        out.add(c.scene("ライトを置かない場面", (s, v) -> full(s, 0, rough(s))));
        out.add(facing(c, "いろいろな向きの面", -0.4, 0.5, 0.6));
        out.add(facing(c, "いろいろな向きの面を裏から照らす", 0.5, -0.6, -0.4));
    }

    /**
     * 64 枚の小さな四角に、別々の向き（軸に沿う 6 つと、全ての方角の 58。長さは 1 でない）の法線を付け、{@code l} の方から照らす（BX-405E: 頂点の法線は、
     * 向きだけを詰めて持つ）。色は、四角の真ん中での照明の式（粗さ 1・金属でない）から求める。
     */
    private static Case facing(Space c, String name, double lx, double ly, double lz) {
        int side = 8, cell = SIZE / side;
        Random r = new Random(64);
        float[][] normals = new float[side * side][3];
        Want[] wants = new Want[normals.length];
        double len = Math.sqrt(lx * lx + ly * ly + lz * lz);
        for (int i = 0; i < normals.length; i++) {
            double[] n = {r.nextGaussian(), r.nextGaussian(), r.nextGaussian()};
            if (i < 6) for (int k = 0; k < 3; k++) n[k] = k != i / 2 ? 0 : i % 2 == 0 ? 1 : -1;
            double size = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]), scale = 0.1 + r.nextDouble() * 5;
            for (int k = 0; k < 3; k++) normals[i][k] = (float) ((n[k] /= size) * scale);
            int px = i % side * cell + cell / 2, py = i / side * cell + cell / 2;
            double ndl = Math.max((n[0] * lx + n[1] * ly + n[2] * lz) / len, 0), ndv = Math.max(n[2], 1e-4), vdh = Math.sqrt((1 + lz / len) / 2); // 平行投影の目は、どこでも +z にある
            double fresnel = 0.04 + 0.96 * Math.pow(1 - vdh, 5), shine = ndl > 0 ? 0.5 / (ndl + ndv) * fresnel : 0;
            wants[i] = new Want(px, py, c.mix(BASE, TOP, (a, light) -> ((1 - fresnel) * a + shine) * light * ndl));
        }
        return c.scene(name, (s, v) -> {
            DirectionalLight sun = s.createDirectionalLight(TOP, 1);
            sun.setDirection(-lx, -ly, -lz);
            s.add(sun);
            Material m = rough(s);
            for (int i = 0; i < normals.length; i++) {
                double x = i % side * 2.0 / side - 1, y = 1 - i / side * 2.0 / side;
                BufferGeometry g = quad(s, x, y - 2.0 / side, x + 2.0 / side, y, 0);
                float[] four = new float[12];
                for (int k = 0; k < 12; k++) four[k] = normals[i][k % 3];
                g.setAttribute("normal", new BufferAttribute(four, 3)).update();
                s.add(s.createMesh(g, m));
            }
        }, wants);
    }

    private static Material rough(Scene s) { return s.createMaterial().setColor(BASE).setRoughness(1); }

    private static void images(List<Case> out, Space c) {
        int[] ramp = {0xFF000000, 0xFFFFFFFF};
        // 2 画素の絵の、画素の中心（1/4 と 3/4）の間
        out.add(c.scene("画像の画素の間", (s, v) -> full(s, 0, flat(s, 0xFFFFFF).setMap(s.createTexture(2, 1, ramp))),
                new Want(4, MID, 0), new Want(60, MID, 0xFFFFFF), new Want(26, MID, c.out(26.5 / 32 - 0.5) * 0x010101), new Want(37, MID, c.out(37.5 / 32 - 0.5) * 0x010101)));
        out.add(c.scene("画像と色と頂点の色", (s, v) -> s.add(s.createMesh(quad(s, -1, -1, 1, 1, 0, 128 / 255f),
                flat(s, BASE).setMap(s.createTexture(1, 1, new int[] {0xFF000000 | TOP})))), mid(c.mix(BASE, TOP, (a, b) -> a * b * c.in(128)))));
        // 縮めた画像の平均は、どちらでも線形の光の量
        out.add(c.scene("縮小した画像", (s, v) -> s.add(s.createMesh(quad(s, -0.25, -0.25, 0.25, 0.25, 0),
                flat(s, 0xFFFFFF).setMap(s.createTexture(64, 64, checker(64, -1, 0xFF000000)).withMipmaps(6)))), mid(0xBCBCBC), new Want(26, 37, 0xBCBCBC)));
    }

    private static void finishing(List<Case> out, Space c) {
        for (double exposure : new double[] {1, 0.5, 2}) {
            for (ToneMapping map : ToneMapping.values()) {
                Space light = new Space(ColorSpace.LINEAR_SRGB); // 倍率とトーンマップは、どちらでも線形の光の量に掛ける
                out.add(c.scene("仕上げ " + map + " × " + exposure, (s, v) -> {
                    v.setToneMapping(map);
                    v.setToneMappingExposure(exposure);
                    s.setBackground(0xFF000000 | TOP);
                    s.add(s.createMesh(quad(s, -1, -1, 0, 1, 0), flat(s, BASE)));
                }, new Want(16, MID, light.mix(BASE, 0, (a, b) -> finished(a * exposure, map))), new Want(48, MID, light.mix(TOP, 0, (a, b) -> finished(a * exposure, map)))));
            }
        }
        out.add(c.scene("ブルーム", (s, v) -> {
            s.setBackground(0xFF101820);
            v.setBloom(0.6, 0.8, 6);
            s.add(s.createMesh(quad(s, -0.4, -0.4, 0.4, 0.4, 0), flat(s, 0xFFC060).setEmissive(0xFFFFFF).setEmissiveIntensity(1)));
        }));
        out.add(c.scene("背景の透ける窓", (s, v) -> {
            s.setBackground(0x80406080);
            s.add(s.createMesh(quad(s, -1, -1, 0, 1, 0), flat(s, TOP).setTransparent(true).setOpacity(0.5)));
            s.add(s.createMesh(quad(s, -0.5, -0.5, 0.5, 0.5, 1), flat(s, 0x604020).setBlending(Blending.ADDITIVE)));
        }));
    }

    private static double finished(double v, ToneMapping map) {
        return map == ToneMapping.NONE ? v : v * (2.51 * v + 0.03) / (v * (2.43 * v + 0.59) + 0.14);
    }

    // ---------------------------------------------------------------- 光の表

    /** 全ての頂点の光が {@code (sky, block)} の四角。 */
    private static BufferGeometry lit(Scene s, double x0, double y0, double x1, double y1, float sky, float block) {
        BufferGeometry g = quad(s, x0, y0, x1, y1, 0);
        g.setAttribute("light", new BufferAttribute(new float[] {sky, block, sky, block, sky, block, sky, block}, 2));
        g.update();
        return g;
    }

    private static int[] table() {
        int[] px = new int[256];
        for (int sky = 0; sky < 16; sky++) for (int block = 0; block < 16; block++) px[sky * 16 + block] = 0xFF000000 | sky * 17 << 16 | block * 17 << 8 | (sky ^ block) * 17;
        return px;
    }

    private static void lightMaps(List<Case> out, Space c) {
        List<Want> all = new ArrayList<>();
        for (int i = 0; i < 256; i++) all.add(new Want(i % 16 * 4 + 1, i / 16 * 4 + 2, table()[i] & 0xFFFFFF));
        for (TextureFilter filter : TextureFilter.values()) {
            out.add(c.scene("光の表の全ての段 " + filter, (s, v) -> { // 左から右へブロックの光、上から下へ空の光
                Material m = flat(s, 0xFFFFFF).setLightMap(s.createTexture(16, 16, table()).withFilter(filter));
                for (int i = 0; i < 256; i++) {
                    double x = i % 16 / 8.0 - 1, y = 1 - i / 16 / 8.0;
                    s.add(s.createMesh(lit(s, x, y - 0.125, x + 0.125, y, i / 16 / 15f, i % 16 / 15f), m));
                }
            }, all.toArray(Want[]::new)));
        }
        out.add(c.scene("光の表の段の間", (s, v) -> {
            BufferGeometry g = quad(s, -1, -1, 1, 1, 0);
            g.setAttribute("light", new BufferAttribute(new float[] {0, 0, 0, 1, 0, 1, 0, 0}, 2));
            g.update();
            s.add(s.createMesh(g, flat(s, 0xFFFFFF).setLightMap(s.createTexture(2, 1, new int[] {0xFF000000, 0xFFFFFFFF}))));
        }, across(20, c), across(45, c)));
        out.add(c.scene("光の表と基本の色と光る色", (s, v) -> s.add(s.createMesh(lit(s, -1, -1, 1, 1, 1, 0),
                flat(s, BASE).setLightMap(s.createTexture(1, 2, new int[] {-1, 0x00000000 | TOP})))), mid(c.mix(BASE, TOP, (a, l) -> a * l))));
        out.add(c.scene("光の表は環境光とブロックの光の代わり", (s, v) -> {
            s.add(s.createAmbientLight(0x00FF00, 1));
            s.setBlockLight(0xFF0000, 2);
            s.add(s.createMesh(lit(s, -1, -1, 1, 1, 0, 1), rough(s).setLightMap(s.createTexture(2, 1, new int[] {-1, 0xFF000000 | TOP}))));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * (a + 0.02)))));
        out.add(c.scene("光の表と平行な光", (s, v) -> {
            DirectionalLight sun = s.createDirectionalLight(0xFFFFFF, 0.5);
            sun.setDirection(0, 0, -1);
            s.add(sun);
            s.add(s.createMesh(lit(s, -1, -1, 1, 1, 128 / 255f, 0), rough(s).setLightMap(s.createTexture(1, 1, new int[] {0xFF000000 | TOP}))));
        }, mid(c.mix(BASE, TOP, (a, l) -> l * (a + 0.02) + 0.5 * HALF * (0.96 * a + 0.01)))));
        out.add(c.scene("材質ごとに違う光の表", (s, v) -> { // 同じ形・同じ画像でも、表が違えば別の命令で描く
            BufferGeometry g = quad(s, -0.5, -1, 0.5, 1, 0);
            Texture white = s.createTexture(1, 1, new int[] {-1});
            for (int side = -1; side <= 1; side += 2) {
                var m = s.createMesh(g, flat(s, 0xFFFFFF).setMap(white).setLightMap(s.createTexture(1, 1, new int[] {0xFF000000 | (side < 0 ? BASE : TOP)})));
                m.setPosition(side * 0.5, 0, 0);
                s.add(m);
            }
        }, new Want(16, MID, BASE), new Want(48, MID, TOP)));
    }

    // ---------------------------------------------------------------- 描いて比べる

    /** 全ての場面を描き、式の色と比べる。描いた絵を、場面の名前ごとに返す。 */
    public static Map<String, int[]> run(RenderBackend to, int tolerance) { return SceneMaterialCheck.run(cases(), to, tolerance); }

    /** 全ての場面が式の色になり、CPU の描画器とも同じ絵（縁の違いだけを許す）。 */
    public static void sameAsTheCpu(GpuUnderTest gpu) {
        gpu.with(SIZE, SIZE, b -> SceneMaterialCheck.agree(run(b, 1), run(new SoftwareRenderBackend(SIZE, SIZE), 1), 12, 40));
    }

    /** OpenGL と、丸めの 1 まで同じ絵。 */
    public static void sameAsOpenGl(GpuUnderTest gpu, GpuUnderTest openGl) {
        gpu.with(SIZE, SIZE, b -> openGl.with(SIZE, SIZE, gl -> SceneMaterialCheck.agree(run(b, 1), run(gl, 1), 1, 0)));
    }

    /** 全ての灰色が、どちらの値で計算しても 1 段も変わらずに出る（光を受けない材質と、背景）。 */
    public static void everyGrayComesOutUnchanged(RenderBackend to) {
        int[] gray = new int[256], want = new int[SIZE * SIZE];
        for (int i = 0; i < 256; i++) gray[i] = 0xFF000000 | i * 0x010101;
        for (int i = 0; i < want.length; i++) want[i] = gray[i / SIZE / 4 * 16 + i % SIZE / 4];
        for (ColorSpace id : ColorSpace.values()) {
            assertArrayEquals(want, shot(to, (s, v) -> {
                s.setWorkingColorSpace(id);
                full(s, 0, flat(s, 0xFFFFFF).setMap(s.createTexture(16, 16, gray).withFilter(TextureFilter.NEAREST)));
            }), id.toString());
            for (int i = 0; i < 256; i += 15) {
                int color = gray[i];
                assertEquals(color, shot(to, (s, v) -> {
                    s.setWorkingColorSpace(id);
                    s.setBackground(color);
                })[MID], id + " の背景");
            }
        }
    }

    private static int[] shot(RenderBackend to, Build build) {
        try (StandaloneHost host = page(build)) {
            host.frame(1000, to, true);
            return to.pixmap().pixels().clone();
        }
    }

    /** 画像・板・光・霧・光の表を全て使う場面で、計算の値を途中で変えた絵が、初めからその値で作った場面の絵と 1 画素も違わない。 */
    public static void switching(RenderBackend to) {
        Scene[] live = new Scene[1];
        try (StandaloneHost host = page((s, v) -> everything(live[0] = s, v))) {
            ColorSpace[] steps = {ColorSpace.LINEAR_SRGB, ColorSpace.SRGB, ColorSpace.SRGB, ColorSpace.LINEAR_SRGB, ColorSpace.SRGB};
            int[][] seen = new int[steps.length][];
            for (int k = 0; k < steps.length; k++) {
                live[0].setWorkingColorSpace(steps[k]);
                host.frame(1000 + 16 * k, to, true);
                seen[k] = to.pixmap().pixels().clone();
                ColorSpace id = steps[k];
                assertArrayEquals(shot(to, (s, v) -> {
                    s.setWorkingColorSpace(id);
                    everything(s, v);
                }), seen[k], k + " 番目 " + id);
            }
            assertFalse(Arrays.equals(seen[0], seen[1]));
        }
    }

    private static void everything(Scene s, Viewport3D v) {
        Random r = new Random(3);
        int[] noise = new int[64 * 64];
        for (int i = 0; i < noise.length; i++) noise[i] = 0xFF000000 | r.nextInt(0x1000000);
        s.setBackground(0xFF304050);
        s.setFog(HAZE, 2, 9);
        s.setBlockLight(0xFFB060, 0.8);
        s.add(s.createAmbientLight(0xC0D0FF, 0.5));
        DirectionalLight sun = s.createDirectionalLight(0xFFF0D0, 0.8);
        sun.setDirection(-0.3, -0.5, -1);
        s.add(sun);
        Texture map = s.createTexture(64, 64, noise).withMipmaps(6);
        s.add(s.createMesh(lit(s, -0.9, 0, 0, 0.9, 0.6f, 0.4f), rough(s).setMap(map)));
        s.add(s.createMesh(lit(s, 0, 0, 0.9, 0.9, 0.3f, 0.8f), rough(s).setLightMap(s.createTexture(16, 16, table()))));
        s.add(s.createMesh(quad(s, -0.9, -0.9, 0.2, 0.2, 1), flat(s, TOP).setTransparent(true).setOpacity(0.4).setMap(map)));
        Panel3D p = s.createPanel();
        p.getElement().setInnerHTML("<div style='width:80px;height:60px;background:rgba(20,200,90,0.6);border-radius:12px'></div>");
        p.setPosition(0.4, -0.4, 1.5);
        s.add(p);
    }

    /**
     * 照明を受けるいろいろな材質 40 個（透ける物も混ぜる）と、環境光・ブロックの光。直射の光は、呼び手が足す（BX-405D: 直射の光があるかで、描くシェーダーが
     * 替わる）。
     */
    private static Material[] shaded(Scene s, Viewport3D v) {
        Random r = new Random(5);
        s.setBackground(0xFF304050);
        s.setFog(HAZE, 3, 9);
        s.setBlockLight(0xFFB060, 0.8);
        s.add(s.createAmbientLight(0xC0D0FF, 0.7));
        Texture map = s.createTexture(16, 16, table()).withFilter(TextureFilter.NEAREST), dark = s.createTexture(16, 16, table());
        Material[] all = new Material[40];
        for (int i = 0; i < all.length; i++) {
            Material m = all[i] = s.createMaterial().setColor(r.nextInt(0x1000000)).setMetalness(r.nextInt(3) / 2.0).setRoughness(i % 4 == 3 ? 0.4 : 1).setUnlit(i % 9 == 8)
                    .setDoubleSided(true);
            if (i % 2 == 0) m.setMap(map);
            if (i % 5 == 0) m.setLightMap(dark);
            if (i % 4 == 1) m.setEmissive(r.nextInt(0x1000000)).setEmissiveIntensity(0.5).setEmissiveVertexColors(i % 8 == 1);
            if (i % 3 == 2) m.setTransparent(true).setOpacity(0.6);
            BufferGeometry g = quad(s, -0.4, -0.4, 0.4, 0.4, 0);
            float[] color = new float[12], light = new float[8];
            for (int k = 0; k < 12; k++) color[k] = 0.4f + 0.6f * r.nextFloat();
            for (int k = 0; k < 8; k++) light[k] = r.nextFloat();
            g.setAttribute("color", new BufferAttribute(color, 3)).setAttribute("light", new BufferAttribute(light, 2));
            g.update();
            var mesh = s.createMesh(g, m);
            mesh.setPosition(r.nextDouble() * 1.6 - 0.8, r.nextDouble() * 1.6 - 0.8, i * 0.05);
            mesh.setRotation(r.nextDouble() - 0.5, r.nextDouble() - 0.5, r.nextDouble() * 6);
            s.add(mesh);
        }
        return all;
    }

    /** どこにも届かない光を足しても、絵は丸めの 1 段しか変わらない: 直射の光の無い世界の軽いシェーダーと、ある世界のシェーダーが、同じ式で描く。 */
    public static void aLightThatReachesNothingChangesNothing(RenderBackend to) {
        for (ColorSpace id : ColorSpace.values()) {
            int[][] seen = new int[3][];
            for (int k = 0; k < 3; k++) {
                int lamps = k;
                seen[k] = shot(to, (s, v) -> {
                    s.setWorkingColorSpace(id);
                    shaded(s, v);
                    if (lamps == 0) return;
                    PointLight lamp = s.createPointLight(0xFFFFFF, lamps == 1 ? 5 : 0, 1); // 範囲の外の光か、強さ 0 の光
                    lamp.setPosition(0, 0, lamps == 1 ? 50 : 1);
                    s.add(lamp);
                });
            }
            agree(Map.of(id + " 範囲の外の光", seen[0]), Map.of(id + " 範囲の外の光", seen[1]), 1, 0);
            assertArrayEquals(seen[0], seen[2], id + " 強さ 0 の光");
        }
    }

    /** 光を点ける・消す・隠すのと、粗さ・光る色・透け方を変えるのを続けた絵が、毎フレーム、初めからその設定で作った場面の絵と 1 画素も違わない。 */
    public static void switchingLightsDrawsLikeAFreshScene(RenderBackend to) {
        record Step(double sun, boolean lamp, double rough, int glow, boolean clear) {
            void on(DirectionalLight light, PointLight bulb, Material[] m) {
                light.setIntensity(sun);
                bulb.setVisible(lamp);
                for (int i = 0; i < m.length; i += 7) m[i].setRoughness(rough).setEmissive(glow).setEmissiveIntensity(1).setTransparent(clear);
            }
        }
        Step[] steps = {new Step(0, false, 1, 0, false), new Step(0.8, false, 1, 0, false), new Step(0, false, 1, 0, false), new Step(0, true, 1, 0, true), new Step(0, false, 0.4, 0, true),
                new Step(0, false, 1, 0x203010, true), new Step(0.5, true, 0.4, 0x203010, false), new Step(0, false, 1, 0, false)};
        DirectionalLight[] sun = new DirectionalLight[1];
        PointLight[] lamp = new PointLight[1];
        Material[][] all = new Material[1][];
        Build scene = (s, v) -> {
            all[0] = shaded(s, v);
            s.add(sun[0] = s.createDirectionalLight(0xFFF0D0, 0));
            sun[0].setDirection(-0.3, -0.5, -1);
            s.add(lamp[0] = s.createPointLight(0xFF8040, 4, 6));
            lamp[0].setPosition(0, 0, 3);
        };
        try (StandaloneHost host = page(scene)) {
            DirectionalLight light = sun[0];
            PointLight bulb = lamp[0];
            Material[] m = all[0];
            int[][] seen = new int[steps.length][];
            for (int k = 0; k < steps.length; k++) {
                Step step = steps[k];
                step.on(light, bulb, m);
                host.frame(1000 + 16 * k, to, true);
                seen[k] = to.pixmap().pixels().clone();
                assertArrayEquals(shot(to, (s, v) -> {
                    scene.into(s, v);
                    step.on(sun[0], lamp[0], all[0]);
                }), seen[k], k + " 番目 " + step);
            }
            for (int k = 1; k < steps.length; k++) assertFalse(Arrays.equals(seen[k - 1], seen[k]), k + " 番目は、前と違う絵のはず");
            assertArrayEquals(seen[0], seen[steps.length - 1]);
        }
    }

    /** 光の表を書き換える・外す・捨てると、次のフレームの絵が変わる。 */
    public static void changingTheLightMap(RenderBackend to) {
        Texture[] table = new Texture[1];
        Material[] m = new Material[1];
        try (StandaloneHost host = page((s, v) -> {
            table[0] = s.createTexture(2, 2, new int[] {-1, -1, -1, -1});
            m[0] = flat(s, 0xFFFFFF).setLightMap(table[0]);
            s.add(s.createMesh(lit(s, -1, -1, 1, 1, 1, 0), m[0]));
        })) {
            int[] at = {1000};
            Runnable[] steps = {() -> { }, () -> table[0].update(0, 1, 1, 1, new int[] {0xFF000000 | TOP}), () -> m[0].setLightMap(null), () -> m[0].setLightMap(table[0]), () -> table[0].dispose()};
            int[] want = {0xFFFFFF, TOP, 0xFFFFFF, TOP, 0xFFFFFF};
            for (int k = 0; k < steps.length; k++) {
                steps[k].run();
                host.frame(at[0] += 16, to, false);
                assertEquals(0xFF000000 | want[k], to.pixmap().pixels()[MID * SIZE + MID], k + " 番目");
            }
            assertNull(m[0].getLightMap(), "捨てた表は外れる");
        }
    }
}
