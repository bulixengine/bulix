package io.github.bulixengine.gl;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.lwjgl.LwjglGlApi;

import io.github.bulixengine.platform.gpu.ViewFormat;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.GpuRecords;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuRecordStore;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * 実際の OpenGL 上で {@link GlDevice} のレコードバッファ・永続 3 面リング・フェンス同期を確かめる。
 * GPU のシェーダー（{@link io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderSources#RECORDS}）がバッファテクスチャ越しに変換の記録を読み、
 * その結果を CPU が書いた記録と突き合わせる（記録は平坦な行列。決定 BL）。永続マップ経路と {@code glBufferSubData} 経路の両方を通す。
 * GL を使えない環境ではスキップ。
 */
class GlVramDeviceTest {
    private static GpuRenderBackend host;
    private static String unavailable;
    private static int vao, program, fbo, tex;
    private static final int SLOTS = 16;

    @BeforeAll
    static void setUp() {
        try {
            host = GpuBackends.gl(8, 8);
            GLFW.glfwMakeContextCurrent(host.surface().windowHandle());
            GL.createCapabilities();
            vao = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vao);
            program = link(io.github.bulixengine.platform.gpu.Glsl.gl150("""
                    void main() {
                        vec2 p = vec2(float((EF_VERTEX_ID << 1) & 2), float(EF_VERTEX_ID & 2));
                        gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
                    }
                    """), io.github.bulixengine.platform.gpu.Glsl.gl150(io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderSources.RECORDS + """
                    out vec4 o;
                    void main() {
                        int x = int(gl_FragCoord.x);
                        mat3 w = recPose(x >> 1);
                        o = ((x & 1) == 0) ? vec4(w[0].x, w[0].y, w[1].x, w[1].y) : vec4(w[2].x, w[2].y, 0.0, 0.0);
                    }
                    """));
            tex = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, SLOTS * 2, 1, 0, GL11.GL_RGBA, GL11.GL_FLOAT, (FloatBuffer) null);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            fbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
            assertEquals(GL30.GL_FRAMEBUFFER_COMPLETE, GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER));
        } catch (Throwable t) {
            unavailable = t.toString();
            if (host != null) { host.close(); host = null; }
        }
    }

    @AfterAll
    static void tearDown() {
        if (host != null) host.close();
    }

    private static int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(GL20.glGetShaderInfoLog(s));
        return s;
    }

    private static int link(String vs, String fs) {
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, compile(GL20.GL_VERTEX_SHADER, vs));
        GL20.glAttachShader(p, compile(GL20.GL_FRAGMENT_SHADER, fs));
        GL20.glLinkProgram(p);
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) throw new IllegalStateException(GL20.glGetProgramInfoLog(p));
        return p;
    }

    private static void requireGl() {
        Assumptions.assumeTrue(host != null, "OpenGL を使えない: " + unavailable);
    }

    /** 全スロットの姿勢を GPU で読んで読み戻す: スロットごとに {@code [a b c d tx ty]}。 */
    private static float[][] gpuWorldMatrices(GlDevice dev, GpuRecordStore store) {
        GpuFrame f = dev.beginFrame();
        store.flush();
        return drawOnlyWorldMatrices(dev, store, f);
    }

    private static long copiedBytes(GpuRecords t) {
        return t.transforms.ringCopiedBytes() + t.clips.ringCopiedBytes() + t.effects.ringCopiedBytes()
                + t.primitives.ringCopiedBytes() + t.order.ringCopiedBytes();
    }

    private static void buildScene(GpuRecords t, Random r) {
        for (int i = 0; i < SLOTS; i++) {
            int s = t.addTransform();
            moveRandomly(t, s, r);
        }
    }

    /** 拡縮・回転・傾き・平行移動を含む行列（CPU が解いた姿勢）を書く。 */
    private static void moveRandomly(GpuRecords t, int s, Random r) {
        t.setTransformMatrix(s, 0.5f + r.nextFloat(), r.nextFloat() - 0.5f, r.nextFloat() - 0.5f,
                0.5f + r.nextFloat(), r.nextFloat() * 80 - 40, r.nextFloat() * 80 - 40);
    }

    private static void assertMatchesCpu(GpuRecords t, float[][] gpu, String msg) {
        for (int s = 0; s < SLOTS; s++) {
            for (int k = 0; k < 6; k++) {
                float m = t.transforms.getFloat(s, 4 * k);
                float tol = 2e-3f * Math.max(1f, Math.abs(m));
                assertEquals(m, gpu[s][k], tol, msg + " slot " + s + " comp " + k);
            }
        }
    }

    private void runBothPaths(boolean persistentRequested) {
        requireGl();
        if (persistentRequested) Assumptions.assumeTrue(GlDevice.supportsPersistentMapping(LwjglGlApi.current()), "永続マップ非対応");
        GlDevice dev = new GlDevice(LwjglGlApi.current(), persistentRequested, 3);
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            assertEquals(persistentRequested, store.isPersistent());
            GpuRecords t = store.records;
            buildScene(t, new Random(21));
            long before = copiedBytes(t);
            store.flush();
            assertTrue(copiedBytes(t) > before);
            assertMatchesCpu(t, gpuWorldMatrices(dev, store), persistentRequested ? "persistent" : "subdata");

            // 差分だけを書き換えて読み直す: 動いた 2 つの図形の姿勢
            Random r = new Random(4);
            moveRandomly(t, 1, r);
            moveRandomly(t, 4, r);
            long before2 = copiedBytes(t);
            store.flush();
            long sent2 = copiedBytes(t) - before2;
            assertTrue(sent2 > 0 && sent2 <= 4L * GpuRecords.TRANSFORM_STRIDE, "差分は動いた記録の範囲だけ: " + sent2);
            assertMatchesCpu(t, gpuWorldMatrices(dev, store), "after-update");
        }
    }

    @Test
    void shaderReadsTreesThroughPersistentMapping() { runBothPaths(true); }

    @Test
    void shaderReadsTreesThroughBufferSubData() { runBothPaths(false); }

    @Test
    void buffersStartZeroedAndReadBackWhatWasWritten() {
        requireGl();
        GlDevice dev = new GlDevice(LwjglGlApi.current(), false, 3);
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            ByteBuffer zero = ByteBuffer.allocateDirect((int) store.transforms.size()).order(ByteOrder.nativeOrder());
            dev.readBuffer(store.transforms, zero);
            for (int i = 0; i < zero.capacity(); i += 4) assertEquals(0, zero.getInt(i), "GPU バッファは 0 で始まる");
            int s = store.records.addTransform();
            store.records.setTransformMatrix(s, 2f, 0f, 0f, 1f, 12.5f, -3f);
            long before = store.records.transforms.ringCopiedBytes();
            store.flush();
            assertEquals(GpuRecords.TRANSFORM_STRIDE, store.records.transforms.ringCopiedBytes() - before, "1 レコード分");
            GpuFrame f = dev.beginFrame();
            dev.flushBuffersForTest();
            f.end();
            ByteBuffer gpu = ByteBuffer.allocateDirect((int) store.transforms.size()).order(ByteOrder.nativeOrder());
            dev.readBuffer(store.transforms, gpu);
            int base = s * GpuRecords.TRANSFORM_STRIDE;
            assertEquals(2f, gpu.getFloat(base));
            assertEquals(12.5f, gpu.getFloat(base + 16));
            assertEquals(-3f, gpu.getFloat(base + 20));
            long before2 = store.records.transforms.ringCopiedBytes();
            store.flush();
            assertEquals(0, store.records.transforms.ringCopiedBytes() - before2, "変更が無ければ転送 0");
        }
    }

    @Test
    void ringOfThreeSegmentsStaysCorrectWhileValuesChangeEveryFrame() {
        requireGl();
        Assumptions.assumeTrue(GlDevice.supportsPersistentMapping(LwjglGlApi.current()), "永続マップ非対応");
        GlDevice dev = new GlDevice(LwjglGlApi.current(), true, 3);
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            assertEquals(3, dev.segmentCount(store.transforms), "既定は 3 面");
            GpuRecords t = store.records;
            buildScene(t, new Random(5));
            Random r = new Random(77);
            // 正規の形 beginFrame → 書き込み → flush → 描画 → endFrame を、リングが何周もするまで繰り返す
            for (int frame = 0; frame < 20; frame++) {
                GpuFrame gf = dev.beginFrame();
                moveRandomly(t, 1 + (frame % 3) * 3, r);
                if (frame % 4 == 0) moveRandomly(t, 2 + frame % 5, r);
                assertEquals(0, store.flush());
                assertMatchesCpu(t, drawOnlyWorldMatrices(dev, store, gf), "ring frame " + frame);
            }
            assertEquals(GL11.GL_NO_ERROR, GL11.glGetError());
        }
    }

    @Test
    void everyRingSegmentConvergesToTheSameContentAfterACycle() {
        requireGl();
        Assumptions.assumeTrue(GlDevice.supportsPersistentMapping(LwjglGlApi.current()), "永続マップ非対応");
        GlDevice dev = new GlDevice(LwjglGlApi.current(), true, 3);
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            GpuRecords t = store.records;
            buildScene(t, new Random(9));
            for (int frame = 0; frame < 4; frame++) { // 途中（frame 1）の変更が 3 面を一巡するまで
                GpuFrame gf = dev.beginFrame();
                if (frame == 1) t.setTransformMatrix(1, 1f, 0f, 0f, 1f, 11f, 22f);
                store.flush();
                drawOnlyWorldMatrices(dev, store, gf);
            }
            // 変更の後 3 フレームで全面が現在になった: どの面の GPU 側も CPU の影と同じ
            for (int seg = 0; seg < 3; seg++) {
                ByteBuffer gpu = ByteBuffer.allocateDirect((int) store.transforms.size()).order(ByteOrder.nativeOrder());
                dev.readBuffer(store.transforms, gpu, seg);
                for (int slot = 0; slot < SLOTS; slot++) {
                    for (int off = 0; off < GpuRecords.TRANSFORM_STRIDE; off += 4) {
                        assertEquals(t.transforms.getInt(slot, off), gpu.getInt(slot * GpuRecords.TRANSFORM_STRIDE + off),
                                "seg " + seg + " slot " + slot + " off " + off);
                    }
                }
            }
        }
    }

    @Test
    void ringDoesNotStallWhenTheGpuIsStillBusyWithThePreviousFrame() {
        requireGl();
        Assumptions.assumeTrue(GlDevice.supportsPersistentMapping(LwjglGlApi.current()), "永続マップ非対応");
        GlDevice dev = new GlDevice(LwjglGlApi.current(), true, 3);
        try (GpuRecordStore ring = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            buildScene(ring.records, new Random(3));
            for (int frame = 0; frame < 12; frame++) {
                GpuFrame gf = dev.beginFrame();
                ring.records.setTransformMatrix(1, 1f, 0f, 0f, 1f, frame, frame);
                ring.flush();
                drawOnlyWorldMatrices(dev, ring, gf);
            }
            assertEquals(GL11.GL_NO_ERROR, GL11.glGetError());
            // 最後のフレームの結果も CPU と一致（リングで取り違えていない）
            GpuFrame gf = dev.beginFrame();
            ring.flush();
            assertMatchesCpu(ring.records, drawOnlyWorldMatrices(dev, ring, gf), "after-ring");
        }
    }

    @Test
    void allRecordBuffersShareOneFencePerFrame() {
        requireGl();
        Assumptions.assumeTrue(GlDevice.supportsPersistentMapping(LwjglGlApi.current()), "永続マップ非対応");
        GlDevice dev = new GlDevice(LwjglGlApi.current(), true, 3);
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            buildScene(store.records, new Random(2));
            int frames = 12;
            for (int f = 0; f < frames; f++) {
                GpuFrame gf = dev.beginFrame();
                store.records.setTransformMatrix(1, 1f, 0f, 0f, 1f, f, f);
                store.flush();
                assertMatchesCpu(store.records, drawOnlyWorldMatrices(dev, store, gf), "shared fence frame " + f);
            }
            assertEquals(frames, dev.fencesPlaced(), "フェンスはフレームにつき 1 つ（バッファ 5 本ぶんではない）");
            assertTrue(dev.fenceWaits() <= frames, "待ち（フェンスがあった回数）もフレームにつき高々 1 回: " + dev.fenceWaits());
            // 書き込み前の待ちは現在の面に限られ、3 面のどのバッファも取り違えない（全面が影と一致）
            for (int f = 0; f < 3; f++) {
                GpuFrame gf = dev.beginFrame();
                store.flush();
                drawOnlyWorldMatrices(dev, store, gf);
            }
            for (int seg = 0; seg < 3; seg++) {
                ByteBuffer gpu = ByteBuffer.allocateDirect((int) store.transforms.size()).order(ByteOrder.nativeOrder());
                dev.readBuffer(store.transforms, gpu, seg);
                for (int slot = 0; slot < SLOTS; slot++) {
                    assertEquals(store.records.transforms.getInt(slot, 0), gpu.getInt(slot * GpuRecords.TRANSFORM_STRIDE), "seg " + seg + " slot " + slot);
                }
            }
            assertEquals(GL11.GL_NO_ERROR, GL11.glGetError());
        }
    }

    /** 書き込み・flush は呼び出し側が済ませた後に、描画して読み戻す（beginFrame / flush は呼ばない）。 */
    private static float[][] drawOnlyWorldMatrices(GlDevice dev, GpuRecordStore store, GpuFrame gf) {
        dev.flushBuffersForTest();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL11.glViewport(0, 0, SLOTS * 2, 1);
        GL20.glUseProgram(program);
        dev.bindBufferViewForTest(store.transforms, 0, ViewFormat.FLOAT32);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "uTrF"), 0);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        gf.end();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        FloatBuffer px = BufferUtils.createFloatBuffer(SLOTS * 2 * 4);
        GL11.glReadPixels(0, 0, SLOTS * 2, 1, GL11.GL_RGBA, GL11.GL_FLOAT, px);
        assertEquals(GL11.GL_NO_ERROR, GL11.glGetError());
        float[][] out = new float[SLOTS][6];
        for (int s = 0; s < SLOTS; s++) {
            out[s][0] = px.get(s * 8); out[s][1] = px.get(s * 8 + 1); out[s][2] = px.get(s * 8 + 2); out[s][3] = px.get(s * 8 + 3);
            out[s][4] = px.get(s * 8 + 4); out[s][5] = px.get(s * 8 + 5);
        }
        return out;
    }

    @Test
    void persistentMappingMatchesCapabilityAndFencesDoNotStall() {
        requireGl();
        boolean supported = GlDevice.supportsPersistentMapping(LwjglGlApi.current());
        GlDevice dev = new GlDevice(LwjglGlApi.current());
        try (GpuRecordStore store = new GpuRecordStore(dev, 64, 8, 8, 64)) {
            assertEquals(supported, store.isPersistent(), "対応していれば自動で永続マップ");
            for (int frame = 0; frame < 30; frame++) {
                GpuFrame gf = dev.beginFrame();
                store.records.setTransformMatrix(store.records.addTransform(), 1f, 0f, 0f, 1f, frame, 0f);
                store.flush();
                drawOnlyWorldMatrices(dev, store, gf);
            }
        }
        assertEquals(GL11.GL_NO_ERROR, GL11.glGetError());
    }
}
