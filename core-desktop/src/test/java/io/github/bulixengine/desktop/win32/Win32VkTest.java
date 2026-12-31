package io.github.bulixengine.desktop.win32;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.vulkan.VkContext;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.vulkan.VkSurfaceHost;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Win32 の窓の Vulkan の描画先（計画書 §3.8 BX-259 ⑤）: 窓の {@code VkSurfaceKHR}（{@code VK_KHR_win32_surface}）のスワップチェーンへ、
 * FFM で呼ぶ Vulkan の描画器が描いて出す。窓 Win32 × 描き方 {SOFTWARE, GL, VULKAN} の直交（同じ頁が同じ絵になる）・スワップチェーンの
 * 作成・提示・窓の大きさを追う作り直し・検証レイヤーのエラー 0・作れないときに開かないことを確かめる。見えない窓で、描いた画素は
 * 描画器から読み戻す。Vulkan のローダか描画先を作れない環境では飛ばす。
 */
class Win32VkTest {
    private static final String BOXES = "<html><body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<div style='position:absolute;left:60px;top:10px;width:80px;height:50px;border:3px solid #036;border-radius:12px;"
            + "background:linear-gradient(90deg,#0c6,#fc0);box-shadow:4px 4px 6px rgba(0,0,0,.4)'></div>"
            + "<p style='position:absolute;left:10px;top:80px;margin:0;font:16px sans-serif;opacity:.8;transform:rotate(-4deg)'>"
            + "FFM と Vulkan で描く Hello</p></body></html>";
    /** GPU と SOFTWARE の 1 チャンネルの最大差の許容（{@code GpuBaselineTest} と同じ）。 */
    private static final int TOLERANCE = 8;

