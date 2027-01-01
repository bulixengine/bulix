package io.github.bulixengine.desktop.wayland;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;

import io.github.bulixengine.desktop.wayland.drawn_frame.WaylandTitleBar;
import io.github.bulixengine.desktop.wayland.native_calls.WaylandHandles;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.vulkan.gpu_device.VkContext;
import io.github.bulixengine.vulkan.window_presentation.VkSwapchain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Wayland の窓の GPU の描画先（BX-258 ③）: 窓 Wayland × 描画 {SOFTWARE, GL（EGL）, VULKAN（{@code VK_KHR_wayland_surface}）} が同じ頁を描き、
 * GPU の窓の面は自前の枠の題の棒を上の帯に、中身をその下に持ち、コンポジタの大きさを追い、題の棒だけの描き直しも出せる。描く拍は
 * {@code wl_surface.frame} の知らせで合わせる。ヘッドレスの Weston（画面も GPU も無い: Mesa の llvmpipe と lavapipe が {@code wl_shm} で渡す）で回す。
 * 窓の面の画素は表へ出す直前に写し取って見る（GL は既定の framebuffer、Vulkan はスワップチェーンの画像）。
 */
@EnabledOnOs(OS.LINUX)
class WaylandGpuTest {
    private static final String BOXES = "<html><body style='margin:0;background:#fff'>"
            + "<div id='red' style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<div style='position:absolute;left:60px;top:10px;width:80px;height:50px;border:3px solid #036;border-radius:12px;"
            + "background:linear-gradient(90deg,#0c6,#fc0);box-shadow:4px 4px 6px rgba(0,0,0,.4)'></div>"
            + "<p style='position:absolute;left:10px;top:80px;margin:0;font:16px sans-serif;opacity:.8;transform:rotate(-4deg)'>"
            + "EGL と Vulkan で描く Hello</p></body></html>";
    /** GPU と SOFTWARE の 1 チャンネルの最大差の許容（{@code GpuBaselineTest}・{@code Win32VkTest} と同じ）。 */
    private static final int TOLERANCE = 8;
    private static final int T = WaylandTitleBar.HEIGHT;
    private static final List<WindowSpec.Render> GPUS = List.of(WindowSpec.Render.GPU, WindowSpec.Render.VULKAN);

    private static WindowSpec spec(WindowSpec.Render render) {
        return WindowSpec.of("gpu", 160, 100).render(render);
    }

