package io.github.bulixengine.test_support.renderer_checks.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.PixelDifference;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.extension.scene3d.Blending;
import io.github.bulixengine.extension.scene3d.BufferAttribute;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.DepthFunc;
import io.github.bulixengine.extension.scene3d.FogShape;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.OrthographicCamera;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.TextureAtlas;
import io.github.bulixengine.extension.scene3d.TextureFilter;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Supplier;

/**
 * BX-213M: 材質の重ね方・縮小した画像・画像の一部の更新・霧の形を、公開 API で組んだ場面を描いて確かめる（CPU・GL・Vulkan の試験が同じ場面を使う）。
 * 期待する色は、設定の意味（線形の光での足し算・掛け算、奥行きの比べ方）の式から求める。描いた絵は呼び手へ返し、描画器どうしでも比べる。
 */
public final class SceneMaterialCheck {
    public static final int SIZE = 64, MID = SIZE / 2;
    /** 縮小した画像の 2 つの段の間を、画素ごとに違う割合で混ぜる場面。 */
    public static final String SHRUNK = "いろいろ混ぜて、縮小した画像も引く場面";
    private static final int RED = 0xC02010, GREEN = 0x20B040, BLUE = 0x3050D0;

    interface Build { void into(Scene s, Viewport3D v); }

    record Want(int x, int y, int rgb) { }

    /** 名前つきの場面と、いくつかの画素の期待する色（無ければ、描画器どうしの比較だけに使う）。 */
    record Case(String name, Build build, Want... wants) { }

    private SceneMaterialCheck() { }

    // ---------------------------------------------------------------- 式

    private static double lin(int v) {
        double x = v / 255.0;
        return x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    }

    private static double[] lin3(int rgb) { return new double[] {lin(rgb >> 16 & 255), lin(rgb >> 8 & 255), lin(rgb & 255)}; }

    private interface Mix { double of(double a, double b); }

    /** 線形の光の {@code a} と {@code b} を成分ごとに合わせた、表示の色。 */
    private static int rgb(int a, int b, Mix mix) {
        double[] x = lin3(a), y = lin3(b);
        int out = 0;
        for (int i = 0; i < 3; i++) {
            double v = Math.clamp(mix.of(x[i], y[i]), 0, 1);
            out = out << 8 | (int) Math.round(255 * (v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055));
        }
        return out;
    }

    private static double smooth(double near, double far, double at) {
        double t = Math.clamp((at - near) / (far - near), 0, 1);
        return t * t * (3 - 2 * t);
    }

    static Want mid(int rgb) { return new Want(MID, MID, rgb); }

    // ---------------------------------------------------------------- 部品

    /** 窓の座標（-1〜1）の四角。{@code shade} があれば、全ての頂点の色（表示の灰色の値 0〜1）。 */
    static BufferGeometry quad(Scene s, double x0, double y0, double x1, double y1, double z, float... shade) {
        return mapped(s, x0, y0, x1, y1, z, new float[] {0, 1, 1, 1, 1, 0, 0, 0}, shade);
    }

    private static BufferGeometry mapped(Scene s, double x0, double y0, double x1, double y1, double z, float[] uv, float... shade) {
        BufferGeometry g = s.createBufferGeometry();
        float l = (float) x0, b = (float) y0, r = (float) x1, t = (float) y1, d = (float) z;
        g.setAttribute("position", new BufferAttribute(new float[] {l, b, d, r, b, d, r, t, d, l, t, d}, 3));
        g.setAttribute("uv", new BufferAttribute(uv, 2));
        if (shade.length > 0) {
            float[] c = new float[12];
            Arrays.fill(c, shade[0]);
            g.setAttribute("color", new BufferAttribute(c, 3));
        }
        g.setIndex(new int[] {0, 1, 2, 0, 2, 3});
        g.update();
        return g;
    }

    static Material flat(Scene s, int rgb) { return s.createMaterial().setUnlit(true).setColor(rgb).setDoubleSided(true); }

    static Mesh full(Scene s, double z, Material m) {
        Mesh mesh = s.createMesh(quad(s, -1, -1, 1, 1, z), m);
        s.add(mesh);
        return mesh;
    }

