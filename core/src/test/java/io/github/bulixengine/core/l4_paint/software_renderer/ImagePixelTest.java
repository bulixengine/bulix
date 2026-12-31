package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * CPU の画像の命令（{@code ImageOp}。BX-313K の重さ「中」の不具合）: 標本の位置を 16.16 の固定小数で行の始めと歩みから求め、軸平行では列と行ごとに 1 度だけ
 * 求め、被覆率 1 の内側では距離を解かず、タイルごとに並列に貼る。近道とタイルを切った描画器（画素ごとの式をそのまま解く）と全画素で
 * 一致し、等倍の画像は元の画素をそのまま写し、単色の画像は拡縮・回転しても内側が同じ色になる。
 */
class ImagePixelTest {
    private static final int W = 360, H = 300;

    /** 不透明・半透明の混ざった雑音の画像（事前乗算）。 */
    private static Pixmap noise(int w, int h, long seed) {
        Pixmap pm = new Pixmap(w, h);
        Random r = new Random(seed);
        for (int i = 0; i < w * h; i++) {
            int a = r.nextInt(5) == 0 ? 64 + r.nextInt(192) : 255;
            pm.pixels()[i] = a << 24 | r.nextInt(a + 1) << 16 | r.nextInt(a + 1) << 8 | r.nextInt(a + 1);
        }
        return pm;
    }

    private static Pixmap solid(int w, int h, int premul) {
        Pixmap pm = new Pixmap(w, h);
        java.util.Arrays.fill(pm.pixels(), premul);
        return pm;
    }

    private static final Pixmap NOISE = noise(48, 32, 3), BIG = noise(400, 260, 5), FLAT = solid(20, 20, 0xFF2266AA);

    private static final ImageProvider IMAGES = new ImageProvider() {
        @Override
        public Image load(String src, int boxW, int boxH) {
            Pixmap pm = pixmap(src);
            return pm == null ? null : new Image(pm, pm.width(), pm.height());
        }

        @Override
        public int[] intrinsicSize(String src) {
            Pixmap pm = pixmap(src);
            return pm == null ? null : new int[]{pm.width(), pm.height()};
        }

        private Pixmap pixmap(String src) {
            return switch (src) {
                case "noise.png" -> NOISE;
                case "big.png" -> BIG;
                case "flat.png" -> FLAT;
                default -> null;
            };
        }
    };

    /** 置き方（object-fit・object-position）・拡大と縮小・角の丸み・不透明度・祖先の角丸の切り抜き・回転・反転。 */
    private static String html(String transform) {
        String img = "position:absolute;transform:" + transform + ";";
        return "<style>body{margin:0;background:#fafafa}img{display:block}</style>"
                + "<img src='noise.png' style='" + img + "left:5px;top:5px;width:96px;height:64px'>"
                + "<img src='noise.png' style='" + img + "left:110px;top:5px;width:70px;height:70px;object-fit:contain;background:#ddd'>"
                + "<img src='noise.png' style='" + img + "left:190px;top:5px;width:70px;height:70px;object-fit:cover;object-position:20% 70%;border-radius:12px'>"
                + "<img src='big.png' style='" + img + "left:270px;top:5px;width:80px;height:52px;opacity:.7'>" // 縮小（標本 4 × 4）
                + "<img src='big.png' style='" + img + "left:5px;top:90px;width:150px;height:97px;object-fit:none;object-position:-30px 10px'>"
                + "<img src='big.png' style='" + img + "left:170px;top:90px;width:180px;height:120px;border-radius:30px 8px'>" // 縮小（標本 2 × 2・3 × 3）
                + "<div style='position:absolute;left:20px;top:200px;width:150px;height:90px;overflow:hidden;border-radius:24px'>"
                + "<img src='noise.png' style='" + img + "left:-10px;top:-6px;width:173px;height:111px'></div>"
                + "<img src='flat.png' style='" + img + "left:200px;top:220px;width:61px;height:43px;object-fit:scale-down'>";
    }

