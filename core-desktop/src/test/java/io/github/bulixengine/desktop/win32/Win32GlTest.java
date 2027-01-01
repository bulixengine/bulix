package io.github.bulixengine.desktop.win32;
import io.github.bulixengine.spi.gpu.HostGpu;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.core.l5_host.native_window.TestWindowRenderer;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.spi.window.PresentTarget;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.spi.window.WindowEvents;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.core.l5_host.native_window.WindowedView;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.desktop.gl.FfmGlApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Win32 の窓の GPU の描画先（BX-259 ③）: 窓の DC に作る WGL のコンテキストと FFM 版の {@code GlApi}（生成した呼び出しの部品）で
 * GL の描画器が描く。LWJGL 版（GLFW の見えない窓）と同じ GL の実装で同じ画素になること・窓の大きさを追うこと・窓ごとの
 * コンテキストを切り替えること・作れないときの CPU への戻りを確かめる。見えない窓で、描いた画素は描画器から読み戻す
 * （GL の面は {@code WM_PRINTCLIENT} で写せない）。GL の無い環境（OpenGL 3.2 を作れない）では飛ばす。
 */
class Win32GlTest {
    private static final String BOXES = "<html><body style='margin:0;background:#fff'>"
            + "<div style='position:absolute;left:0;top:0;width:40px;height:40px;background:#f00'></div>"
            + "<div style='position:absolute;left:60px;top:10px;width:80px;height:50px;border:3px solid #036;border-radius:12px;"
            + "background:linear-gradient(90deg,#0c6,#fc0);box-shadow:4px 4px 6px rgba(0,0,0,.4)'></div>"
            + "<p style='position:absolute;left:10px;top:80px;margin:0;font:16px sans-serif;opacity:.8;transform:rotate(-4deg)'>"
            + "FFM と WGL で描く Hello</p></body></html>";