    @BeforeEach
    void windowsWithVulkan() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
        assumeTrue(VkContext.loaderAvailable(), "Vulkan のローダが無い");
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window w = system.open(spec(8, 8).render(WindowSpec.Render.VULKAN), new WindowEvents() {})) {
            // 作れれば良い
        } catch (RuntimeException | LinkageError e) {
            abort("Vulkan の窓の描画先を作れない: " + e);
        } finally {
            system.close();
        }
    }

    private static WindowSpec spec(int w, int h) {
        return WindowSpec.of("vulkan", w, h).visible(false);
    }

    /** {@code html} を {@code backend} に描いた画素（読み戻し）。 */
    private static int[] draw(String html, int w, int h, RenderBackend backend) {
        StandaloneHost view = new StandaloneHost(html, w, h);
        try {
            view.frame(10_000L, backend, true);
            Pixmap pm = backend.pixmap();
            assertEquals(w, pm.width());
            assertEquals(h, pm.height());
            return pm.pixels().clone();
        } finally {
            view.close();
        }
    }

    private static int maxDiff(int a, int b) {
        int d = 0;
        for (int sh = 0; sh < 32; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
        return d;
    }

    @Test
    void everyRenderModeOfTheWin32WindowDrawsTheSamePage() {
        int w = 200, h = 120;
        Map<WindowSpec.Render, int[]> drawn = new EnumMap<>(WindowSpec.Render.class);
        for (WindowSpec.Render render : List.of(WindowSpec.Render.SOFTWARE, WindowSpec.Render.GPU, WindowSpec.Render.VULKAN)) {
            Win32WindowSystem system = new Win32WindowSystem();
            try (Win32Window win = system.open(spec(w, h).render(render), new WindowEvents() {})) {
                PresentTarget target = win.target();
                assertEquals(render == WindowSpec.Render.SOFTWARE ? PresentTarget.Kind.SOFTWARE : PresentTarget.Kind.GPU, target.kind(), render.name());
                if (render == WindowSpec.Render.VULKAN) assertInstanceOf(Win32VkTarget.class, target, "VULKAN は Vulkan の描画先");
                if (render == WindowSpec.Render.GPU) assertInstanceOf(Win32GlTarget.class, target, "GPU は GL の描画先");
                try (TestWindowRenderer r = TestWindowRenderer.open(target, w, h, 1f)) {
                    drawn.put(render, draw(BOXES, w, h, r.backend()));
                    r.present();
                }
            } catch (IllegalStateException e) {
                if (render != WindowSpec.Render.GPU) throw e;
                System.out.println("OpenGL 3.2 のコンテキストを作れないので GL は飛ばす: " + e); // Vulkan だけの機械
            } finally {
                system.close();
            }
        }
        int[] cpu = drawn.get(WindowSpec.Render.SOFTWARE);
        assertEquals(0xFFFF0000, cpu[10 * w + 10]);
        List<String> bad = new ArrayList<>();
        for (Map.Entry<WindowSpec.Render, int[]> e : drawn.entrySet()) {
            int[] px = e.getValue();
            int worst = 0;
            for (int i = 0; i < px.length; i++) worst = Math.max(worst, maxDiff(px[i], cpu[i]));
            if (worst > TOLERANCE) bad.add(e.getKey() + " と SOFTWARE の最大差 " + worst);
            assertEquals(0xFFFF0000, px[10 * w + 10], e.getKey() + " で赤い箱が描ける");
        }
        int[] gl = drawn.get(WindowSpec.Render.GPU);
        if (gl != null) {
            int worst = 0;
            int[] vk = drawn.get(WindowSpec.Render.VULKAN);
            for (int i = 0; i < vk.length; i++) worst = Math.max(worst, maxDiff(vk[i], gl[i]));
            if (worst > 1) bad.add("VULKAN と GPU（GL）の最大差 " + worst); // BX-077 の 3 者一致（Vulkan と GL は 1 以内）
        }
        assertEquals(List.of(), bad);
    }

    @Test
    void vulkanWindowDrawsTheSamePixelsAsHeadlessVulkan() {
        int[] headless;
        try (RenderBackend vk = GpuBackends.renderer(new VkSurfaceHost(false), 200, 120, 1f)) {
            headless = draw(BOXES, 200, 120, vk);
        }
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window win = system.open(spec(200, 120).render(WindowSpec.Render.VULKAN), new WindowEvents() {})) {
            try (TestWindowRenderer r = TestWindowRenderer.open(win.target(), 200, 120, 1f)) {
                int[] windowed = draw(BOXES, 200, 120, r.backend());
                assertArrayEquals(headless, windowed, "窓の面へ出す描画器もヘッドレスと同じ画素を描く");
            }
        } finally {
            system.close();
        }
    }

    @Test
    void vulkanWindowPresentsAndFollowsResize() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowedView win = app.open(spec(160, 100).render(WindowSpec.Render.VULKAN), new StandaloneHost(BOXES, 160, 100), null);
            Win32VkTarget target = assertInstanceOf(Win32VkTarget.class, win.window().target());
            assertTrue(app.step(), "最初のフレームを描いて出す");
            VkSurfaceHost surface = target.vulkan();
            GpuRenderBackend vk = (GpuRenderBackend) TestWindowRenderer.backendOf(win);
            assertNotNull(surface.swapchain(), "窓の面のスワップチェーン");
            assertTrue(surface.swapchain().imageCount() >= 2, "画像は 2 枚以上: " + surface.swapchain().imageCount());
            assertEquals(160, surface.swapchain().width());
            assertEquals(100, surface.swapchain().height());
            assertEquals(0xFFFF0000, vk.pixmap().pixels()[10 * 160 + 10]);

            Win32Window w = (Win32Window) win.window();
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            system.pollEvents();
            assertEquals(300, vk.textureWidth(), "Vulkan の描画先を窓の大きさにする");
            assertEquals(200, vk.textureHeight());
            assertEquals(300, win.view().width(), "ビューも窓の大きさを追う");
            vk.present();
            int[] client = new int[2];
            w.clientSize(client);
            assertEquals(client[0], surface.swapchain().width(), "スワップチェーンは窓の面の大きさへ作り直す");
            assertEquals(client[1], surface.swapchain().height());
            Pixmap pm = vk.pixmap();
            assertEquals(300, pm.width());
            assertEquals(0xFFFF0000, pm.pixels()[10 * 300 + 10], "大きさを変えた中で描き直した");
        }
    }

    /** 旧 {@code VkSwapchainTest}（GLFW の窓）を Win32 の窓で: 面の作成・描画・提示・作り直し・解放まで検証レイヤーのエラー 0。 */
    @Test
    void surfaceRenderResizePresentAndDestroyAreValidationClean() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window win = system.open(spec(320, 240).render(WindowSpec.Render.SOFTWARE), new WindowEvents() {})) {
            VkContext ctx;
            try {
                ctx = VkContext.createForSurface(true, VkContext.win32SurfaceExtensions());
            } catch (RuntimeException e) {
                abort("検証レイヤーつきの Vulkan を使えない: " + e);
                return;
            }
            long surface = ctx.createWin32Surface(win.moduleHandle(), win.handle());
            assumeTrue(ctx.supportsPresent(surface), "グラフィックスのキューがこの面へ出せない");
            try (GpuRenderBackend vk = GpuBackends.renderer(new VkSurfaceHost(ctx, true, surface, 320, 240, VkSurfaceHost.WindowCallbacks.NONE), 320, 240, 1f)) {
                draw(BOXES, 320, 240, vk);
                vk.present();
                win.post(Win32.WM_SIZE, 0, Win32Capture.point(400, 300));
                system.pollEvents();
                vk.resize(400, 300, 1f);
                draw(BOXES, 400, 300, vk);
                vk.present();
                assertEquals(0, ctx.validationErrorCount(), "検証レイヤー: " + ctx.validationMessages());
                assertTrue(ctx.validationMessages().isEmpty(), "検証レイヤー: " + ctx.validationMessages());
            }
            assertEquals(0, ctx.validationErrorCount(), "閉じた後の検証レイヤー: " + ctx.validationMessages());
        } finally {
            system.close();
        }
    }

    @Test
    void vulkanRequestNeverMakesAGlContext() {
        // VULKAN は GL の描画先を作らない（作れなければ GL・CPU へ戻らずに開かない）
        Win32WindowSystem system = new Win32WindowSystem(window -> {
            throw new AssertionError("VULKAN を求めたのに GL の描画先を作ろうとした");
        });
        try (Win32Window w = system.open(spec(40, 40).render(WindowSpec.Render.VULKAN), new WindowEvents() {})) {
            assertInstanceOf(Win32VkTarget.class, w.target());
        } finally {
            system.close();
        }
    }
}
