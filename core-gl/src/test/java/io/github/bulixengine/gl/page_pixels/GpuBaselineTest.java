package io.github.bulixengine.gl.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.test_support.TestDocuments;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.test_support.page_samples.DecorationCorpus;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuCoverage;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.page_samples.DecorationCorpus;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-124（ENGINE_REARCHITECTURE_PLAN）: GL の出力画素を showcase・large・varied の全シナリオで保存し、BX-077・BX-092・BX-127 の比較基準にする。
 *
 * <ul>
 *   <li>毎回: GL と {@code SOFTWARE} が許容差内で一致すること（ハードウェア非依存の合否線）。</li>
 *   <li>基準画像 {@code core/baseline/gpu/<scenario>.png}（git 管理外。フォントがマシン依存なのでマシンごとに作る）が無ければ作り、
 *       あれば GL の出力と比べる。既定は小さな差を許す（GPU の違い）。BX-092 以降のリファクタリングでは
 *       {@code -Dgpu.baseline.exact=true} を付けて全画素一致を要求する。作り直しは {@code -Dgpu.baseline.update=true}。</li>
 *   <li>被覆率: GPU が受理した図形数 ÷ 全図形数が、下限を割らないこと（BX-097 の着手判断の基準）。</li>
 * </ul>
 */
public class GpuBaselineTest {
    private static final long T0 = 10_000L;
    private static final int W = 800, H = 600;
    private static final Path BASELINE_DIR = Path.of("core/baseline/gpu");
    private static final Path FIXTURES = TestDocuments.DIR;

    private static final String[] PALETTE = {"#fff", "#eef", "#fee", "#efe", "#ffe", "#eff", "#fef", "#dde", "#edd", "#ded", "#eed"};
    private static final String[] BORDER = {"#ccc", "#99c", "#c99", "#9c9", "#cc9", "#9cc", "#c9c", "#888"};
    private static final String LOREM = "alpha beta gamma delta epsilon zeta eta theta iota kappa ";