    private static int[] render(String html, float dpr, SceneRasterizer.Switches switches) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(IMAGES);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, dpr, switches).images(IMAGES)) {
            view.frame(1000, cpu, true);
            return cpu.pixmap().pixels().clone();
        } finally {
            view.close();
        }
    }

    @Test
    void shortcutsAndStripsDoNotChangeThePicture() {
        SceneRasterizer.Switches plain = SceneRasterizer.Switches.DEFAULT.withFastSolid(false).withStrips(false);
        for (String transform : new String[]{"none", "rotate(10deg)", "rotate(90deg)", "scaleX(-1)", "rotate(-33deg) scale(1.3, .8)"}) {
            for (float dpr : new float[]{1f, 1.25f, 2f}) {
                int[] fast = render(html(transform), dpr, SceneRasterizer.Switches.DEFAULT);
                int[] slow = render(html(transform), dpr, plain);
                assertArrayEquals(slow, fast, transform + " dpr " + dpr);
            }
        }
    }

    /** 等倍・整数の位置の画像は、元の画素をそのまま写す（標本の位置の端数が 0）。 */
    @Test
    void unscaledImageCopiesTheSourcePixels() {
        String html = "<style>body{margin:0;background:#000}</style><img src='noise.png' style='position:absolute;left:17px;top:9px'>";
        int[] px = render(html, 1f, SceneRasterizer.Switches.DEFAULT);
        int[] src = NOISE.pixels();
        for (int y = 0; y < NOISE.height(); y++) {
            for (int x = 0; x < NOISE.width(); x++) {
                int s = src[y * NOISE.width() + x];
                int expected = io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes.over(s, 0xFF000000);
                assertEquals(expected, px[(y + 9) * W + x + 17], "x " + x + " y " + y);
            }
        }
    }

    /** 単色の画像は、拡縮・回転しても箱の被覆率 1 の内側が全てその色（双一次も縮小の平均も色を変えない）。縁は白と画像の色の間。 */
    @Test
    void flatImageStaysFlatUnderScaleAndRotation() {
        for (int[] size : new int[][]{{137, 91}, {9, 7}, {200, 15}}) {
            String html = "<style>body{margin:0;background:#fff}</style><img src='flat.png' style='position:absolute;left:100px;top:100px;"
                    + "width:" + size[0] + "px;height:" + size[1] + "px;transform:rotate(17deg)'>";
            int[] px = render(html, 1f, SceneRasterizer.Switches.DEFAULT);
            int center = px[(100 + size[1] / 2) * W + 100 + size[0] / 2];
            assertEquals(0xFF2266AA, center, size[0] + "x" + size[1]);
            for (int c : px) {
                if (c == 0xFFFFFFFF || c == 0xFF2266AA) continue;
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                assertTrue(r >= 0x22 && g >= 0x66 && b >= 0xAA && (c >>> 24) == 0xFF, Integer.toHexString(c));
            }
        }
    }

    /** 2 倍の拡大の双一次: 黒と白の 2 画素の間は単調に明るくなり、端は端の画素の色。 */
    @Test
    void magnifiedEdgeIsMonotonic() {
        Pixmap two = new Pixmap(2, 1);
        two.pixels()[0] = 0xFF000000;
        two.pixels()[1] = 0xFFFFFFFF;
        ImageProvider p = new ImageProvider() {
            @Override
            public Image load(String src, int boxW, int boxH) {
                return new Image(two, 2, 1);
            }

            @Override
            public int[] intrinsicSize(String src) {
                return new int[]{2, 1};
            }
        };
        String html = "<style>body{margin:0;background:#888}</style><img src='two.png' style='position:absolute;left:0;top:0;width:64px;height:8px'>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK).images(p);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).images(p)) {
            view.frame(1000, cpu, true);
            int[] px = cpu.pixmap().pixels();
            int prev = -1;
            for (int x = 0; x < 64; x++) {
                int v = px[4 * W + x] & 0xFF;
                assertTrue(v >= prev, "x " + x + ": " + v + " < " + prev);
                prev = v;
            }
            assertEquals(0, px[4 * W] & 0xFF, "左の端は黒");
            assertEquals(0xFF, px[4 * W + 63] & 0xFF, "右の端は白");
            assertEquals(0xFF000000, px[4 * W + 10], "左の画素の中心より左は端の画素");
        } finally {
            view.close();
        }
    }
}
