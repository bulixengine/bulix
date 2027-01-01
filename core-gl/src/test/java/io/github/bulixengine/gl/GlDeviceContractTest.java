package io.github.bulixengine.gl;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.lwjgl.LwjglGlApi;

import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.GpuDeviceContract;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuTexture;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** {@link GlDevice}（OpenGL 実装）に、RecordingGpuDevice と同じ振る舞いの検査を通す。GL を使えない環境ではスキップ。 */
class GlDeviceContractTest extends GpuDeviceContract {
    private static GpuRenderBackend host;
    private static String unavailable;

    @BeforeAll
    static void setUp() {
        try {
            host = GpuBackends.gl(8, 8);
            GLFW.glfwMakeContextCurrent(host.surface().windowHandle());
            GL.createCapabilities();
        } catch (Throwable t) {
            unavailable = t.toString();
            if (host != null) {
                host.close();
                host = null;
            }
        }
    }

    @AfterAll
    static void tearDown() {
        if (host != null) {
            GLFW.glfwMakeContextCurrent(0);
            host.close();
        }
    }

    @Override
    protected GpuDevice open() {
        Assumptions.assumeTrue(unavailable == null, "OpenGL を使えない: " + unavailable);
        return new GlDevice(LwjglGlApi.current());
    }

    /** 同じ文脈の上の別の装置（文脈を分け合う 2 つの窓は {@code GlSharedImagesTest}）。 */
    @Override
    protected GpuDevice peer(GpuDevice d) {
        GlDevice other = new GlDevice(LwjglGlApi.current());
        other.shareGroup(d.shareGroup());
        return other;
    }

    @Test
    void bufferWritesReachTheGpuAtTheEndOfTheFrame() {
        GlDevice d = (GlDevice) open();
        GpuBuffer b = d.createBuffer(new BufferDesc(64, BufferUsage.RECORD));
        b.map().putInt(0, 0xCAFEBABE).putInt(60, 7);
        d.beginFrame().end();
        ByteBuffer back = org.lwjgl.BufferUtils.createByteBuffer(64).order(java.nio.ByteOrder.nativeOrder());
        d.readBuffer(b, back);
        assertEquals(0xCAFEBABE, back.getInt(0));
        assertEquals(7, back.getInt(60));
    }

    /** 永続マップの無いドライバでも、命令ごとの定数は混ざらない（BX-405B）。 */
    @Test
    void everyDrawReadsItsOwnConstantsWithoutPersistentMaps() {
        open().close();
        try (GlDevice d = new GlDevice(LwjglGlApi.current(), false, 3)) {
            assertEveryDrawReadsItsOwnConstants(d);
        }
    }

    /** ホストの GL 状態を、フレームの前後で変えない（ホストのコンテキストへ相乗りしても壊さない）。 */
    @Test
    void glStateIsRestoredAtTheEndOfTheFrame() {
        GlDevice d = (GlDevice) open();
        GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 8, true));
        int fbo = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL11.glViewport(1, 2, 3, 4);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glClearColor(0.1f, 0.2f, 0.3f, 0.4f);
        GpuFrame f = d.beginFrame();
        f.beginPass(t, LoadOp.CLEAR, 0xFFFFFFFF, new int[]{1, 1, 2, 2}).end();
        f.end();
        assertEquals(fbo, GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING));
        int[] vp = new int[4];
        GL11.glGetIntegerv(GL11.GL_VIEWPORT, vp);
        assertArrayEquals(new int[]{1, 2, 3, 4}, vp);
        assertFalse(GL11.glIsEnabled(GL11.GL_SCISSOR_TEST));
        float[] c = new float[4];
        GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, c);
        assertArrayEquals(new float[]{0.1f, 0.2f, 0.3f, 0.4f}, c, 1e-6f);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        GL30.glDeleteFramebuffers(fbo);
    }

    @Test
    void depthBufferMsaaAndAdvancedShadersAreSupported() {
        GlDevice d = (GlDevice) open();
        PipelineDesc pDesc = new PipelineDesc(
                io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("scene3d_lit"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK, VertexLayout.SCENE3D);
        var pScene = d.createPipeline(pDesc);
        var pFx = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("fx"), BlendOp.PREMULTIPLIED));
        GpuTexture color = d.createTexture(TextureDesc.rgba8Linear(16, 16, true));
        GpuTexture depth = d.createTexture(new TextureDesc(16, 16, TextureFormat.DEPTH24, true, 1));
        GpuFrame f = d.beginFrame();
        f.beginPass(color, depth, LoadOp.CLEAR, 0xFF102030, 1.0f, null).end();
        f.end();
        if (d.caps().msaa()) {
            int s = Math.min(4, d.caps().maxSamples());
            GpuTexture msaaColor = d.createTexture(new TextureDesc(16, 16, TextureFormat.RGBA8, true, s));
            GpuTexture msaaDepth = d.createTexture(new TextureDesc(16, 16, TextureFormat.DEPTH24, true, s));
            GpuFrame f2 = d.beginFrame();
            f2.beginPass(msaaColor, msaaDepth, LoadOp.CLEAR, 0xFF000000, 1.0f, null).end();
            f2.copy(msaaColor, color, new int[]{0, 0, 16, 16});
            f2.end();
            msaaDepth.close();
            msaaColor.close();
        }
        depth.close();
        color.close();
        pFx.close();
        pScene.close();
    }
}