    /** 計測の代表文書（bench の {@code Workloads} と同じ形。行数だけ小さくして実行を短くする）。 */
    public static String doc(String name) throws IOException {
        return switch (name) {
            case "showcase" -> Files.readString(FIXTURES.resolve("showcase.html"), StandardCharsets.UTF_8).replace("\r\n", "\n");
            case "large-list" -> largeList(120);
            case "varied-list" -> variedList(120);
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static String largeList(int count) {
        StringBuilder sb = new StringBuilder("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) sb.append("<li id=\"item-").append(i).append("\">Row item #").append(i).append(" with description text</li>");
        return sb.append("</ul></div></body></html>").toString();
    }

    private static String variedList(int count) {
        StringBuilder sb = new StringBuilder("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { border-bottom: 1px solid #ccc; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) {
            int pad = 2 + (i * 7) % 9, mb = i % 5, bl = (i * 3) % 5, fs = 80 + (i * 5) % 6 * 10;
            sb.append("<li id=\"item-").append(i).append("\" style=\"padding:").append(pad).append("px ").append(pad + (i % 4)).append("px;margin-bottom:")
              .append(mb).append("px;background:").append(PALETTE[(i * 3) % PALETTE.length]).append(";border-left:").append(bl).append("px solid ")
              .append(BORDER[i % BORDER.length]).append(";border-bottom:").append(1 + i % 3).append("px solid ").append(BORDER[(i * 5) % BORDER.length])
              .append(";font-size:").append(fs).append("%").append(i % 6 == 0 ? ";color:#224" : "").append("\">");
            sb.append("Row item #").append(i).append(" ").append(LOREM.repeat(1 + (i * 13) % 6));
            if (i % 3 == 0) sb.append("<span style=\"background:").append(PALETTE[i % PALETTE.length]).append(";padding:1px ").append(2 + i % 5).append("px;border-radius:").append(i % 4).append("px\">tag").append(i % 7).append("</span>");
            if (i % 4 == 0) sb.append(" <b>bold ").append(i % 10).append("</b>");
            sb.append("</li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    private static void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    /** 2 枚の（事前乗算 ARGB の）画素の、チャンネルごとの最大差。 */
    static int maxDiff(Pixmap a, Pixmap b) {
        assertEquals(a.width(), b.width());
        assertEquals(a.height(), b.height());
        int max = 0;
        for (int y = 0; y < a.height(); y++)
            for (int x = 0; x < a.width(); x++)
                for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((a.get(x, y) >>> sh) & 0xFF) - ((b.get(x, y) >>> sh) & 0xFF)));
        return max;
    }

    static void writePng(Pixmap pm, Path file) throws IOException {
        BufferedImage img = new BufferedImage(pm.width(), pm.height(), BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, pm.width(), pm.height(), pm.toStraightArgb(), 0, pm.width());
        Files.createDirectories(file.getParent());
        ImageIO.write(img, "png", file.toFile());
    }

    static Pixmap readPng(Path file) throws IOException {
        BufferedImage img = ImageIO.read(file.toFile());
        int[] argb = img.getRGB(0, 0, img.getWidth(), img.getHeight(), null, 0, img.getWidth());
        return Pixmap.fromStraightArgb(img.getWidth(), img.getHeight(), argb);
    }

    private static void check(String scenario, double minCoverage) throws IOException {
        requireGl();
        String html = doc(scenario);
        SoftwareRenderBackend cpu = SoftwareRendering.renderHtml(html, W, H, 1f, T0);
        Pixmap gl;
        boolean prev = GpuCoverage.enabled();
        GpuCoverage.reset();
        GpuCoverage.enable(true);
        double coverage;
        try (GpuRenderBackend g = GpuBackends.gl(W, H, 1f)) {
            SoftwareRendering.renderHtml(html, W, H, T0, g);
            gl = g.pixmap().copy();
            coverage = GpuCoverage.coverage();
        } finally {
            GpuCoverage.enable(prev);
        }
        System.out.printf("BX-124 %s: GPU coverage=%.4f accepted=%d declined=%d declinedByKind: %s%n", scenario, coverage,
                GpuCoverage.totalAccepted(), GpuCoverage.totalDeclined(), GpuCoverage.declinedHistogram());
        assertTrue(coverage >= minCoverage, scenario + " の GPU 被覆率 " + coverage + " < " + minCoverage + "（" + GpuCoverage.declinedHistogram() + "）");

        // ① SOFTWARE との一致（ハードウェア非依存）
        int vsCpu = maxDiff(gl, cpu.pixmap());
        assertTrue(vsCpu <= 8, scenario + ": GL と SOFTWARE の最大差 " + vsCpu);

        // ② 基準画像（マシンごと）。無ければ作る
        Path file = BASELINE_DIR.resolve(scenario + ".png");
        if (Boolean.getBoolean("gpu.baseline.update") || !Files.exists(file)) {
            writePng(gl, file);
            System.out.println("BX-124 基準画像を書いた: " + file.toAbsolutePath());
            return;
        }
        Pixmap base = readPng(file);
        int vsBase = maxDiff(gl, base);
        int allowed = Boolean.getBoolean("gpu.baseline.exact") ? 0 : 2;
        assertTrue(vsBase <= allowed, scenario + ": 基準画像との最大差 " + vsBase + "（許容 " + allowed + "）");
    }

    @Test
    void showcaseMatchesSoftwareAndBaseline() throws IOException {
        check("showcase", 0.90);
    }

    @Test
    void largeListMatchesSoftwareAndBaseline() throws IOException {
        check("large-list", 0.90);
    }

    @Test
    void variedListMatchesSoftwareAndBaseline() throws IOException {
        check("varied-list", 0.90);
    }

    /** 同じ文書を 2 回描いても GL の出力は同じ（基準画像が不安定でないことの確認）。 */
    @Test
    void glOutputIsDeterministic() throws IOException {
        requireGl();
        String html = doc("large-list");
        Pixmap a, b;
        try (GpuRenderBackend g = GpuBackends.gl(W, H, 1f)) {
            SoftwareRendering.renderHtml(html, W, H, T0, g);
            a = g.pixmap().copy();
        }
        try (GpuRenderBackend g = GpuBackends.gl(W, H, 1f)) {
            SoftwareRendering.renderHtml(html, W, H, T0, g);
            b = g.pixmap().copy();
        }
        assertEquals(0, maxDiff(a, b));
    }

    /**
     * BX-269: ぼかしの無い外側の影（σ = 0。辺は被覆率）は GPU の外側の影の命令が受け取り、箱を穴として抜く（透明・半透明の箱の内側に
     * 影を描かない）。SOFTWARE と最大差 8 以内。
     */
    /**
     * BX-253: 箱の飾りを乱数で組み合わせた文書（{@link DecorationCorpus}。角の丸み・辺ごとの幅と色・半透明・影の 3 種・輪郭線・変形）で、
     * GL と SOFTWARE の画素が一致する。GPU のシェーダーは CPU の描画器の近道と独立した物差しで、CPU の近道（行ごとの区間）を作り替えても
     * CPU の画素が GPU から離れないことを見る。合否線は実測から: 文書ごとに最大差 24 以下・差が 8 を超える画素が 8 個以下（楕円の角と
     * 回した縁の数画素が浮動小数の差で 11〜18 違う）、GPU が受け取った飾りの割合は全文書の合計で 0.75 以上（実測 約 0.84。変形・切り抜きで
     * 断る分がある）。この比較で、辺ごとの色の継ぎ目の同点と、半径が半辺を超える薄い箱の切り抜きの不具合が見つかった。
     */
    @Test
    void randomDecorationsMatchSoftwareOnTheGpu() throws IOException {
        requireGl();
        int w = DecorationCorpus.W, h = DecorationCorpus.H;
        StringBuilder bad = new StringBuilder();
        boolean prev = GpuCoverage.enabled();
        double coverageSum = 0;
        int docs = 24;
        try {
            for (int seed = 0; seed < docs; seed++) {
                String html = DecorationCorpus.doc(3000 + seed, false);
                SoftwareRenderBackend cpu = SoftwareRendering.renderHtml(html, w, h, 1f, T0);
                GpuCoverage.reset();
                GpuCoverage.enable(true);
                try (GpuRenderBackend g = GpuBackends.gl(w, h, 1f)) {
                    SoftwareRendering.renderHtml(html, w, h, T0, g);
                    Pixmap gl = g.pixmap().copy();
                    int vsCpu = maxDiff(gl, cpu.pixmap()), over = pixelsOver(gl, cpu.pixmap(), 8);
                    double coverage = GpuCoverage.coverage();
                    coverageSum += coverage;
                    System.out.printf("飾り %d: GL と SOFTWARE の最大差 %d・差が 8 を超える画素 %d・GPU 被覆率 %.3f（%s）%n", seed, vsCpu, over, coverage,
                            GpuCoverage.declinedHistogram());
                    if (vsCpu > 24 || over > 8) {
                        bad.append("文書 ").append(seed).append(": 最大差 ").append(vsCpu).append("・差が 8 を超える画素 ").append(over).append('\n');
                        writePng(gl, Path.of("build/gpu-decor/" + seed + "-gl.png"));
                        writePng(cpu.pixmap(), Path.of("build/gpu-decor/" + seed + "-cpu.png"));
                    }
                }
            }
        } finally {
            GpuCoverage.reset();
            GpuCoverage.enable(prev);
        }
        assertEquals("", bad.toString(), "GL と SOFTWARE の飾りの画素（build/gpu-decor に両方の画像）");
        assertTrue(coverageSum / docs >= 0.75, "GPU が受け取った飾りの割合 " + coverageSum / docs);
    }

    /** 2 枚の画素で、チャンネルの差が {@code limit} を超える画素の数。 */
    static int pixelsOver(Pixmap a, Pixmap b, int limit) {
        int n = 0;
        for (int y = 0; y < a.height(); y++)
            for (int x = 0; x < a.width(); x++) {
                int p = a.get(x, y), q = b.get(x, y);
                for (int sh = 0; sh < 32; sh += 8) {
                    if (Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF)) > limit) { n++; break; }
                }
            }
        return n;
    }

    @Test
    void hardShadowsMatchSoftwareOnTheGpu() {
        requireGl();
        String html = "<html><body style='margin:0;background:#fff'>"
                + "<div style='position:absolute;left:30px;top:30px;width:90px;height:60px;box-shadow:0 0 0 8px #c03'></div>"
                + "<div style='position:absolute;left:170px;top:30px;width:90px;height:60px;background:rgba(0,0,255,.3);border-radius:14px;"
                + "box-shadow:6px 4px 0 3px rgba(0,120,0,.7)'></div>"
                + "<div style='position:absolute;left:310px;top:30px;width:70px;height:70px;border-radius:50%;box-shadow:0 0 0 5px #36c'></div>"
                + "</body></html>";
        SoftwareRenderBackend cpu = SoftwareRendering.renderHtml(html, 420, 140, 1f, T0);
        boolean prev = GpuCoverage.enabled();
        GpuCoverage.reset();
        GpuCoverage.enable(true);
        try (GpuRenderBackend g = GpuBackends.gl(420, 140, 1f)) {
            SoftwareRendering.renderHtml(html, 420, 140, T0, g);
            assertTrue(GpuCoverage.accepted(GpuCoverage.Kind.OUTER_SHADOW) >= 3, "GPU が影を受け取る: " + GpuCoverage.declinedHistogram());
            assertEquals(0, GpuCoverage.declined(GpuCoverage.Kind.OUTER_SHADOW), "影を断らない");
            Pixmap gl = g.pixmap();
            assertEquals(0xffffffff, gl.get(75, 60), "透明な箱の内側に影を描かない");
            int vsCpu = maxDiff(gl, cpu.pixmap());
            assertTrue(vsCpu <= 8, "GL と SOFTWARE の最大差 " + vsCpu);
        } finally {
            GpuCoverage.reset();
            GpuCoverage.enable(prev);
        }
    }

    /** 新経路が断る図形（せん断の姿勢）が、実際の GL 描画で「断り」として数えられ、被覆率が 1 を割る。 */
    @Test
    void coverageSeesShapesTheGpuRefuses() {
        requireGl();
        String html = "<html><body style='margin:0'><div style='position:absolute;left:30px;top:20px;width:80px;height:40px;background:#c33;"
                + "border:3px solid #600;border-radius:10px;transform:skewX(25deg)'></div>"
                + "<div style='position:absolute;left:150px;top:20px;width:80px;height:40px;background:#36c'></div></body></html>";
        boolean prev = GpuCoverage.enabled();
        GpuCoverage.reset();
        GpuCoverage.enable(true);
        try (GpuRenderBackend g = GpuBackends.gl(300, 100, 1f)) {
            SoftwareRendering.renderHtml(html, 300, 100, T0, g);
            assertTrue(GpuCoverage.totalDeclined() >= 1, "せん断の図形は断られる: " + GpuCoverage.declinedHistogram());
            assertTrue(GpuCoverage.totalAccepted() >= 1, "平行な図形は受理される");
            double c = GpuCoverage.coverage();
            assertTrue(c > 0.0 && c < 1.0, "被覆率 " + c);
            assertNotEquals("(none)", GpuCoverage.declinedHistogram());
            assertTrue(g.cpuOverlayFlushCount() >= 1, "CPU 層へ落ちた図形があれば重ね転送が起きる");
        } finally {
            GpuCoverage.reset();
            GpuCoverage.enable(prev);
        }
    }

    /** 被覆率の計数そのもの: 受理・断りが種別に分かれて数えられ、無効なら数えない。 */
    @Test
    void coverageCounterSeparatesAcceptedAndDeclined() {
        boolean prev = GpuCoverage.enabled();
        try {
            GpuCoverage.reset();
            GpuCoverage.enable(false);
            GpuCoverage.note(GpuCoverage.Kind.FILL, true);
            assertEquals(0, GpuCoverage.totalAccepted(), "無効の間は数えない");
            GpuCoverage.enable(true);
            assertTrue(GpuCoverage.note(GpuCoverage.Kind.FILL, true));
            assertFalse(GpuCoverage.note(GpuCoverage.Kind.IMAGE, false));
            assertFalse(GpuCoverage.note(GpuCoverage.Kind.IMAGE, false));
            assertFalse(GpuCoverage.note(GpuCoverage.Kind.GLYPH, false));
            assertEquals(1, GpuCoverage.accepted(GpuCoverage.Kind.FILL));
            assertEquals(2, GpuCoverage.declined(GpuCoverage.Kind.IMAGE));
            assertEquals(0.25, GpuCoverage.coverage(), 1e-9);
            assertEquals("IMAGE=2 GLYPH=1", GpuCoverage.declinedHistogram());
        } finally {
            GpuCoverage.reset();
            GpuCoverage.enable(prev);
        }
    }
}