    private static Case over(String name, int base, int top, double opacity, Blending mode, int want) {
        return new Case(name, (s, v) -> {
            full(s, 0, flat(s, base));
            full(s, 1, flat(s, top).setOpacity(opacity).setBlending(mode));
        }, mid(want));
    }

    // ---------------------------------------------------------------- 場面

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        double half = 128 / 255.0; // 不透明さは 8 bit で持つ
        out.add(over("足し算", 0x404040, 0x800000, 1, Blending.ADDITIVE, rgb(0x404040, 0x800000, Double::sum)));
        out.add(over("足し算 半分", 0x404040, 0x8020C0, 0.5, Blending.ADDITIVE, rgb(0x404040, 0x8020C0, (a, b) -> a + b * half)));
        out.add(over("足し算 あふれる", 0xE0E0E0, 0xF0C080, 1, Blending.ADDITIVE, rgb(0xE0E0E0, 0xF0C080, Double::sum)));
        out.add(over("掛け算", 0x80A0C0, 0xC04080, 1, Blending.MULTIPLY, rgb(0x80A0C0, 0xC04080, (a, b) -> a * b)));
        out.add(over("掛け算 半分", 0x80A0C0, 0xC04080, 0.5, Blending.MULTIPLY, rgb(0x80A0C0, 0xC04080, (a, b) -> a * (b * half + 1 - half))));
        out.add(new Case("足し算を 2 枚と、間のふつうの重ね", (s, v) -> {
            full(s, 0, flat(s, 0x203040));
            full(s, 1, flat(s, 0x400000).setBlending(Blending.ADDITIVE));
            full(s, 2, flat(s, 0x406080).setTransparent(true).setOpacity(0.5));
            full(s, 3, flat(s, 0x004000).setBlending(Blending.ADDITIVE));
        }, mid(rgb(rgb16(0x203040, 0x400000, half, 0x406080), 0x004000, Double::sum))));
        out.add(new Case("背景への足し算", (s, v) -> {
            s.setBackground(0xFF204060);
            full(s, 0, flat(s, 0x604020).setBlending(Blending.ADDITIVE));
        }, mid(rgb(0x204060, 0x604020, Double::sum))));
        out.add(new Case("背景の無い窓への足し算", (s, v) -> full(s, 0, flat(s, 0x604020).setBlending(Blending.ADDITIVE))));

        for (DepthFunc f : DepthFunc.values()) {
            for (boolean glass : new boolean[] {false, true}) out.add(depthFunc(f, glass));
        }
        out.add(new Case("斜めの同じ面の重ね", (s, v) -> {
            tilted(s, v);
            BufferGeometry g = quad(s, -1, -1, 1, 1, 0);
            s.add(turned(s.createMesh(g, flat(s, RED))));
            s.add(turned(s.createMesh(g, flat(s, GREEN).setAlphaTest(0.5))));
        }, new Want(MID, MID, GREEN), new Want(20, 25, GREEN), new Want(43, 37, GREEN)));

        overlays(out);
        out.add(new Case("照明を受ける両面の材質だけの場面", (s, v) -> {
            tilted(s, v);
            s.add(s.createDirectionalLight(0xFFFFFF, 1));
            s.add(s.createMesh(s.createSphereGeometry(1, 24, 16), s.createMaterial().setColor(0xC0C0C0).setDoubleSided(true)));
        }));
        out.add(new Case("透ける物の奥行き 書かない", (s, v) -> frontThenBack(s, false), mid(GREEN)));
        out.add(new Case("透ける物の奥行き 書く", (s, v) -> frontThenBack(s, true), mid(RED)));
        out.add(new Case("不透明の物が奥行きを書かない", (s, v) -> {
            full(s, 1, flat(s, RED).setDepthWrite(false));
            full(s, 0, flat(s, BLUE).setAlphaTest(0.5)); // 切り抜きは不透明の後に描く
        }, mid(BLUE)));
        int water = rgb(RED, BLUE, (a, b) -> a * (1 - half) + b * half);
        out.add(new Case("奥行きだけを書く", (s, v) -> { // ボートの中の水: 見えない面が、後から描く水だけを隠す
            full(s, 0, flat(s, RED));
            s.add(s.createMesh(quad(s, -1, -1, 0, 1, 1), flat(s, GREEN).setColorWrite(false)));
            full(s, 0.5, flat(s, BLUE).setTransparent(true).setOpacity(0.5));
        }, new Want(16, MID, RED), new Want(48, MID, water)));

