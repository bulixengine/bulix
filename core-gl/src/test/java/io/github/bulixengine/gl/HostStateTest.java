package io.github.bulixengine.gl;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;

/**
 * ホストが GL の状態を全て変えた文脈（{@link HostileGl}）でも、自前の文脈で描いたものと全画素が同じで、ホストの状態は元のまま（BX-398）。描き手は走査の
 * 途中で自分の文脈のまま描き、状態を好きに変えてよい。
 */
class HostStateTest {
    private static final int W = 160, H = 160;
    /** 図形・影・字形・画像・ぼかし・混ぜ方・保つ層・背景のぼかし・3D のほか、ホストの描き手の要素。 */
    private static final String PAGE = "<body style='margin:0;background:#fff;font:10px sans-serif'><p style='margin:2px'>Host state 状態</p>"
            + "<div style='width:60px;height:20px;border:2px solid #036;border-radius:8px;background:linear-gradient(90deg,#0c6,#fc0);box-shadow:3px 3px 5px #0006'></div>"
            + "<x-host style='position:absolute;left:100px;top:4px'></x-host><x-host style='position:absolute;left:100px;top:30px;opacity:.5'></x-host>"
            + "<div style='width:40px;height:20px;background:#369;filter:blur(3px)'></div>"
            + "<div style='width:40px;height:20px;background:#c34;mix-blend-mode:multiply;margin-top:-14px'></div>"
            + "<div id=m style='will-change:transform;position:absolute;left:4px;top:90px;width:50px;height:30px;background:#2a58;clip-path:circle(14px at 20px 14px)'>layer</div>"
            + "<div style='position:absolute;left:20px;top:80px;width:50px;height:40px;backdrop-filter:blur(2px) invert(.3)'></div>"
            + "<div style='position:absolute;left:90px;top:80px;width:60px;height:60px;border-radius:50%;background:conic-gradient(#f00,#0f0,#00f,#f00)'></div></body>";

    /** GLFW を動かしたままにする自前の描画器（エンジンの最後の使い手が閉じると、GLFW はホストの窓も消す）。 */
    private static GpuRenderBackend keeper;
    private long window;

    @BeforeAll
    static void open() {
        try {
            keeper = GpuBackends.gl(8, 8);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    @AfterAll
    static void close() {
        if (keeper != null) keeper.close();
    }

    @AfterEach
    void closeWindow() {
        if (window == 0) return;
        GLFW.glfwMakeContextCurrent(0);
        GL.setCapabilities(null);
        GLFW.glfwDestroyWindow(window);
        window = 0;
    }

    /** ホストの文脈を作って現在にする（{@code core} なら 3.2 core、そうでなければ互換プロファイル）。 */
    private void openHost(boolean core) {
        openHost(core, 2);
    }

    private void openHost(boolean core, int minor) {
        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        if (core) {
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, minor);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);
        }
        window = GLFW.glfwCreateWindow(32, 32, "host", 0, 0);
        Assumptions.assumeTrue(window != 0, "OpenGL の文脈を作れない");
        GLFW.glfwMakeContextCurrent(window);
        Assumptions.assumeTrue(GL.createCapabilities().OpenGL32, "OpenGL 3.2 に満たない");
    }

    /** 1 つの描き方の結果: フレームごとの画素。 */
    private static List<int[]> frames(View.Builder b, Runnable painter, Runnable before, Runnable after) {
        List<int[]> out = new ArrayList<>();
        try (View v = b.size(W, H).manualTime().target(BulixEngine.Target.GPU).gpu(GpuApi.GL).extension(ctx -> ctx.elements().define("x-host")
                .intrinsicSize(a -> IntrinsicSize.of(20, 20)).renderer(slot -> {
                    painter.run();
                    return HostDrawing.pixels(checker(slot.pixelWidth(), slot.pixelHeight()));
                }).register()).build()) {
            for (int i = 0; i < 5; i++) {
                v.window().getDocument().getElementById("m").setAttribute("style", v.window().getDocument().getElementById("m").getAttribute("style")
                        .replaceFirst("left:\\d+px", "left:" + (4 + 3 * i) + "px"));
                v.stepLogic(16 * i);
                before.run();
                assertTrue(v.render(v.frames().committed().orElseThrow(), 16 * i));
                after.run();
                out.add(v.pixels().clone());
                after.run();
            }
        }
        return out;
    }

