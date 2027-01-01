package io.github.bulixengine.gl;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.gpu.HostTurn;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GLCapabilities;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ホスト（Minecraft など）のコンテキストの中で描くビュー（BX-398。{@link HostGpu#openGl}）を、実物の GL で確かめる。
 * ホストは「GLFW を自分で初期化し、自分のコンテキストを現在にしている」アプリを模した別の GL バックエンドで代用する。
 */
class HostContextTest {

    /** この試験のスレッドは、いつもホストの描画スレッド。 */
    private static final HostTurn TURN = Runnable::run;
    private static GpuRenderBackend host;
    private static String unavailable;

    @BeforeAll
    static void probe() {
        try {
            host = GpuBackends.gl(8, 8);
        } catch (Throwable t) {
            unavailable = t.toString();
        }
    }

    @AfterAll
    static void cleanup() {
        if (host != null) host.close();
    }

    private static void requireGl() {
        Assumptions.assumeTrue(host != null, "OpenGL を使えない: " + unavailable);
    }

    private static final String HTML = "<html><body style='margin:0'>"
            + "<div style='width:8px;height:8px;background:#ff0000'></div>"
            + "<div style='width:8px;height:8px;background:#0000ff'></div></body></html>";

    /** ホストのコンテキストを現在にして、その状態（コンテキストと GLCapabilities）を返す。 */
    private static GLCapabilities makeHostCurrent() {
        GLFW.glfwMakeContextCurrent(host.surface().windowHandle());
        GL.createCapabilities();
        return GL.getCapabilities();
    }

    /**
     * 公開の {@code View} をホストの GL の文脈の上に作ると、{@code render} から戻った時点でホストの文脈が色のテクスチャを読める（同じ文脈の命令は
     * 出した順に動くので、待つ口は要らない）。
     */
    @Test
    void aPublicViewOnTheHostContextIsReadableAsSoonAsRenderReturns() {
        requireGl();
        GLCapabilities hostCaps = makeHostCurrent();
        try (io.github.bulixengine.host.View v = io.github.bulixengine.host.BulixEngine.html(HTML).size(8, 16).manualTime()
                .target(io.github.bulixengine.host.BulixEngine.Target.GPU)
                .hostDevice(HostGpu.openGl(TURN)).build()) {
            v.stepLogic(0);
            assertTrue(v.render(v.frames().committed().orElseThrow(), 0));
            assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "描画後もホストのコンテキストが現在");
            assertSame(hostCaps, GL.getCapabilities());
            var tex = v.texture().orElseThrow();
            int[] raw = new int[tex.width() * tex.height()];
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) tex.handle());
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, raw);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
            assertEquals(0xFFFF0000, raw[0 * 8 + 4], "上は赤");
            assertEquals(0xFF0000FF, raw[15 * 8 + 4], "下は青");

            // 別の細かさの追加の出力も、戻った時点で読める（大きさは CSS px × 細かさ）
            io.github.bulixengine.host.ViewOutput out = v.openOutput(2f);
            assertTrue(out.render(v.frames().committed().orElseThrow(), 0));
            var t2 = out.texture().orElseThrow();
            assertEquals(16, t2.width());
            assertEquals(32, t2.height());
            int[] raw2 = new int[16 * 32];
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) t2.handle());
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, raw2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
            assertEquals(0xFFFF0000, raw2[0 * 16 + 8], "出力の上は赤");
            assertEquals(0xFF0000FF, raw2[31 * 16 + 8], "出力の下は青");
            assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "出力の描画後もホストのコンテキストが現在");
        }
    }

    /** 同じ文脈のビューが、シェーダーと作業用の層を分け合っても、絵は 1 枚だけで描いたものと同じ（BX-403）。 */
    @Test
    void viewsOfOneContextDrawTheSamePicturesAsAlone() {
        requireGl();
        makeHostCurrent();
        io.github.bulixengine.test_support.renderer_checks.SharedPlaceCheck.check(() -> {
            Thread render = Thread.currentThread();
            return HostGpu.openGl(work -> {
                assertSame(render, Thread.currentThread());
                work.run();
            });
        });
    }

    /**
     * 縮めて貼るホストの使い方（{@code TextureHandle} の説明。BX-397）: ホストが面のテクスチャにミップマップを作り、読み方を変えたまま戻さなくても、
     * 続く描画（一部だけの描き直し・面の画素を読む {@code backdrop-filter}）の画素は変わらない。
     */
    @Test
    void mipmapsAndSamplingLeftOnTheTextureByTheHostDoNotChangeLaterFrames() {
        requireGl();
        makeHostCurrent();
        String html = "<body style='margin:0;background:#fff'><div style='position:absolute;left:0;top:0;width:64px;height:64px;"
                + "background:repeating-linear-gradient(90deg,#f00 0 3px,#00f 3px 7px)'></div>"
                + "<div id=m style='position:absolute;left:4px;top:4px;width:12px;height:12px;background:#0a0'></div>"
                + "<div style='position:absolute;left:20px;top:20px;width:30px;height:30px;backdrop-filter:blur(3px)'></div>"
                + "<div style='position:absolute;left:2px;top:50px;width:20px;height:10px;backdrop-filter:invert(1)'></div>";
        try (var plain = hostView(html); var used = hostView(html)) {
            for (int f = 0; f < 6; f++) {
                int at = f;
                for (var v : java.util.List.of(plain, used)) {
                    ((io.github.bulixengine.web.HTMLElement) v.window().getDocument().getElementById("m")).getStyle().setProperty("left", 4 + 9 * at + "px");
                    v.stepLogic(f * 16);
                    assertTrue(v.render(v.frames().committed().orElseThrow(), f * 16));
                }
                org.junit.jupiter.api.Assertions.assertArrayEquals(level(plain, 0), level(used, 0), "フレーム " + f);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) used.texture().orElseThrow().handle());
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
                assertEquals(32, GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 1, GL11.GL_TEXTURE_WIDTH), "2 段目ができる");
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
                int[] half = level(used, 1), full = level(used, 0);
                int mean = 0;
                for (int i : new int[] {0, 1, 64, 65}) mean += full[i] >> 16 & 0xFF;
                assertEquals(mean / 4.0, half[0] >> 16 & 0xFF, 2, "2 段目は今の画素を縮めたもの");
            }
        }
    }

    private static io.github.bulixengine.host.View hostView(String html) {
        return io.github.bulixengine.host.BulixEngine.html(html).size(64, 64).manualTime().target(io.github.bulixengine.host.BulixEngine.Target.GPU)
                .hostDevice(HostGpu.openGl(TURN)).build();
    }

    private static int[] level(io.github.bulixengine.host.View v, int level) {
        int[] px = new int[(64 >> level) * (64 >> level)];
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) v.texture().orElseThrow().handle());
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, level, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, px);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        return px;
    }

    @Test
    void rendersIntoATextureTheHostCanSampleAndRestoresHostState() {
        requireGl();
        GLCapabilities hostCaps = makeHostCurrent();
        GpuRenderBackend shared = onHost(8, 16, 1f);
        try {
            assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "生成後もホストのコンテキストが現在");
            assertSame(hostCaps, GL.getCapabilities(), "生成後もホストの GLCapabilities");

            SoftwareRendering.renderHtml(HTML, 8, 16, 10_000L, shared);

            assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "描画後もホストのコンテキストが現在");
            assertSame(hostCaps, GL.getCapabilities(), "描画後もホストの GLCapabilities");
            assertEquals(8, shared.textureWidth());
            assertEquals(16, shared.textureHeight());

            // ホストのコンテキストからテクスチャを直接読む（GL の向き＝下端が先頭）
            int[] raw = new int[8 * 16];
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) shared.colorTexture());
            GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, raw);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
            assertEquals(0xFFFF0000, raw[0 * 8 + 4], "上の行（GL のテクスチャの先頭の行。BX-313G で行を上からにした）は赤");
            assertEquals(0xFF0000FF, raw[15 * 8 + 4], "下の行は青");

            // CPU への読み戻しも、向きを直した結果が同じ
            Pixmap p = shared.pixmap();
            assertEquals(0xFFFF0000, p.get(4, 0));
            assertEquals(0xFF0000FF, p.get(4, 15));
            assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "読み戻し後もホストのコンテキスト");
        } finally {
            shared.close();
        }
        assertEquals(host.surface().windowHandle(), GLFW.glfwGetCurrentContext(), "close 後もホストのコンテキストが現在");
        assertSame(hostCaps, GL.getCapabilities());
    }

    @Test
    void closingTheSharedBackendDoesNotTerminateGlfwOrBreakTheHost() {
        requireGl();
        makeHostCurrent();
        for (int i = 0; i < 3; i++) {
            GpuRenderBackend b = onHost(8, 8, 1f);
            SoftwareRendering.renderHtml(HTML, 8, 8, 10_000L, b);
            b.close();
        }
        // ホストはまだ描けて、読み戻せる
        SoftwareRendering.renderHtml(HTML, 8, 8, 10_000L, host);
        assertEquals(0xFFFF0000, host.pixmap().get(4, 0));
        assertNotEquals(0, host.colorTexture());
    }

    @Test
    void hostGlObjectsSurviveBesideTheSharedBackend() {
        requireGl();
        makeHostCurrent();
        int hostTex = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, hostTex);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 2, 2, 0, GL12.GL_BGRA,
                GL12.GL_UNSIGNED_INT_8_8_8_8_REV, new int[]{1, 2, 3, 4});
        int hostFbo = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, hostFbo);
        GpuRenderBackend b = onHost(8, 8, 1f);
        try {
            SoftwareRendering.renderHtml(HTML, 8, 8, 10_000L, b);
            // ホスト側のバインドは、同じコンテキストで描いても元のまま
            assertEquals(hostFbo, GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING));
            assertEquals(hostTex, GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D));
        } finally {
            b.close();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
            GL30.glDeleteFramebuffers(hostFbo);
            GL11.glDeleteTextures(hostTex);
        }
        assertTrue(GLFW.glfwGetCurrentContext() == host.surface().windowHandle());
    }

    @Test
    void pixelsAreCompleteInEveryFrameWithoutWaiting() {
        requireGl();
        makeHostCurrent();
        GpuRenderBackend b = onHost(8, 16, 1f);
        try {
            for (int i = 0; i < 20; i++) {
                SoftwareRendering.renderHtml(HTML, 8, 16, 10_000L, b);
                int[] raw = new int[8 * 16];
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, (int) b.colorTexture());
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL12.GL_BGRA, GL12.GL_UNSIGNED_INT_8_8_8_8_REV, raw);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
                assertEquals(0xFFFF0000, raw[4], "frame " + i);
                assertEquals(0xFF0000FF, raw[15 * 8 + 4], "frame " + i);
            }
        } finally {
            b.close();
        }
    }

    /** ホストの GL の文脈の中で描く描画器（{@code View.Builder#hostDevice} と同じ経路。ホストの装置は壊さない）。 */
    private static GpuRenderBackend onHost(int cssW, int cssH, float dpr) {
        HostGpu h = HostGpu.openGl(TURN);
        return GpuBackends.open(GpuBackends.providerOnHost(h.api()), cssW, cssH, dpr, h, null);
    }

    /** ホストの文脈を借りる口は GLFW に触らない（文脈を作った道具を問わない）。コンパイルしたクラスに GLFW の名前が無いことで見る。 */
    @Test
    void theBorrowedContextNeverTouchesGlfw() throws java.io.IOException {
        for (String name : new String[]{"HostContext", "LwjglGlApi"}) {
            try (java.io.InputStream in = io.github.bulixengine.lwjgl.LwjglGl.class.getResourceAsStream(name + ".class")) {
                assertNotNull(in, name);
                String bytes = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(bytes.contains("lwjgl/glfw") || bytes.contains("Glfw"), name + " が GLFW に触る");
            }
        }
    }
}