        out.add(offset("手前へずらす", false, DepthFunc.LESS, 0, -1, GREEN));
        out.add(offset("奥へずらす", false, DepthFunc.LESS_EQUAL, 0, 1, RED));
        out.add(offset("傾きの無い面では、傾きの分は効かない", false, DepthFunc.LESS, -1, 0, RED));
        out.add(offset("斜めの面を傾きの分だけ手前へ", true, DepthFunc.LESS, -1, 0, GREEN));
        out.add(offset("斜めの面を傾きの分だけ奥へ", true, DepthFunc.LESS_EQUAL, 1, 0, RED));

        float shade = 128 / 255f;
        double dark = lin(128), glow = Math.round(255 / 4.0) / 255.0 * 4;
        out.add(new Case("光る色に頂点の色を掛けない", (s, v) -> s.add(s.createMesh(quad(s, -1, -1, 1, 1, 0, shade), flat(s, RED).setEmissive(0x104060).setEmissiveIntensity(1))),
                mid(rgb(RED, 0x104060, (a, b) -> a * dark + b * glow))));
        out.add(new Case("光る色に頂点の色を掛ける", (s, v) -> s.add(s.createMesh(quad(s, -1, -1, 1, 1, 0, shade),
                flat(s, RED).setEmissive(0x104060).setEmissiveIntensity(1).setEmissiveVertexColors(true))), mid(rgb(RED, 0x104060, (a, b) -> (a + b * glow) * dark))));