    private static io.github.bulixengine.extension.SurfaceImage checker(int w, int h) {
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = (i % w / 4 + i / w / 4 & 1) == 0 ? 0xFFFF8800 : 0xFF0044FF;
        return io.github.bulixengine.extension.SurfaceImage.of(w, h, px);
    }

    private void compare(boolean core) {
        openHost(core);
        List<int[]> own = frames(BulixEngine.html(PAGE), () -> { }, () -> { }, () -> { });
        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        HostileGl host = new HostileGl();
        try {
            Map<String, String> plain = host.read();
            host.place();
            Map<String, String> placed = host.read();
            List<String> same = new ArrayList<>();
            placed.forEach((k, v) -> { if (v.equals(plain.get(k))) same.add(k); });
            assertTrue(same.size() <= 6, "置いても変わらない行が多い（試験が見ていない）: " + same);

            int[] painted = new int[1];
            int texture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
            List<int[]> borrowed = frames(BulixEngine.html(PAGE).hostDevice(HostGpu.openGl(Runnable::run)), () -> {
                painted[0]++;
                assertEquals(placed, host.read(), "描き手から見えるのは、ホストが置いたままの状態");
                // 描き手は自分の描画先へ描き、状態を変えたまま戻る（次に描くまで、それがホストの状態）
                GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
                GL11C.glViewport(2, 2, 6, 6);
                host.place();
            }, () -> { }, () -> {
                assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError(), "GL の誤り");
                assertEquals(placed, host.read(), "描いた後のホストの状態");
                assertEquals(window, GLFW.glfwGetCurrentContext(), "文脈は切り替わらない");
            });
            assertTrue(painted[0] > 0 && texture != 0, "描き手を呼ぶ場面であること");
            assertEquals(own.size(), borrowed.size());
            for (int i = 0; i < own.size(); i++) assertArrayEquals(own.get(i), borrowed.get(i), "フレーム " + i + ": 自前の文脈と同じ画素");
            assertNotEquals(0, own.getFirst()[10 * W + 10]);
            assertEquals(placed, host.read(), "ビューを閉じた後のホストの状態");
            assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
        } finally {
            host.close();
        }
    }

    @Test
    void aCoreContextInAnyStateGivesTheSamePixels() {
        compare(true);
    }

    @Test
    void aCompatibilityContextInAnyStateGivesTheSamePixels() {
        compare(false);
    }

    /** ホストが自分の GPU の時間を測っている中でも、エンジンの測りが動き、ホストの測りも終わる。 */
    @Test
    void gpuTimingWorksInsideTheHostsOwnQuery() {
        openHost(true, 3); // 時刻の問い合わせは 3.3 から
        int query = GL33C.glGenQueries();
        GL33C.glBeginQuery(GL33C.GL_TIME_ELAPSED, query);
        try (var gl = GpuBackends.open(GpuBackends.providerOnHost(GpuApi.GL), 32, 32, 1f,
                HostGpu.openGl(Runnable::run), null)) {
            assertTrue(gl.surface().enableGpuTiming());
            var page = new io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost("<body style='background:#036'>x</body>", 32, 32);
            for (int i = 0; i < 30; i++) {
                gl.invalidate();
                page.frame(1000 + 16 * i, gl, true);
            }
            GL11C.glFinish();
            gl.invalidate();
            page.frame(3000, gl, true);
            assertTrue(gl.surface().lastGpuMillis() >= 0, "測りが届く");
        }
        GL33C.glEndQuery(GL33C.GL_TIME_ELAPSED);
        assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError(), "ホストの問い合わせと混ざらない");
        assertTrue(GL33C.glGetQueryObjecti64(query, GL33C.GL_QUERY_RESULT) >= 0);
        GL33C.glDeleteQueries(query);
    }

    /** LWJGL の能力をスレッドに付けていないホスト（LWJGL を使わずに文脈を作った）でも描け、番の後は付いていないまま。 */
    @Test
    void aHostWithoutLwjglCapabilitiesIsServed() {
        openHost(true);
        GL.setCapabilities(null);
        try (View v = BulixEngine.html("<body style='margin:0;background:#036'></body>").size(8, 8).manualTime().target(BulixEngine.Target.GPU)
                .hostDevice(HostGpu.openGl(Runnable::run)).build()) {
            v.frame(0, true);
            assertEquals(0xFF003366, v.pixels()[9]);
            assertNull(capabilities(), "番の後は、スレッドに何も付いていない");
        }
        assertNull(capabilities());
        GL.createCapabilities();
        assertEquals(GL11C.GL_NO_ERROR, GL11C.glGetError());
    }

    private static Object capabilities() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    /** 描き手の中で別のビューを描き、そのテクスチャを貼る（世界の中のモニターの頁）。同じ文脈・同じ番でも混ざらず、毎フレームの新しい絵が写る。 */
    @Test
    void aPainterMayDrawAnotherViewAndShowIt() {
        openHost(true);
        io.github.bulixengine.platform.gpu.HostTurn turn = Runnable::run;
        try (HostileGl host = new HostileGl(); View inner = BulixEngine.html("<body id=b style='margin:0;background:#f00'></body>").size(8, 8).manualTime()
                .target(BulixEngine.Target.GPU).hostDevice(HostGpu.openGl(turn)).build();
             View outer = BulixEngine.html("<body style='margin:0;background:#036'><x-host style='display:block'></x-host></body>").size(32, 32).manualTime().target(BulixEngine.Target.GPU)
                     .hostDevice(HostGpu.openGl(turn)).extension(ctx -> ctx.elements().define("x-host").intrinsicSize(a -> IntrinsicSize.of(8, 8)).renderer(slot -> {
                         inner.render(inner.frames().committed().orElseThrow(), 0);
                         return HostDrawing.texture(inner.texture().orElseThrow().handle(), 8, 8);
                     }).register()).build()) {
            host.place();
            Map<String, String> placed = host.read();
            for (String color : new String[]{"#ff0000", "#00ff00", "#0000ff"}) {
                inner.window().getDocument().getElementById("b").setAttribute("style", "margin:0;background:" + color);
                inner.stepLogic(0);
                outer.frame(0, true);
                assertEquals(placed, host.read(), color);
                int[] px = outer.pixels();
                assertEquals(0xFF000000 | Integer.parseInt(color.substring(1), 16), px[4 * 32 + 4], color);
                assertEquals(0xFF003366, px[20 * 32 + 20]);
            }
        }
    }

    /** 描き手が GL の名前になりえない値を返したフレームは、理由つきの例外を投げ、ホストの状態を戻し、次のフレームは描ける。 */
    @Test
    void aWrongTextureNameFailsOnlyThatFrame() {
        openHost(true);
        long[] name = {1L << 40};
        try (HostileGl host = new HostileGl(); View v = BulixEngine.html("<body style='margin:0;background:#036'><x-host></x-host></body>").size(32, 32).manualTime()
                .target(BulixEngine.Target.GPU).hostDevice(HostGpu.openGl(Runnable::run)).extension(ctx -> ctx.elements().define("x-host")
                        .intrinsicSize(a -> IntrinsicSize.of(8, 8)).renderer(slot -> name[0] == 0 ? null : HostDrawing.texture(name[0], 8, 8)).register()).build()) {
            host.place();
            Map<String, String> placed = host.read();
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> v.frame(0, true));
            assertEquals(placed, host.read());
            name[0] = 0;
            v.frame(16, true);
            assertEquals(0xFF003366, v.pixels()[20 * 32 + 20]);
            assertEquals(placed, host.read());
        }
    }

    /** 番の中に文脈が無ければ、ビューを作る所で理由つきで断る（自前の文脈へは逃げない）。 */
    @Test
    void aTurnWithoutAContextIsRefused() {
        openHost(true);
        GLFW.glfwMakeContextCurrent(0);
        GL.setCapabilities(null);
        IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> BulixEngine.html("<body></body>").size(8, 8).target(BulixEngine.Target.GPU).hostDevice(HostGpu.openGl(Runnable::run)).build().frame(0, true));
        assertTrue(all(e).contains("コンテキストが無い"), all(e));
        GLFW.glfwMakeContextCurrent(window);
    }

    private static String all(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (; t != null; t = t.getCause()) sb.append(t.getMessage()).append(" / ");
        return sb.toString();
    }
}
