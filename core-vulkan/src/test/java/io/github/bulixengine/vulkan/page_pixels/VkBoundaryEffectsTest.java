package io.github.bulixengine.vulkan.page_pixels;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuCoverage;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-313G の完了条件: 座標の境界（GL も描画先の行を上から持ち、上下を返すのはウィンドウへ出す所だけ）と効果の組を、CPU・GL・Vulkan の 3 者で
 * 比べる。非等方の拡縮、複数のフィルターと {@code clip-path} の併用、多数の入れ子の切り抜きを、行の数が奇数の面（上下の返し方の 1 行のずれを
 * 拾う）と DPR 1・1.5 で描く。
 */
class VkBoundaryEffectsTest {
    private static final int W = 301, H = 203;

    private static final String NON_UNIFORM = "<div style='position:absolute;left:40px;top:30px;width:90px;height:60px;border-radius:12px;"
            + "background:linear-gradient(135deg,#f80,#08f);transform:scale(1.8,0.6) rotate(14deg);font:14px sans-serif;color:#fff'>skew text</div>"
            + "<div style='position:absolute;left:170px;top:60px;width:80px;height:80px;overflow:hidden;border-radius:20px;"
            + "transform:scale(0.55,1.6);background:#234'><div style='margin:10px;width:60px;height:60px;background:#fc3;filter:blur(3px)'></div></div>";

    private static final String FILTERS_AND_CLIP_PATH = "<div style='position:absolute;left:10px;top:12px;width:120px;height:110px;"
            + "background:radial-gradient(circle,#ff0,#f0a 60%,#40f);filter:blur(2px) hue-rotate(80deg) contrast(1.3) drop-shadow(5px 7px 2px #0009);"
            + "clip-path:circle(42% at 50% 50%)'></div>"
            + "<div style='position:absolute;left:150px;top:20px;width:130px;height:120px;background:conic-gradient(#f00,#0f0,#00f,#f00);"
            + "filter:grayscale(.5) brightness(1.2) blur(3px);clip-path:polygon(50% 0,100% 40%,80% 100%,10% 90%,0 30%)'>"
            + "<p style='margin:30px 10px;font:13px sans-serif;color:#fff'>filtered</p></div>"
            + "<div style='position:absolute;left:60px;top:140px;width:180px;height:50px;background:#3a6;opacity:.8;"
            + "filter:invert(.3) sepia(.4) blur(1px);clip-path:inset(6px 12px round 10px)'></div>";

    private static String manyClips() {
        StringBuilder b = new StringBuilder();
        int depth = 14;
        for (int i = 0; i < depth; i++) {
            b.append("<div style='position:relative;margin:4px 5px;padding:2px;overflow:hidden;border-radius:").append(6 + i)
                    .append("px;background:hsl(").append(i * 25).append(",60%,").append(30 + i * 3).append("%)'>");
        }
        b.append("<div style='height:120px;background:linear-gradient(#fff,#08f);filter:blur(2px)'></div>");
        for (int i = 0; i < depth; i++) b.append("</div>");
        return b.toString();
    }

    private static Pixmap render(String body, Supplier<RenderBackend> make) {
        String html = "<html><body style='margin:0;background:#eef'>" + body + "</body></html>";
        try (RenderBackend be = make.get(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(10_000L, be, true);
            return be.pixmap().copy();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 1 チャンネルの差が 8 を超える画素の数と最大差。 */
    private static int[] diff(Pixmap a, Pixmap b) {
        int over = 0, max = 0;
        int[] pa = a.pixels(), pb = b.pixels();
        for (int i = 0; i < pa.length; i++) {
            int m = 0;
            for (int s = 0; s < 32; s += 8) m = Math.max(m, Math.abs(((pa[i] >>> s) & 0xFF) - ((pb[i] >>> s) & 0xFF)));
            max = Math.max(max, m);
            if (m > 8) over++;
        }
        return new int[]{max, over};
    }

    private static void requireVk() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
    }

    /**
     * 3 者の最大差は CPU との比べで 8 まで（縁の丸め）、GL と Vulkan の間で 4 まで。複数のフィルターと {@code clip-path} の場面は GPU が全部を
     * 描く（受け取れない描画命令が無い）。非等方の拡縮の中の字形・塗りと、上限を越えた入れ子の切り抜きの中の塗りは CPU の層が持つ
     * （2026-12-14 の実測: 拡縮の場面で字形 8・塗り 1・勾配 1、切り抜きの場面で塗り 9 を CPU が持つ）。
     */
    @Test
    void cpuGlAndVulkanAgreeOnBoundaryEffects() {
        requireVk();
        String[][] scenes = {{"非等方の拡縮", NON_UNIFORM}, {"複数のフィルターと clip-path", FILTERS_AND_CLIP_PATH}, {"多数の切り抜き", manyClips()}};
        List<String> bad = new ArrayList<>();
        boolean prev = GpuCoverage.enabled();
        try {
            for (float dpr : new float[]{1f, 1.5f}) {
                for (String[] s : scenes) {
                    Pixmap cpu = render(s[1], () -> new SoftwareRenderBackend(W, H, dpr));
                    GpuCoverage.reset();
                    GpuCoverage.enable(true);
                    Pixmap gl = render(s[1], () -> GpuBackends.gl(W, H, dpr));
                    GpuCoverage.enable(false);
                    long accepted = GpuCoverage.totalAccepted(), declined = GpuCoverage.totalDeclined();
                    Pixmap vk = render(s[1], () -> VkTestBackends.backend(W, H, dpr));
                    int[] gc = diff(gl, cpu), vc = diff(vk, cpu), vg = diff(vk, gl);
                    String line = s[0] + " dpr " + dpr + ": GL~CPU " + gc[0] + ", VK~CPU " + vc[0] + ", VK~GL " + vg[0]
                            + "（GPU が描いた " + accepted + "・CPU が持った " + declined + "）";
                    System.out.println("BX-313G 3 者 " + line);
                    if (gc[0] > 8 || vc[0] > 8 || vg[0] > 4) bad.add(line);
                    if (accepted == 0) bad.add(line + ": GPU が何も描いていない");
                    if (s[1] == FILTERS_AND_CLIP_PATH && declined > 0) bad.add(line + ": フィルターと clip-path を CPU が持った");
                }
            }
        } finally {
            GpuCoverage.reset();
            GpuCoverage.enable(prev);
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }
}