    @BeforeEach
    void windowsWithGl() {
        assumeTrue(Win32Window.available(), "64 ビットの Windows だけ");
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window w = system.open(spec(8, 8).render(WindowSpec.Render.GPU), new WindowEvents() {})) {
            // 作れれば良い
        } catch (RuntimeException | LinkageError e) {
            abort("OpenGL 3.2 のコンテキストを作れない: " + e);
        } finally {
            system.close();
        }
    }

    private static WindowSpec spec(int w, int h) {
        return WindowSpec.of("gl", w, h).visible(false);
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

    /** LWJGL 版（GLFW の見えない窓）で描いた画素。FFM 版のコンテキストと交互にせず、作って描いて消す（GLFW は現在のコンテキストを自分で覚える）。 */
    private static int[] drawWithLwjgl(String html, int w, int h) {
        try (GpuRenderBackend gl = GpuBackends.gl(w, h)) {
            return draw(html, w, h, gl);
        }
    }

    private static int[] drawWithWgl(String html, int w, int h) {
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window win = system.open(spec(w, h).render(WindowSpec.Render.GPU), new WindowEvents() {})) {
            assertEquals(PresentTarget.Kind.GPU, win.target().kind());
            try (TestWindowRenderer r = TestWindowRenderer.open(win.target(), w, h, 1f)) {
                return draw(html, w, h, r.backend());
            }
        } finally {
            system.close();
        }
    }

    private static void assertSamePixels(int[] want, int[] got, int w, String what) {
        assertEquals(want.length, got.length);
        int diff = 0, first = -1;
        for (int i = 0; i < want.length; i++) {
            if (want[i] != got[i]) {
                if (first < 0) first = i;
                diff++;
            }
        }
        if (diff > 0) {
            fail(what + ": " + diff + " 画素が違う（最初は (" + first % w + "," + first / w + ") LWJGL "
                    + Integer.toHexString(want[first]) + " / FFM " + Integer.toHexString(got[first]) + "）");
        }
    }

    @Test
    void wglContextIsCoreAndHasEveryFunctionTheRendererCalls() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window win = system.open(spec(16, 16).render(WindowSpec.Render.GPU), new WindowEvents() {})) {
            WglPlatform platform = ((Win32GlTarget) win.target()).platform();
            FfmGlApi gl = (FfmGlApi) platform.gl();
            assertTrue(gl.version(3, 2), "OpenGL 3.2 以上: " + gl.describe());
            List<String> missing = gl.functions().missing();
            List<String> optional = List.of("glBufferStorage"); // GL 4.4 か GL_ARB_buffer_storage の無い実装では無い（描画器は版で選ぶ）
            assertTrue(optional.containsAll(missing), "描画器が呼ぶ関数が無い: " + missing);
            assertEquals(win.handle(), platform.windowHandle());
        } finally {
            system.close();
        }
    }

    @Test
    void ffmGlDrawsTheSamePixelsAsLwjglGl() {
        int[] lwjgl = drawWithLwjgl(BOXES, 200, 120);
        int[] ffm = drawWithWgl(BOXES, 200, 120);
        assertEquals(0xFFFF0000, ffm[10 * 200 + 10], "赤い箱が描ける");
        assertSamePixels(lwjgl, ffm, 200, "小さな頁");
    }

    /**
     * GLFW も LWJGL も使わずに作ったコンテキスト（WGL）をホストの物として渡しても、同じ口で同じ画素を描く（BX-398。{@code HostGpu.openGl}）。コンテキストは
     * 切り替わらず、LWJGL の能力もスレッドに残らない。
     */
    @Test
    void aWglContextOfTheHostIsBorrowedAsItIs() {
        int[] own = drawWithLwjgl(BOXES, 200, 120);
        Win32WindowSystem system = new Win32WindowSystem();
        try (Win32Window win = system.open(spec(16, 16).render(WindowSpec.Render.GPU), new WindowEvents() {})) {
            WglPlatform host = ((Win32GlTarget) win.target()).platform();
            host.enter();
            long context = win.handles().currentContext();
            assertNotEquals(0L, context);
            try (View v = BulixEngine.html(BOXES).size(200, 120).manualTime().target(BulixEngine.Target.GPU).hostDevice(HostGpu.openGl(Runnable::run)).build()) {
                for (int i = 0; i < 3; i++) {
                    v.frame(16 * i, true);
                    assertSamePixels(own, v.pixels(), 200, "WGL のホスト " + i);
                    assertEquals(context, win.handles().currentContext(), "ホストのコンテキストのまま");
                    assertNull(lwjglCapabilities(), "LWJGL の能力は番の間だけ");
                }
                org.lwjgl.opengl.GL.createCapabilities();
                assertTrue(org.lwjgl.opengl.GL11C.glIsTexture((int) v.texture().orElseThrow().handle()), "ホストのコンテキストの中の名前");
                assertEquals(0, org.lwjgl.opengl.GL11C.glGetError());
                org.lwjgl.opengl.GL.setCapabilities(null);
            }
            assertEquals(context, win.handles().currentContext());
            assertNull(lwjglCapabilities());
        } finally {
            system.close();
        }
    }

    private static Object lwjglCapabilities() {
        try {
            return org.lwjgl.opengl.GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    @Test
    void ffmGlDrawsTheShowcaseLikeLwjglGl() throws IOException {
        Path showcase = TestDocuments.path("showcase.html");
        assumeTrue(Files.isRegularFile(showcase), "見本の頁（dev の枝）");
        String html = Files.readString(showcase, StandardCharsets.UTF_8).replace("\r\n", "\n");
        assertSamePixels(drawWithLwjgl(html, 800, 600), drawWithWgl(html, 800, 600), 800, "showcase");
    }

    @Test
    void gpuWindowDrawsAndFollowsResize() {
        Win32WindowSystem system = new Win32WindowSystem();
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowedView win = app.open(spec(160, 100).render(WindowSpec.Render.GPU), new StandaloneHost(BOXES, 160, 100), null);
            assertEquals(PresentTarget.Kind.GPU, win.window().target().kind(), "GPU と名指した窓は、初めから GPU で描く");
            assertTrue(app.step(), "最初のフレームを描く");
            assertEquals(0xFFFF0000, TestWindowRenderer.backendOf(win).pixmap().pixels()[10 * 160 + 10]);

            Win32Window w = (Win32Window) win.window();
            w.post(Win32.WM_SIZE, 0, Win32Capture.point(300, 200));
            system.pollEvents();
            GpuRenderBackend gl = (GpuRenderBackend) TestWindowRenderer.backendOf(win);
            assertEquals(300, gl.textureWidth(), "GL の描画先を窓の大きさにする");
            assertEquals(200, gl.textureHeight());
            assertEquals(300, win.view().width(), "ビューも窓の大きさを追う");
            Pixmap pm = gl.pixmap();
            assertEquals(300, pm.width());
            assertEquals(0xFFFF0000, pm.pixels()[10 * 300 + 10], "大きさを変えた中で描き直した");
        }
    }

    @Test
    void eachWindowDrawsInItsOwnContext() {
        String blue = BOXES.replace("#f00", "#00f");
        Win32WindowSystem system = new Win32WindowSystem();
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowedView a = app.open(spec(120, 80).render(WindowSpec.Render.GPU), new StandaloneHost(BOXES, 120, 80), null);
            WindowedView b = app.open(spec(120, 80).render(WindowSpec.Render.GPU), new StandaloneHost(blue, 120, 80), null);
            assertTrue(app.step());
            // b が最後に描いたので b のコンテキストが現在のまま。a の読み戻しは a のコンテキストへ切り替えて読む
            assertEquals(0xFFFF0000, TestWindowRenderer.backendOf(a).pixmap().pixels()[10 * 120 + 10], "窓 a は赤");
            assertEquals(0xFF0000FF, TestWindowRenderer.backendOf(b).pixmap().pixels()[10 * 120 + 10], "窓 b は青");
        }
    }

    @Test
    void autoFallsBackToTheCpuWhenTheGpuTargetCannotBeMade() {
        Win32WindowSystem system = new Win32WindowSystem(window -> {
            throw new IllegalStateException("GL の無い環境");
        });
        try (WindowApp app = new WindowApp(system, new Clock.Manual())) {
            WindowedView win = app.open(spec(160, 100), new StandaloneHost(BOXES, 160, 100), null);
            assertEquals(PresentTarget.Kind.SOFTWARE, win.window().target().kind(), "AUTO は CPU で描く");
            assertTrue(app.step());
            assertEquals(0xFF0000, Win32Capture.client((Win32Window) win.window(), 160, 100)[10 * 160 + 10], "CPU の画素が窓に出る");
        }
    }

    @Test
    void gpuRequestDoesNotOpenWithoutTheGpuTarget() {
        Win32WindowSystem system = new Win32WindowSystem(window -> {
            throw new IllegalStateException("GL の無い環境");
        });
        try {
            IllegalStateException e = assertThrows(IllegalStateException.class,
                    () -> system.open(spec(40, 40).render(WindowSpec.Render.GPU), new WindowEvents() {}));
            assertEquals("GL の無い環境", e.getMessage());
            assertTrue(system.windows().isEmpty(), "開きかけの窓を消した");
        } finally {
            system.close();
        }
    }

    @Test
    void softwareRequestNeverMakesAGlContext() {
        Win32WindowSystem system = new Win32WindowSystem(window -> {
            throw new AssertionError("CPU を求めたのに GPU の描画先を作ろうとした");
        });
        try (Win32Window w = system.open(spec(40, 40).render(WindowSpec.Render.SOFTWARE), new WindowEvents() {})) {
            assertEquals(PresentTarget.Kind.SOFTWARE, w.target().kind());
        } finally {
            system.close();
        }
    }
}
