package io.github.bulixengine.test_support.renderer_checks.page_pixels;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.RectStream;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * BX-405F: 描く範囲を全て覆う画像（3D の窓・{@code <img>}）を貼るだけの命令で描き、不透明な画像に全て隠れる図形を描かなくても、どの図形もいつもの
 * シェーダーで描いた絵（{@link RectStream#COVERS} を切った描画器）と 1 画素も違わないこと。働いた回数も見る（働かなければ画素は当然同じになる）。GL と
 * Vulkan の試験が同じ列を使う。
 */
public final class ImageCoverCheck {
    private ImageCoverCheck() { }

    /** 頁の大きさ（CSS px）と倍率。始めの 1 つは Surface の EF9 の頁と同じで、頁が 1281 × 719 画素、3D の絵が 1281 × 720 画素になる。 */
    private static final float[][] SIZES = {{641, 360, 1281f / 641}, {320, 180, 1}, {426, 240, 1.5f}, {320, 180, 1919f / 320}};
    /** 頁の幅が 640.5 画素の大きさ: 右の端の 1 列は、窓も塗りも半分だけ塗る（全面を覆わないので、貼るだけにも、塗りを省くこともしない）。 */
    private static final float[] HALF = {427, 240, 1.5f};

    private static final String WINDOW = "<viewport-3d id='v' style='display:block;width:100%;height:100%'></viewport-3d>";

    /** 描かない図形の数: 字の数で決まるので 3 より多ければよい・箱の縁（CSS px で偶数）が画素に揃う 1 倍と 1.5 倍でだけ 1 つ・縁が奇数なので 1 倍でだけ 1 つ。 */
    private static final long MANY = -1, EVEN_EDGES = -2, ODD_EDGES = -3;
    /** 貼るだけの命令の数: 画像を縮めて貼る倍率では 0、ほかは 1（ここでは確かめない）。 */
    private static final long ANY = -4;

    /** 頁 1 つと、1 フレームの、貼るだけの命令の数・描かない図形の数。{@code background} は場面の背景。 */
    private record Page(String name, String body, int background, long copies, long hidden) { }

    private static Page page(String name, String body, long copies, long hidden) { return new Page(name, body, 0xFF99BBFF, copies, hidden); }

    private static String nested(String inner) {
        return "<body style='margin:0;height:100vh;background:#203040'><div style='height:100%;background:#405060'><div style='height:100%;background:#fff'>" + inner + "</div></div>";
    }

    /** 画素が 1 つずつ違う {@code w × h} の画像（{@code hole} なら 1 画素だけ半透明）。 */
    private static String image(int w, int h, boolean hole) {
        Pixmap p = new Pixmap(w, h);
        java.util.Random rnd = new java.util.Random(w * 31L + h);
        for (int i = 0; i < w * h; i++) p.pixels()[i] = 0xFF000000 | rnd.nextInt(0xFFFFFF);
        if (hole) p.pixels()[w + 1] = 0x80402010;
        try {
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(PngEncoder.encode(p));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static List<Page> pages() {
        String full = "display:block;width:100%;height:100%", hud = "<div style='position:absolute;left:9px;top:7px;width:90px;height:22px;background:#123;color:#fff;border-radius:6px'>HUD 12</div>";
        List<Page> out = new ArrayList<>();
        out.add(page("塗り 3 枚の上の窓", nested(WINDOW), 1, 3));
        out.add(page("窓の上に部品", nested(WINDOW + hud), 1, 3));
        out.add(new Page("背景が半透明の窓は、下の塗りを残す", nested(WINDOW), 0x8099BBFF, 1, 0));
        out.add(page("角の丸い窓", nested(WINDOW.replace("height:100%", "height:100%;border-radius:20px")), 0, 0));
        out.add(page("半透明の窓", nested(WINDOW.replace("height:100%", "height:100%;opacity:.5")), 0, 0));
        out.add(page("半透明のグループの層の中の窓", nested("<div style='height:100%;opacity:.5;background:#080'>" + WINDOW + hud + "</div>"), 1, 1));
        out.add(page("回した窓", nested(WINDOW.replace("height:100%", "height:100%;transform:rotate(3deg)")), 0, 0));
        out.add(page("小さい窓は、すぐ下の塗りだけを隠す", "<body style='margin:0;height:100vh;background:#203040'><div style='margin:12px;width:200px;height:100px;background:#f80'>" + WINDOW + "</div>", 0, EVEN_EDGES));
        out.add(page("端数の位置の小さい窓（箱は CSS px へ丸まる）は、縁が画素に揃わない倍率では塗りを残す", "<body style='margin:0;height:100vh;background:#203040'><div style='margin:10.3px;width:200.4px;height:100.6px;background:#f80'>"
                + WINDOW + "</div>", 0, ODD_EDGES));
        out.add(page("頁より小さい切り抜きの中の、頁より大きい窓", nested("<div style='overflow:hidden;width:70%;height:70%'>" + WINDOW.replace("width:100%;height:100%", "width:200%;height:200%") + "</div>"), 0, 0));
        out.add(page("塗りの前に字がある窓", nested("<p style='position:absolute;margin:0;font-size:20px'>隠れる字 abc</p><div style='position:relative;height:100%'>" + WINDOW + "</div>"), 1, MANY));
        out.add(page("不透明な画像", nested("<img style='" + full + "' src='" + image(40, 30, false) + "'>"), 1, 3));
        out.add(page("1 画素だけ半透明の画像", nested("<img style='" + full + "' src='" + image(41, 30, true) + "'>"), 1, 0));
        out.add(page("最も近い画素で拡大した画像は、塗りを隠すが、貼るだけにはしない", nested("<img style='" + full + ";image-rendering:pixelated' src='" + image(42, 30, false) + "'>"), 0, 3));
        out.add(page("縮めて貼る画像は、塗りを隠すが、貼るだけにはしない", nested("<img style='" + full + "' src='" + image(700, 400, false) + "'>"), ANY, 3));
        out.add(page("影のある箱の中の窓は、箱の外へ出る影を残す", "<body style='margin:0;height:100vh;background:#fff'><div style='margin:20px;width:200px;height:100px;background:#f80;box-shadow:4px 4px 12px 3px #000'>"
                + WINDOW + "</div>", 0, EVEN_EDGES));
        out.add(page("影・枠・グラデーション・字を全て隠す窓", nested("<div style='position:absolute;left:20px;top:20px;width:120px;height:60px;border:3px dashed #f00;border-radius:9px;box-shadow:0 0 9px #000,inset 0 0 5px #fff;"
                + "background:linear-gradient(90deg,#f00,#0f0 30%,#00f)'>abc</div><div style='position:relative;height:100%'>" + WINDOW + "</div>"), 1, MANY));
        out.add(page("敷き詰めた画像は、調べずにいつもの図形で描く", nested("<div style='height:100%;background:url(" + image(45, 30, false) + ")'></div>"), 0, 0));
        out.add(page("左右を返した塗りも隠す", nested("<div style='height:100%;background:#0a0;transform:scaleX(-1)'></div><div style='position:absolute;inset:0'>" + WINDOW + "</div>"), 1, 4));
        String small = "position:absolute;left:20px;top:20px;width:80px;height:60px";
        out.add(page("画像から 0.3 画素だけはみ出す塗りは残す", nested("<div style='" + small + ";background:#f00;transform-origin:0 0;transform:scale(1.004)'></div><img style='" + small + "' src='"
                + image(46, 30, false) + "'>"), 0, 0));
        out.add(page("透ける全面の画像の上の、小さい不透明な画像", nested("<div style='" + small + ";background:#f00'></div><img style='" + full + ";position:absolute;inset:0' src='" + image(47, 30, true)
                + "'><img style='" + small + "' src='" + image(48, 30, false) + "'>"), 1, 0));
        out.add(page("角の丸い切り抜きの中の窓", nested("<div style='height:100%;overflow:hidden;border-radius:20px'>" + WINDOW + "</div>"), 0, 0));
        out.add(page("回した窓が覆わない隅の塗りは残す", nested("<div style='position:absolute;right:5px;top:2px;width:30px;height:10px;background:#0f0'></div><div style='position:absolute;inset:0;transform:rotate(8deg)'>"
                + WINDOW + "</div>"), 0, 0));
        out.add(page("画像からはみ出す、回した塗りは残す", nested("<div style='position:absolute;left:10px;top:45px;width:100px;height:10px;background:#f00;transform:rotate(90deg)'></div><img style='" + small + "' src='"
                + image(49, 30, false) + "'>"), 0, 0));
        out.add(page("同じ大きさの画像に隠れる画像", nested("<img style='" + small + "' src='" + image(50, 30, true) + "'><img style='" + small + "' src='" + image(51, 30, false) + "'>"), 0, EVEN_EDGES));
        out.add(page("画像の上の窓は、画像も隠す", nested("<img style='" + full + ";position:absolute;inset:0' src='" + image(43, 30, false) + "'><div style='position:relative;height:100%'>" + WINDOW + "</div>"), 1, 4));
        out.add(page("半透明の兄弟の層の中の画像", nested("<div style='position:absolute;left:0;top:0;width:60px;height:40px;background:#f00;opacity:.5'><i>a</i></div>"
                + "<div style='position:absolute;inset:0;opacity:.7;background:#080'><img style='" + full + "' src='" + image(44, 30, false) + "'></div>"), 1, 1));
        return out;
    }

    /** 1 つの大きさの描画器の組: 省くもの（{@code on}）と、いつものシェーダーだけで描く基準（{@code off}）。装置を開くのは重いので、頁の間で使い回す。 */
    private record Renderers(float[] size, GpuRenderBackend on, GpuRenderBackend off) implements AutoCloseable {
        static Renderers open(GpuUnderTest device, float[] size) {
            GpuRenderBackend on = device.open((int) size[0], (int) size[1], size[2]), off = device.open((int) size[0], (int) size[1], size[2]);
            off.rectOps(RectStream.ALL_OPS & ~RectStream.COVERS);
            return new Renderers(size, on, off);
        }

        @Override
        public void close() {
            try (on; off) { }
        }
    }

    private static final class Run implements AutoCloseable {
        final StandaloneHost host;
        final GpuRenderBackend gpu;
        final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
        PerspectiveCamera camera;
        double now = 10_000;

        /** この頁を開いたときの描画器の数（描画器は前の頁から続けて数える）。 */
        final long copiesBefore, hiddenBefore;

        Run(GpuRenderBackend renderer, float[] size, String html, int background) {
            int w = (int) size[0], h = (int) size[1];
            gpu = renderer;
            copiesBefore = gpu.copyCount();
            hiddenBefore = gpu.hiddenShapeCount();
            host = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
            host.clock(clock);
            Scene3D api = TestScenes.api(host);
            Viewport3D v = api.viewport("v").orElse(null);
            if (v == null) return;
            Scene s = api.createScene();
            s.setBackground(background);
            v.setScene(s);
            camera = s.createPerspectiveCamera(60, 0.1, 100);
            v.setCamera(camera);
            java.util.Random rnd = new java.util.Random(3);
            int[] px = new int[32 * 32];
            for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | rnd.nextInt(0xFFFFFF);
            var look = s.createMaterial().setUnlit(true).setMap(s.createTexture(32, 32, px));
            for (int i = 0; i < 28; i++) { // 頁の縁まで届くように並べる
                Mesh box = s.createMesh(s.createBoxGeometry(2.6, 2.6, 2), look);
                box.setPosition((i % 7) * 2.5 - 7.5, (i / 7) * 2.5 - 3.7, -6 - i % 3);
                box.setRotation(i * .3, i * .2, 0);
                s.add(box);
            }
        }

        int[] frame(int k) {
            if (camera != null) camera.setPosition(k * 0.07, 0, 0);
            now += 16;
            clock.advanceMillis(16);
            host.frame(now, gpu, false);
            return gpu.pixmap().pixels().clone();
        }

        long copies() { return gpu.copyCount() - copiesBefore; }

        long hidden() { return gpu.hiddenShapeCount() - hiddenBefore; }

        @Override
        public void close() { host.close(); }
    }

    /** 全ての頁と大きさで、画素が全く同じで、貼るだけの命令と描かない図形の数が決めた通り。 */
    public static void everyPageLooksTheSame(GpuUnderTest device) {
        StringBuilder wrong = new StringBuilder(); // 数の違いは、全ての頁を見てからまとめて知らせる
        for (float[] size : SIZES) {
            try (Renderers r = Renderers.open(device, size)) {
                for (Page p : pages()) {
                    String at = p.name + "（" + (int) size[0] + " × " + (int) size[1] + " × " + size[2] + "）";
                    compareOnePage(r, p, at, wrong);
                }
            }
        }
        assertEquals("", wrong.toString(), "働いた数が違う");
    }

    private static void compareOnePage(Renderers r, Page p, String at, StringBuilder wrong) {
        float[] size = r.size;
        try (Run on = new Run(r.on, size, p.body, p.background); Run off = new Run(r.off, size, p.body, p.background)) {
            int[] got = on.frame(0), want = off.frame(0);
            assertSamePixels(want, got, at);
            long hidden = p.hidden >= 0 ? p.hidden : size[2] * (p.hidden == EVEN_EDGES ? 2 : 1) % 1 == 0 ? 1 : 0, was = on.hidden();
            if (p.copies != ANY && on.copies() != p.copies || (p.hidden == MANY ? was <= 3 : was != hidden)) {
                wrong.append('\n').append(at).append(": 貼るだけ ").append(on.copies()).append("、描かない図形 ").append(was);
            }
            assertEquals(0, off.copies() + off.hidden(), "基準の描画器は省かない: " + at);
        }
    }

    /** 頁の端の画素が半分だけ塗られる大きさでは、働かず、画素も同じ。 */
    public static void aPageThatEndsInsideAPixelIsLeftAlone(GpuUnderTest device) {
        try (Renderers r = Renderers.open(device, HALF)) {
            for (Page p : pages()) {
                try (Run on = new Run(r.on, HALF, p.body, p.background); Run off = new Run(r.off, HALF, p.body, p.background)) {
                    assertSamePixels(off.frame(0), on.frame(0), p.name);
                    assertEquals(0, on.copies(), p.name);
                }
            }
        }
    }

    /**
     * 続くフレーム: カメラが動く窓・頁の一部だけの描き直し（窓の上で動く部品。描く範囲は部品の跡だけ）・窓の大きさが変わる頁で、毎フレームの画素が同じ。
     */
    public static void everyFrameLooksTheSame(GpuUnderTest device) {
        String moving = nested(WINDOW + "<style>@keyframes m{to{transform:translate(150px,60px)}}#d{position:absolute;left:5px;top:5px;width:30px;height:20px;background:#fd0;animation:m 160ms linear infinite}"
                + "@keyframes g{to{width:60%}}</style><div id='d'></div>");
        String sized = nested("<style>@keyframes g{from{width:100%}to{width:60%}}#g{height:100%;animation:g 160ms steps(5) infinite alternate}</style><div id='g'>" + WINDOW + "</div>");
        for (String html : new String[]{moving, sized}) {
            for (float[] size : new float[][]{SIZES[0], SIZES[1]}) {
                try (Renderers r = Renderers.open(device, size); Run on = new Run(r.on, size, html, 0xFF99BBFF); Run off = new Run(r.off, size, html, 0xFF99BBFF)) {
                    int differ = 0;
                    int[] before = null;
                    for (int k = 0; k < 24; k++) {
                        int still = k < 8 ? 0 : k; // 始めの 8 フレームはカメラが止まり、部品だけが動く
                        int[] got = on.frame(still), want = off.frame(still);
                        assertSamePixels(want, got, "フレーム " + k);
                        if (before != null && !java.util.Arrays.equals(before, want)) differ++;
                        before = want;
                    }
                    assertTrue(differ > 15, "絵が動いている: " + differ);
                    assertTrue(on.copies() > 0 && on.hidden() > 0, "働いた: " + on.copies() + "・" + on.hidden());
                }
            }
        }
    }

    private static void assertSamePixels(int[] want, int[] got, String at) {
        int n = 0, first = -1;
        for (int i = 0; i < want.length; i++) if (want[i] != got[i] && n++ == 0) first = i;
        assertEquals(want.length, got.length, at);
        if (n > 0) fail("画素が違う: " + at + ": " + n + " 個。始めは " + first + " 番 " + Integer.toHexString(want[first]) + " → " + Integer.toHexString(got[first]));
    }
}