    private static void compositor() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
        assumeTrue(VkContext.loaderAvailable(), "Vulkan のローダが無い（CI は libvulkan1 と mesa-vulkan-drivers を入れる）");
    }

    private static WindowApp app() {
        return new WindowApp(new WaylandWindowSystem(null, new Clock.Manual()::nanos), new Clock.Manual());
    }

    @Test
    void everyRenderModeOfTheWaylandWindowDrawsTheSamePage() {
        compositor();
        int w = 160, h = 100;
        Map<WindowSpec.Render, int[]> drawn = new EnumMap<>(WindowSpec.Render.class);
        for (WindowSpec.Render render : List.of(WindowSpec.Render.SOFTWARE, WindowSpec.Render.GPU, WindowSpec.Render.VULKAN)) {
            try (WindowApp app = app()) {
                WindowedView win = app.open(spec(render).decorated(false), new StandaloneHost(BOXES, w, h), null);
                PresentTarget target = win.window().target();
                assertEquals(render == WindowSpec.Render.SOFTWARE ? PresentTarget.Kind.SOFTWARE : PresentTarget.Kind.GPU, target.kind(), render.name());
                if (render != WindowSpec.Render.SOFTWARE) {
                    WaylandGpuTarget gpu = assertInstanceOf(WaylandGpuTarget.class, target, render.name());
                    assertEquals(render == WindowSpec.Render.VULKAN, gpu.vulkan() != null, "VULKAN は Vulkan・GPU は EGL の GL");
                }
                assertTrue(app.step(), render + ": 最初のフレームを描いて出す");
                drawn.put(render, TestWindowRenderer.backendOf(win).pixmap().pixels().clone());
                WaylandWindow window = (WaylandWindow) win.window();
                until(app, window::frameReady); // コンポジタが絵を受け取って拍を返す
                ((WaylandWindowSystem) app.system()).connection().checkError();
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
        int[] gl = drawn.get(WindowSpec.Render.GPU), vk = drawn.get(WindowSpec.Render.VULKAN);
        int worst = 0;
        for (int i = 0; i < vk.length; i++) worst = Math.max(worst, maxDiff(vk[i], gl[i]));
        if (worst > 1) bad.add("VULKAN と GPU（GL）の最大差 " + worst); // BX-077 の 3 者一致（Vulkan と GL は 1 以内）
        assertEquals(List.of(), bad);
    }

    /**
     * GLFW も LWJGL も使わずに作ったコンテキスト（EGL）をホストの物として渡しても、同じ口で同じ画素を描く（BX-398。{@code HostGpu.openGl}。Windows の
     * WGL は {@code Win32GlTest}）。コンテキストは切り替わらず、LWJGL の能力もスレッドに残らない。
     */
    @Test
    void anEglContextOfTheHostIsBorrowedAsItIs() {
        compositor();
        int w = 160, h = 100;
        WaylandWindowSystem system = new WaylandWindowSystem();
        try {
            int[] own;
            try (PlatformWindow win = system.open(spec(WindowSpec.Render.GPU).decorated(false), new WindowEvents() {});
                 TestWindowRenderer r = TestWindowRenderer.open(win.target(), w, h, 1f)) {
                StandaloneHost page = new StandaloneHost(BOXES, w, h);
                try {
                    page.frame(10_000L, r.backend(), true);
                    own = r.backend().pixmap().pixels().clone();
                } finally {
                    page.close();
                }
            }
            assertEquals(0xFFFF0000, own[10 * w + 10]);
            try (PlatformWindow win = system.open(spec(WindowSpec.Render.GPU).decorated(false), new WindowEvents() {})) {
                WaylandHandles handles = system.connection().handles();
                ((WaylandGpuTarget) win.target()).egl().enter();
                long context = handles.currentContext();
                assertNotEquals(0L, context);
                try (View v = BulixEngine.html(BOXES).size(w, h).manualTime().target(BulixEngine.Target.GPU).hostDevice(HostGpu.openGl(Runnable::run)).build()) {
                    for (int i = 0; i < 3; i++) {
                        v.frame(16 * i, true);
                        assertArrayEquals(own, v.pixels(), "EGL のホスト " + i);
                        assertEquals(context, handles.currentContext(), "ホストのコンテキストのまま");
                        assertNull(lwjglCapabilities(), "LWJGL の能力は番の間だけ");
                    }
                    org.lwjgl.opengl.GL.createCapabilities();
                    assertTrue(org.lwjgl.opengl.GL11C.glIsTexture((int) v.texture().orElseThrow().handle()), "ホストのコンテキストの中の名前");
                    assertEquals(0, org.lwjgl.opengl.GL11C.glGetError());
                    org.lwjgl.opengl.GL.setCapabilities(null);
                }
                assertEquals(context, handles.currentContext());
                assertNull(lwjglCapabilities());
            }
            system.connection().checkError();
        } finally {
            system.close();
        }
    }

    @Test
    void gpuWindowSurfacesCarryTheTitleBarAboveTheContent() {
        compositor();
        for (WindowSpec.Render render : GPUS) {
            try (WindowApp app = app()) {
                WindowedView win = app.open(spec(render), new StandaloneHost(BOXES, 160, 100), null);
                WaylandWindow w = (WaylandWindow) win.window();
                assumeTrue(!w.serverDecorated(), "このコンポジタは枠を描く");
                WaylandGpuTarget target = (WaylandGpuTarget) w.target();
                captureNext(target);
                assertTrue(app.step(), render + ": 最初のフレーム");
                int s = w.bufferScale(), bw = 160 * s, bh = (100 + T) * s;
                int[] surface = captured(target);
                assertNotNull(surface, render + ": 表へ出した面を写し取れた");
                assertEquals(bw * bh, surface.length, render + ": 窓の面は中身＋題の棒の大きさ");
                if (render == WindowSpec.Render.VULKAN) {
                    VkSwapchain sc = target.vulkan().swapchain();
                    assertEquals(bw, sc.width());
                    assertEquals(bh, sc.height(), "スワップチェーンの画像は中身＋題の棒の高さ");
                }
                assertBand(render.name(), w.frame().title(), surface, bw);
                int[] content = TestWindowRenderer.backendOf(win).pixmap().pixels();
                int top = T * s, worst = 0;
                for (int y = 0; y < 100 * s; y++) {
                    for (int x = 0; x < bw; x++) worst = Math.max(worst, maxDiff(surface[(top + y) * bw + x], content[y * bw + x]));
                }
                assertEquals(0, worst, render + ": 中身は題の棒の下にそのまま写る（上下も返らない）");
                assertEquals(0xFFFF0000, surface[(top + 10 * s) * bw + 10 * s], render + ": 赤い箱は題の棒の下");
            }
        }
    }

    @Test
    void gpuWindowsFollowTheCompositorsSizeAndRedrawTheTitleBarAlone() {
        compositor();
        for (WindowSpec.Render render : GPUS) {
            try (WindowApp app = app()) {
                WindowedView win = app.open(spec(render), new StandaloneHost(BOXES, 160, 100), null);
                WaylandWindow w = (WaylandWindow) win.window();
                assumeTrue(!w.serverDecorated(), "このコンポジタは枠を描く");
                WaylandGpuTarget target = (WaylandGpuTarget) w.target();
                assertTrue(app.step());
                captureNext(target); // 大きさの変わり目に描いて出す面を写し取る
                win.view().windowControls().maximize();
                until(app, () -> win.cssWidth() > 160 && captured(target) != null);
                assertEquals(w.bufferPixelWidth() * w.bufferPixelHeight(), captured(target).length, render + ": 新しい大きさの面を出した");
                int s = w.bufferScale(), bw = w.bufferPixelWidth();
                assertEquals((win.cssHeight() + T) * s, w.bufferPixelHeight(), render + ": 窓の面は最大化した中身＋題の棒");
                assertEquals(win.cssWidth() * s, bw);
                assertBand(render + " 最大化", w.frame().title(), captured(target), bw);
                assertEquals(0xFFFF0000, captured(target)[(T * s + 10 * s) * bw + 10 * s], render + ": 大きさを変えた中身も題の棒の下");

                // 題の棒の最小化のボタンの上へ: 中身を描き替えずに、題の棒だけ描き直して面へ出し直す
                int cssW = win.cssWidth(), bx = (cssW - WaylandTitleBar.MINIMIZE_X) * s, by = 16 * s;
                int before = captured(target)[by * bw + bx];
                long drawnBefore = w.frame().title().drawn();
                captureNext(target);
                w.pointerEntered(cssW - WaylandTitleBar.MINIMIZE_X, 16, 0);
                assertTrue(w.frame().title().drawn() > drawnBefore, "ボタンの上の色で題の棒を描き直す");
                int[] hovered = captured(target);
                assertNotNull(hovered, render + ": 題の棒だけ変わっても面へ出し直す");
                assertNotEquals(before, hovered[by * bw + bx], render + ": 出し直した面にボタンの上の色");
                assertBand(render + " ボタンの上", w.frame().title(), hovered, bw);
                assertEquals(0xFFFF0000, hovered[(T * s + 10 * s) * bw + 10 * s], render + ": 中身は残っている");
                ((WaylandWindowSystem) app.system()).connection().checkError();
            }
        }
    }

    @Test
    void theNextFrameWaitsForTheCompositorsFrameCallback() {
        assumeTrue(new WaylandWindowSystem().available(), "Wayland のコンポジタが無い（scripts/continuous-integration/wayland-headless.sh で回す）");
        try (WindowApp app = app()) {
            StandaloneHost view = new StandaloneHost(BOXES, 160, 100);
            WindowedView win = app.open(spec(WindowSpec.Render.SOFTWARE).decorated(false), view, null);
            WaylandWindow w = (WaylandWindow) win.window();
            assertTrue(app.step(), "最初のフレーム");
            assertFalse(w.frameReady(), "出した絵が画面に出るまで次の拍は来ない");
            view.post(() -> view.document().getElementById("red").setAttribute("style",
                    "position:absolute;left:0;top:0;width:40px;height:40px;background:#00f"));
            assertFalse(win.tick(0L), "拍が来るまで変わった頁も描かない");
            for (int i = 0; i < 200 && !w.frameReady(); i++) app.system().waitEvents(20); // 描かずに出来事だけ受ける
            assertTrue(w.frameReady(), "コンポジタが wl_surface.frame の知らせを返す");
            assertTrue(win.tick(0L), "拍が来たら描く");
            assertEquals(0xFF0000FF, w.lastPixels()[10 * 160 + 10], "描き直した頁を出した");
            assertFalse(w.frameReady(), "出したらまた拍を待つ");
        }
    }

    // ------------------------------------------------------------------ 補助

    private static Object lwjglCapabilities() {
        try {
            return org.lwjgl.opengl.GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    private static void captureNext(WaylandGpuTarget target) {
        if (target.vulkan() != null) target.vulkan().swapchain().captureNextPresent();
        else target.egl().captureNextSwap();
    }

    private static int[] captured(WaylandGpuTarget target) {
        return target.vulkan() != null ? target.vulkan().swapchain().captured() : target.egl().captured();
    }

    /** 面の上の帯が題の棒の画素と同じ（上下が返らず、そのまま写る）。 */
    private static void assertBand(String what, WaylandTitleBar title, int[] surface, int bw) {
        int[] bar = title.pixels();
        assertEquals(bw, title.pixelWidth(), what + ": 題の棒は窓の幅");
        int worst = 0;
        for (int y = 0; y < title.pixelHeight(); y++) {
            for (int x = 0; x < bw; x++) worst = Math.max(worst, maxDiff(surface[y * bw + x] | 0xFF000000, bar[y * bw + x] | 0xFF000000));
        }
        assertEquals(0, worst, what + ": 面の上の帯は題の棒の画素");
    }

    private static int maxDiff(int a, int b) {
        int d = 0;
        for (int sh = 0; sh < 32; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
        return d;
    }

    private static void until(WindowApp app, BooleanSupplier done) {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) {
            if (!app.step()) app.system().waitEvents(20);
        }
        assertTrue(done.getAsBoolean(), "コンポジタが答えない");
    }
}