        mipmaps(out);
        fog(out);
        out.add(new Case("いろいろ混ぜた場面", (s, v) -> mixture(s, v, 0)));
        out.add(new Case(SHRUNK, (s, v) -> mixture(s, v, 5)));
        return out;
    }

    /**
     * 別のシェーダーで描く種類（色だけ・光の表を引く・照明を受ける。BX-405C）の材質で、斜めの球の同じ面を重ねる。位置が 1 ビットでも違えば、奥行きが同じ所だけを
     * 描く 2 枚目に穴が空く。
     */
    private static void overlays(List<Case> out) {
        List<Want> disc = new ArrayList<>();
        for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) if (Math.hypot(x + 0.5 - MID, y + 0.5 - MID) < 0.8 * MID) disc.add(new Want(x, y, GREEN));
        String[] kinds = {"色だけ", "光の表", "照明"};
        for (int below = 0; below < 3; below++) {
            for (int above = 0; above < 2; above++) {
                if (below == above) continue;
                int b = below, a = above;
                out.add(new Case("別の種類の重ね " + kinds[b] + " → " + kinds[a], (s, v) -> {
                    tilted(s, v);
                    s.add(s.createDirectionalLight(0xFFFFFF, 1));
                    BufferGeometry ball = s.createSphereGeometry(1, 40, 24);
                    for (int layer = 0; layer < 2; layer++) {
                        int kind = layer == 0 ? b : a;
                        Material m = s.createMaterial().setColor(layer == 0 ? RED : GREEN).setUnlit(kind < 2);
                        if (kind == 1) m.setLightMap(s.createTexture(1, 1, new int[] {0xFFFFFFFF}));
                        s.add(turned(s.createMesh(ball, layer == 0 ? m : m.setDepthFunc(DepthFunc.EQUAL))));
                    }
                }, disc.toArray(Want[]::new)));
            }
        }
    }

    /** {@code (a + b) × (1 - k) + c × k} の表示の色。 */
    private static int rgb16(int a, int b, double k, int c) {
        double[] x = lin3(a), y = lin3(b), z = lin3(c);
        int out = 0;
        for (int i = 0; i < 3; i++) {
            double v = (x[i] + y[i]) * (1 - k) + z[i] * k;
            out = out << 8 | (int) Math.round(255 * (1.055 * Math.pow(v, 1 / 2.4) - 0.055));
        }
        return out;
    }

    /** 手前・同じ所・奥の 3 つの帯へ、比べ方 {@code f} の面を重ねる。 */
    private static Case depthFunc(DepthFunc f, boolean glass) {
        boolean behind = switch (f) { case GREATER, GREATER_EQUAL, NOT_EQUAL, ALWAYS -> true; default -> false; };
        boolean same = switch (f) { case EQUAL, LESS_EQUAL, GREATER_EQUAL, ALWAYS -> true; default -> false; };
        boolean before = switch (f) { case LESS, LESS_EQUAL, NOT_EQUAL, ALWAYS -> true; default -> false; };
        return new Case("比べ方 " + f + (glass ? "（透ける）" : ""), (s, v) -> {
            Material base = flat(s, RED);
            s.add(s.createMesh(quad(s, -1, -1, -0.375, 1, 1), base));
            s.add(s.createMesh(quad(s, -0.375, -1, 0.375, 1, 0), base));
            s.add(s.createMesh(quad(s, 0.375, -1, 1, 1, -1), base));
            Material top = flat(s, GREEN).setDepthFunc(f);
            full(s, 0, glass ? top.setTransparent(true) : top.setAlphaTest(0.5));
        }, new Want(10, MID, behind ? GREEN : RED), new Want(MID, MID, same ? GREEN : RED), new Want(54, MID, before ? GREEN : RED));
    }

    private static void frontThenBack(Scene s, boolean write) {
        BufferGeometry g = s.createBufferGeometry(); // 1 つの形の中で、手前の面を先に描く
        g.setAttribute("position", new BufferAttribute(new float[] {-1, -1, 1, 1, -1, 1, 1, 1, 1, -1, 1, 1, -1, -1, 0, 1, -1, 0, 1, 1, 0, -1, 1, 0}, 3));
        float[] c = new float[24];
        for (int i = 0; i < 8; i++) for (int k = 0; k < 3; k++) c[i * 3 + k] = ((i < 4 ? RED : GREEN) >> 16 - 8 * k & 255) / 255f;
        g.setAttribute("color", new BufferAttribute(c, 3));
        g.setIndex(new int[] {0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7});
        g.update();
        s.add(s.createMesh(g, flat(s, 0xFFFFFF).setTransparent(true).setDepthWrite(write)));
    }

    private static void tilted(Scene s, Viewport3D v) {
        PerspectiveCamera c = s.createPerspectiveCamera(40, 0.1, 100);
        c.setPosition(0, 0, 3);
        c.lookAt(0, 0, 0);
        v.setCamera(c);
    }

    private static Mesh turned(Mesh m) {
        m.setRotation(0.5, 0.7, 0.2);
        return m;
    }

    private static Case offset(String name, boolean tilted, DepthFunc f, double factor, double units, int want) {
        return new Case(name, (s, v) -> {
            BufferGeometry g = quad(s, -1, -1, 1, 1, 0);
            Mesh base = s.createMesh(g, flat(s, RED)), top = s.createMesh(g, flat(s, GREEN).setAlphaTest(0.5).setDepthFunc(f).setPolygonOffset(factor, units));
            if (tilted) {
                tilted(s, v);
                turned(base);
                turned(top);
            }
            s.add(base);
            s.add(top);
        }, new Want(MID, MID, want), new Want(27, 38, want));
    }

    /** {@code n} 画素四方の、{@code a} と {@code b} の市松模様。 */
    static int[] checker(int n, int a, int b) {
        int[] px = new int[n * n];
        for (int i = 0; i < px.length; i++) px[i] = (i % n + i / n) % 2 == 0 ? a : b;
        return px;
    }

    private static void mipmaps(List<Case> out) {
        int gray = rgb(0xFFFFFF, 0, (a, b) -> a / 2), white = 0xFFFFFFFF, black = 0xFF000000;
        for (TextureFilter filter : TextureFilter.values()) {
            // 64 画素の絵を 16 画素に: どの画素も 4 × 4 画素の平均（線形の光で）
            out.add(new Case("縮小した画像 " + filter, (s, v) -> s.add(s.createMesh(quad(s, -0.25, -0.25, 0.25, 0.25, 0),
                    flat(s, 0xFFFFFF).setMap(s.createTexture(64, 64, checker(64, white, black)).withFilter(filter).withMipmaps(6)))),
                    new Want(24, 24, gray), mid(gray), new Want(39, 39, gray), new Want(30, 37, gray)));
        }
        out.add(new Case("縮小した画像の繰り返し", (s, v) -> s.add(s.createMesh(mapped(s, -1, -1, 1, 1, 0, new float[] {0, 4, 4, 4, 4, 0, 0, 0}),
                flat(s, 0xFFFFFF).setMapRepeat(true).setMap(s.createTexture(64, 64, checker(64, white, black)).withMipmaps(6)))),
                new Want(0, 0, gray), new Want(15, 16, gray), new Want(16, 15, gray), new Want(MID, MID, gray), new Want(47, 48, gray), new Want(63, 63, gray)));
        // 透ける画素の色は、縮めても混ざらない: 赤と、不透明さ 0 の緑
        int faded = rgb(RED, 0x404040, (a, b) -> (a + b) / 2);
        out.add(new Case("縮小した画像の透ける画素", (s, v) -> {
            full(s, 0, flat(s, 0x404040));
            s.add(s.createMesh(quad(s, -0.25, -0.25, 0.25, 0.25, 1), flat(s, 0xFFFFFF).setTransparent(true)
                    .setMap(s.createTexture(64, 64, checker(64, 0xFF000000 | RED, 0x0000FF00)).withMipmaps(6))));
        }, mid(faded), new Want(25, 38, faded)));
        out.add(new Case("絵の表の縮小", (s, v) -> {
            TextureAtlas atlas = new TextureAtlas(16, 4, 2);
            int[] colors = {RED, GREEN, BLUE, 0xFFFFFF};
            for (int c : colors) {
                int[] tile = new int[256];
                Arrays.fill(tile, 0xFF000000 | c);
                atlas.add(tile);
            }
            Material m = flat(s, 0xFFFFFF).setMap(atlas.createTexture(s));
            for (int i = 0; i < 64; i++) { // 16 画素の絵を 4 画素ずつ、少しずつずらして並べる
                int t = i % 4;
                double x = -0.98 + i % 8 * 0.25, y = -0.98 + i / 8 * 0.25;
                s.add(s.createMesh(mapped(s, x, y, x + 0.125, y + 0.125, 0, new float[] {atlas.u(t, 0), atlas.v(t, 1), atlas.u(t, 1), atlas.v(t, 1),
                        atlas.u(t, 1), atlas.v(t, 0), atlas.u(t, 0), atlas.v(t, 0)}), m));
            }
        }, tiles()));
    }

    /** 並べた絵のうち、画素の中心が中にある所は全て、隣の絵の色の混ざらない色。 */
    private static Want[] tiles() {
        int[] colors = {RED, GREEN, BLUE, 0xFFFFFF};
        List<Want> out = new ArrayList<>();
        for (int py = 0; py < SIZE; py++) {
            for (int px = 0; px < SIZE; px++) {
                double x = (px + 0.5) / MID - 1 + 0.98, y = 1 - (py + 0.5) / MID + 0.98;
                if (x < 0 || y < 0 || x % 0.25 > 0.125 || y % 0.25 > 0.125) continue;
                out.add(new Want(px, py, colors[((int) (y / 0.25) * 8 + (int) (x / 0.25)) % 4]));
            }
        }
        return out.toArray(Want[]::new);
    }

    /** 仰角 {@code up} 度・距離 1.2 の面を、近 0.5・遠 1.5 の霧の中で見る。 */
    private static void fogged(Scene s, Viewport3D v, double up, FogShape shape, int rgb, Blending mode) {
        double a = Math.toRadians(up), y = Math.sin(a), z = -Math.cos(a);
        PerspectiveCamera c = s.createPerspectiveCamera(10, 0.1, 100);
        c.setPosition(0, 0, 0);
        c.lookAt(0, y, z);
        v.setCamera(c);
        if (shape == null) s.setFog(0x8090A0, 0.5, 1.5);
        else s.setFog(0x8090A0, 0.5, 1.5, shape);
        for (boolean top : new boolean[] {false, true}) {
            if (top && mode == null) continue;
            Mesh m = s.createMesh(quad(s, -1, -1, 1, 1, 0), top ? flat(s, rgb).setBlending(mode) : mode == null ? flat(s, rgb) : flat(s, 0x506070).setFog(false));
            double r = top ? 1.2 : mode == null ? 1.2 : 1.3;
            m.setPosition(0, y * r, z * r);
            m.setRotation(a, 0, 0);
            s.add(m);
        }
    }

    private static void fog(List<Case> out) {
        int c = 0x402010, haze = 0x8090A0;
        for (int up : new int[] {0, 30, 45, 75}) {
            double a = Math.toRadians(up);
            double ball = smooth(0.5, 1.5, 1.2), can = smooth(0.5, 1.5, 1.2 * Math.max(Math.cos(a), Math.sin(a)));
            out.add(new Case("霧 仰角 " + up, (s, v) -> fogged(s, v, up, null, c, null), mid(rgb(c, haze, (x, y) -> x + (y - x) * ball))));
            out.add(new Case("円筒の霧 仰角 " + up, (s, v) -> fogged(s, v, up, FogShape.CYLINDER, c, null), mid(rgb(c, haze, (x, y) -> x + (y - x) * can))));
            if (up != 45) continue;
            out.add(new Case("霧の中の足し算", (s, v) -> fogged(s, v, up, FogShape.CYLINDER, c, Blending.ADDITIVE), mid(rgb(0x506070, c, (x, y) -> x + y * (1 - can)))));
            out.add(new Case("霧の中の掛け算", (s, v) -> fogged(s, v, up, FogShape.CYLINDER, c, Blending.MULTIPLY),
                    mid(rgb(0x506070, c, (x, y) -> x * (y + (1 - y) * can)))));
        }
    }

    /** 全ての設定をばらばらに選んだ 160 個（描画器どうしの比較だけに使う）。 */
    static void mixture(Scene s, Viewport3D v, int levels) {
        Random r = new Random(11);
        PerspectiveCamera c = s.createPerspectiveCamera(50, 0.1, 50);
        c.setPosition(0.6, 0.8, 3.2);
        c.lookAt(0, 0, 0);
        v.setCamera(c);
        s.setBackground(0xFF182028);
        s.setFog(0x405060, 1.5, 6, FogShape.CYLINDER);
        s.add(s.createAmbientLight(0xFFFFFF, 0.4));
        s.add(s.createDirectionalLight(0xFFFFFF, 1));
        Texture[] maps = new Texture[4];
        for (int k = 0; k < 4; k++) {
            int[] px = new int[32 * 32];
            for (int i = 0; i < px.length; i++) px[i] = (k == 3 && r.nextInt(3) == 0 ? 0 : 0xFF000000) | r.nextInt(0x1000000);
            maps[k] = s.createTexture(32, 32, px).withFilter(k % 2 == 0 ? TextureFilter.LINEAR : TextureFilter.NEAREST).withMipmaps(k == 0 ? 0 : levels);
        }
        BufferGeometry[] shapes = {s.createSphereGeometry(0.2, 12, 8), quad(s, -0.3, -0.3, 0.3, 0.3, 0), quad(s, -0.3, -0.3, 0.3, 0.3, 0, 0.7f), s.createBoxGeometry(0.3, 0.3, 0.3)};
        for (int i = 0; i < 160; i++) {
            Material m = s.createMaterial().setColor(r.nextInt(0x1000000)).setDoubleSided(i % 3 == 0).setUnlit(i % 4 == 0).setFog(i % 9 != 0);
            if (i % 2 == 0) m.setMap(maps[r.nextInt(4)]).setMapRepeat(i % 4 == 0);
            if (i % 5 == 0) m.setTransparent(true).setOpacity(0.5);
            if (i % 7 == 0) m.setAlphaTest(0.4);
            if (i % 6 == 1) m.setBlending(Blending.values()[r.nextInt(3)]).setOpacity(0.7);
            if (i % 11 == 0) m.setDepthFunc(DepthFunc.values()[r.nextInt(8)]);
            if (i % 13 == 0) m.setDepthWrite(r.nextBoolean());
            if (i % 40 == 7) m.setColorWrite(false);
            if (i % 8 == 3) m.setPolygonOffset(r.nextInt(5) - 2, r.nextInt(9) - 4);
            if (i % 10 == 1) m.setEmissive(0x303010).setEmissiveIntensity(1).setEmissiveVertexColors(r.nextBoolean());
            Mesh mesh = s.createMesh(shapes[r.nextInt(4)], m);
            mesh.setPosition(r.nextDouble() * 2.4 - 1.2, r.nextDouble() * 2.4 - 1.2, r.nextDouble() * 2 - 1);
            mesh.setRotation(r.nextDouble() * 6, r.nextDouble() * 6, 0);
            s.add(mesh);
        }
    }

    // ---------------------------------------------------------------- 描いて比べる

    static StandaloneHost page(Build build) {
        StandaloneHost host = new StandaloneHost("<body style='margin:0;background:#102030'><viewport-3d id='v' style='display:block;width:" + SIZE + "px;height:" + SIZE
                + "px'></viewport-3d>", SIZE, SIZE);
        Scene3D api = TestScenes.api(host);
        Scene s = api.createScene();
        Viewport3D v = api.viewport("v").orElseThrow();
        v.setScene(s);
        OrthographicCamera c = s.createOrthographicCamera(2, 0.1, 100);
        c.setPosition(0, 0, 5);
        c.lookAt(0, 0, 0);
        v.setCamera(c);
        build.into(s, v);
        return host;
    }

    /** 全ての場面を描き、期待する色（成分の差 {@code tolerance} まで）と比べる。描いた絵を、場面の名前ごとに返す。 */
    public static Map<String, int[]> run(RenderBackend to, int tolerance) { return run(cases(), to, tolerance); }

    static Map<String, int[]> run(List<Case> cases, RenderBackend to, int tolerance) {
        Map<String, int[]> shots = new LinkedHashMap<>();
        List<String> wrong = new ArrayList<>();
        for (Case c : cases) {
            try (StandaloneHost host = page(c.build)) {
                host.frame(1000, to, true);
                int[] px = to.pixmap().pixels().clone();
                assertNull(shots.put(c.name, px), c.name);
                int bad = 0;
                for (Want w : c.wants) {
                    int got = px[w.y * SIZE + w.x];
                    if (PixelDifference.channel(got, 0xFF000000 | w.rgb) > tolerance && bad++ < 3) {
                        wrong.add(String.format("%s (%d,%d): %06x、式では %06x", c.name, w.x, w.y, got & 0xFFFFFF, w.rgb));
                    }
                }
            }
        }
        assertEquals(List.of(), wrong);
        return shots;
    }

    /** 2 つの描画器の絵の、差が {@code limit} を超える画素の数が、場面ごとに {@code allowed} 以下。 */
    public static void agree(Map<String, int[]> a, Map<String, int[]> b, int limit, int allowed) {
        assertEquals(a.keySet(), b.keySet());
        List<String> wrong = new ArrayList<>();
        a.forEach((name, x) -> {
            int[] y = b.get(name);
            int n = 0, worst = 0;
            for (int i = 0; i < x.length; i++) {
                int d = PixelDifference.channel(x[i], y[i]);
                worst = Math.max(worst, d);
                if (d > limit) n++;
            }
            if (n > allowed) wrong.add(name + ": " + n + " 画素（最大の差 " + worst + "）");
        });
        assertEquals(List.of(), wrong);
    }

    /** 全ての場面が式の色になり、CPU の描画器とも同じ絵（縁の違いだけを許す）。 */
    public static void sameAsTheCpu(GpuUnderTest gpu) {
        gpu.with(SIZE, SIZE, b -> agree(run(b, 1), run(new SoftwareRenderBackend(SIZE, SIZE), 1), 12, 40));
    }

    /** CPU で動く Mesa の OpenGL が縮小した段を選ぶときの、近似の差（{@link #sameAsOpenGl}）。 */
    private static final int MESA_LEVELS = 6;

    /**
     * OpenGL と、GPU では 1 画素も違わない。CPU で動く Mesa の OpenGL（llvmpipe）だけは、縮小した段を選ぶ log2 を {@code 指数 + (仮数 - 1)} で近似する
     * （最大 0.043 段。Vulkan の lavapipe と、こちらの CPU の描画は正しい log2）ので、段の間を混ぜる場面に {@value #MESA_LEVELS} 階調まで、ほかは丸めの 1 を許す。
     */
    public static void sameAsOpenGl(GpuUnderTest gpu, GpuUnderTest openGl) {
        Map<String, int[]> got = new LinkedHashMap<>(), want = new LinkedHashMap<>();
        gpu.with(SIZE, SIZE, b -> got.putAll(run(b, 1)));
        openGl.with(SIZE, SIZE, b -> want.putAll(run(b, 1)));
        int rounding = openGl.rounding();
        if (rounding > 0) agree(Map.of(SHRUNK, got.remove(SHRUNK)), Map.of(SHRUNK, want.remove(SHRUNK)), MESA_LEVELS, 0);
        agree(got, want, rounding, 0);
    }

    /** 画像の一部を書き換え続けた絵が、書き換え後の画素から作った画像の絵と、毎フレーム 1 画素も違わない。 */
    public static void updates(RenderBackend to) {
        for (int levels : new int[] {0, 7}) {
            for (TextureFilter filter : TextureFilter.values()) {
                Random r = new Random(levels + 1);
                int w = 100, h = 70; // 升目の倍数でも、2 の累乗でもない
                int[] now = new int[w * h];
                for (int i = 0; i < now.length; i++) now[i] = r.nextInt() | (r.nextInt(3) == 0 ? 0 : 0xFF000000);
                Texture[] live = new Texture[1];
                try (StandaloneHost host = page((s, v) -> show(s, live[0] = s.createTexture(w, h, now).withFilter(filter).withMipmaps(levels)))) {
                    for (int k = 0; k < 12; k++) {
                        for (int n = k % 4; n > 0; n--) { // 1 フレームに 0〜3 回
                            int x = r.nextInt(w), y = r.nextInt(h), cw = 1 + r.nextInt(k == 9 ? w - x : Math.min(20, w - x)), ch = 1 + r.nextInt(k == 9 ? h - y : Math.min(20, h - y));
                            int[] part = new int[cw * ch];
                            for (int i = 0; i < part.length; i++) now[(y + i / cw) * w + x + i % cw] = part[i] = r.nextInt() | 0x80000000;
                            live[0].update(x, y, cw, ch, part);
                            Arrays.fill(part, 0); // 渡した配列は、もう読まない
                        }
                        host.frame(1000 + k * 16, to, true);
                        int[] got = to.pixmap().pixels().clone();
                        try (StandaloneHost fresh = page((s, v) -> show(s, s.createTexture(w, h, now).withFilter(filter).withMipmaps(levels)))) {
                            fresh.frame(1000, to, true);
                            assertArrayEquals(to.pixmap().pixels(), got, filter + " 段 " + levels + " フレーム " + k);
                        }
                    }
                }
            }
        }
    }

    /** 等倍に近い絵と、縮めた絵。 */
    private static void show(Scene s, Texture map) {
        Material m = flat(s, 0xFFFFFF).setMap(map).setTransparent(true);
        s.add(s.createMesh(quad(s, -1, -0.4, 1, 1, 0), m));
        s.add(s.createMesh(quad(s, -0.9, -0.9, -0.5, -0.6, 0), m));
        s.add(s.createMesh(quad(s, 0.1, -0.9, 0.2, -0.8, 0), m));
    }
}
