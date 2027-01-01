package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.lwjgl.LwjglGlApi;
import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;

/**
 * 描いた物を写す・読み戻すと、直前までに描いた分が全て入っている（不具合 71）。Mesa の llvmpipe は、終わっていない先の描画が同じテクスチャを読んでいると、
 * その後に描いた分を待たずに古い中身を写す: そのドライバでだけ、装置が描き終えるのを待つ。
 */
class GlCopyOrderTest {
    private static final int N = 256;
    private static final int RED = 0xFF0000FF, GREEN = 0x00FF00FF;

    /** {@link ShaderPrograms#TEX} と同じ絵を、画素ごとに長く計算して描く（llvmpipe で 1 回 5 ms ほど。写すときにまだ終わっていないように）。 */
    private static ShaderProgram slow(String id) {
        return new ShaderProgram(id, ShaderPrograms.TEX.vertexBody(), """
                EF_UBO(0, PassParams) {
                    vec4 uDev;
                    vec2 uView;
                    float uOpacity;
                };
                EF_TEX2D(1, uTex);
                EF_LOC(0) out vec4 fragColor;
                void main() {
                    float v = uOpacity;
                    for (int i = 0; i < 400; i++) v = sin(v + gl_FragCoord.x * 0.01);
                    fragColor = texelFetch(uTex, ivec2(gl_FragCoord.xy), 0) + vec4(step(uOpacity + 5.0, v));
                }
                """, ShaderPrograms.TEX.uniforms(), ShaderPrograms.TEX.samplers(), 1, List.of());
    }

    @Test void aCopyHasEverythingDrawnWhileAnEarlierDrawStillReadsTheTexture() { readsWhatWasDrawn(true); }

    @Test void aReadbackHasEverythingDrawnWhileAnEarlierDrawStillReadsTheTexture() { readsWhatWasDrawn(false); }

    /** テクスチャを読む描画 → そのテクスチャへ描く → 別の描画先 → 写す（{@code copies}）か読み戻す。前の描画は、まだ終わっていない。 */
    private static void readsWhatWasDrawn(boolean copies) {
        GpuRenderBackend host = null;
        try {
            host = GpuBackends.gl(8, 8);
            GLFW.glfwMakeContextCurrent(host.surface().windowHandle());
            GL.createCapabilities();
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
        try (GlDevice d = new GlDevice(LwjglGlApi.current())) {
            // 別々のプログラムで描く（同じプログラムを続けて使うと、定数を書き替えるところでドライバがたまたま待つ）
            GpuPipeline reads = d.createPipeline(new PipelineDesc(slow("reads"), BlendOp.NONE)), draws = d.createPipeline(new PipelineDesc(slow("draws"), BlendOp.NONE));
            GpuTexture a = target(d), other = target(d), reader = target(d), copy = target(d), green = target(d);
            ByteBuffer reds = filled(RED), out = ByteBuffer.allocateDirect(4 * N * N);
            fill(d, green, filled(GREEN));
            int stale = 0;
            for (int i = 0; i < 10; i++) {
                fill(d, a, reds);
                fill(d, copy, reds);
                GpuFrame f = d.beginFrame();
                draw(f, reads, a, reader);
                draw(f, draws, green, a);
                f.beginPass(other, LoadOp.CLEAR, 0, null).end();
                if (copies) f.copy(a, copy, new int[]{0, 0, N, N});
                f.readback(copies ? copy : a, new int[]{0, 0, N, N}, out.clear());
                f.end();
                boolean all = true;
                for (int k = 0; k < N * N; k++) all &= out.getInt(4 * k) == GREEN;
                if (!all) stale++;
            }
            assertEquals(0, stale, "10 回のうち、描く前の中身が混ざった回");
        } finally {
            GLFW.glfwMakeContextCurrent(0);
            host.close();
        }
    }

    private static GpuTexture target(GlDevice d) { return d.createTexture(TextureDesc.rgba8(N, N, true)); }

    private static ByteBuffer filled(int rgba) {
        ByteBuffer b = ByteBuffer.allocateDirect(4 * N * N);
        while (b.hasRemaining()) b.putInt(rgba);
        return b.flip();
    }

    /** CPU から埋める（描かない: 描くと、ドライバがたまたま待つ）。 */
    private static void fill(GlDevice d, GpuTexture t, ByteBuffer pixels) {
        GpuFrame f = d.beginFrame();
        f.upload(t, 0, 0, N, N, pixels.duplicate());
        f.end();
    }

    /** {@code from} を {@code to} の全面へ写す（すぐには終わらない）。 */
    private static void draw(GpuFrame f, GpuPipeline slow, GpuTexture from, GpuTexture to) {
        ByteBuffer u = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
        u.putFloat(0).putFloat(0).putFloat(N).putFloat(N).putFloat(N).putFloat(N).putFloat(1f).flip();
        GpuPass p = f.beginPass(to, LoadOp.LOAD, 0, null);
        p.bind(slow, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{from}, u));
        p.drawInstanced(4, 1, 0);
        p.end();
    }

    /** 待つのは llvmpipe だけで、写す・読み戻す命令の直前だけ。 */
    @Test
    void onlyTheSoftwareDriverIsWaitedForBeforeReading() {
        assertEquals(List.of("glFinish", "glBlitFramebuffer", "glFinish", "glReadPixels"), reads("llvmpipe (LLVM 20.1.2, 256 bits)"));
        assertEquals(List.of("glBlitFramebuffer", "glReadPixels"), reads("NVIDIA GeForce RTX 3070 Ti/PCIe/SSE2"));
        assertEquals(List.of("glBlitFramebuffer", "glReadPixels"), reads(null));
    }

    private static List<String> reads(String renderer) {
        FaultyGl gl = new FaultyGl(true, false);
        gl.renderer = renderer;
        List<String> calls = new ArrayList<>();
        gl.watch = c -> {
            String name = c.substring(0, c.indexOf(c.contains("[") ? '[' : '('));
            if (List.of("glFinish", "glBlitFramebuffer", "glReadPixels").contains(name)) calls.add(name);
        };
        try (GlDevice d = new GlDevice(gl.api)) {
            GpuTexture a = d.createTexture(TextureDesc.rgba8(4, 4, true)), b = d.createTexture(TextureDesc.rgba8(4, 4, true));
            GpuFrame f = d.beginFrame();
            f.beginPass(a, LoadOp.CLEAR, 0, null).end();
            f.copy(a, b, new int[]{0, 0, 4, 4});
            f.readback(b, new int[]{0, 0, 4, 4}, ByteBuffer.allocateDirect(64));
            f.end();
        }
        return calls;
    }
}
