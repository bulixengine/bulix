package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * BX-405B: 定数の塊は、GPU がまだ読んでいるかもしれないバッファへ入れ直さない（{@link GlConstants}）。何が遅かったか: パスごとに同じバッファの中身を
 * {@code glBufferData} で入れ直し、GPU の仕事がたまっていると、内蔵 GPU のドライバが空くまで 23〜24 ms 待った。試験は GL の偽物（{@link FaultyGl}）で、
 * パスが結ぶバッファと、呼び出しの数を見る。
 */
class GlConstantsTest {
    private static final Pattern BOUND = Pattern.compile("glBindBufferBase\\[" + Gl.GL_UNIFORM_BUFFER + ", 0, (\\d+)]");
    private static final int RING = 3;

    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(ShaderPrograms.TEX.uniformBytes()).order(ByteOrder.nativeOrder());
    private final List<Integer> bound = new ArrayList<>();
    private FaultyGl gl;
    private GlDevice device;
    private GpuTexture target, image;
    private GpuPipeline tex, glow;
    private int stamp;

    private void open(boolean persistent) {
        gl = new FaultyGl(persistent, true);
        device = new GlDevice(gl.api, persistent, RING);
        target = device.createTexture(TextureDesc.rgba8(8, 8, true));
        image = device.createTexture(TextureDesc.rgba8(8, 8, false));
        tex = device.createPipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED));
        glow = device.createPipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.ADDITIVE));
        gl.watch = call -> {
            Matcher m = BOUND.matcher(call);
            if (m.matches() && Integer.parseInt(m.group(1)) >= 1000) bound.add(Integer.parseInt(m.group(1))); // 1000 未満はホストの物（元へ戻す）
        };
    }

    /** パスを {@code passes} 回、それぞれ定数の違う命令を 4 回。パスが結ぶバッファを返す。 */
    private List<Integer> frame(int passes) {
        bound.clear();
        GpuFrame f = device.beginFrame();
        for (int k = 0; k < passes; k++) {
            GpuPass p = f.beginPass(target, LoadOp.LOAD, 0, null);
            for (int i = 0; i < 4; i++) {
                uniforms.putInt(24, ++stamp);
                p.bind(i % 2 == 0 ? tex : glow, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{image}, uniforms));
                p.drawInstanced(4, 1, 0);
            }
            p.end();
        }
        f.end();
        assertEquals(passes, bound.size(), "結ぶのはパスごとに 1 度");
        return List.copyOf(bound);
    }

    private int count(String call) { return gl.counts.getOrDefault(call, 0); }

    private void close() {
        device.close();
        gl.assertNothingLeft("閉じた後");
        gl.assertHostState("閉じた後");
    }

    /**
     * パスが書くバッファは、同じフレームの前のパスとも、GPU で走りうる前のフレームとも違う。同じバッファへ戻るのは、そのフレームの印を待ってから。
     * 一回りした後は、作りも入れ直しもしない。
     */
    @Test
    void aPassNeverRefillsABufferTheGpuMayStillRead() { goRound(true); }

    @Test
    void theSameHoldsWithoutPersistentMaps() { goRound(false); }

    private void goRound(boolean persistent) {
        open(persistent);
        List<List<Integer>> frames = new ArrayList<>();
        for (int k = 0; k < 4 * RING; k++) {
            int waits = count("glClientWaitSync"), stores = count("glBufferData");
            List<Integer> now = frame(3);
            var running = new HashSet<>(now);
            for (int back = 1; back < RING && back <= k; back++) running.addAll(frames.get(k - back));
            assertEquals(3 * Math.min(k + 1, RING), running.size(), k + " 枚目: 走りうるフレームのパスは、どれも別のバッファ");
            assertEquals(k >= RING ? 1 : 0, count("glClientWaitSync") - waits, "戻る前に、そのフレームの印を待つ");
            assertEquals(k >= RING ? 0 : 3, count("glBufferData") - stores, "大きさを決めるのは、作るときだけ");
            if (k >= RING) assertEquals(frames.get(k - RING), now, "落ち着いたら同じバッファを回す");
            frames.add(now);
        }
        close();
    }

    /** パスの多いフレームの後は、足りない分だけを作り、次からは作らない。 */
    @Test
    void aBusyFrameOnlyAddsWhatIsMissing() {
        open(true);
        for (int k = 0; k < RING; k++) frame(1);
        int made = count("glGenBuffers");
        for (int k = 0; k < RING; k++) frame(40);
        assertEquals(39 * RING, count("glGenBuffers") - made);
        for (int k = 0; k < 2 * RING; k++) assertEquals(40, new HashSet<>(frame(40)).size());
        assertEquals(39 * RING, count("glGenBuffers") - made);
        close();
    }

    /** 終わりの印を置けなかったフレームのバッファは、次のフレームも使わない（その場で GPU を待てたかに頼らない）。 */
    @Test
    void aFrameThatCouldNotEndKeepsItsBuffers() {
        open(true);
        frame(2);
        GpuFrame f = device.beginFrame();
        bound.clear();
        GpuPass p = f.beginPass(target, LoadOp.LOAD, 0, null);
        p.bind(tex, new GpuBindings(new GpuBuffer[0], new GpuTexture[]{image}, uniforms));
        p.end();
        List<Integer> lost = List.copyOf(bound);
        gl.failAt = gl.calls + 1; // フレームの終わりの最初の呼び出しは、印を置く glFenceSync
        FaultyGl.Injected injected = assertThrows(FaultyGl.Injected.class, f::end);
        assertTrue(injected.getMessage().startsWith("glFenceSync"), injected.getMessage());
        assertFalse(frame(2).contains(lost.get(0)));
        close();
    }
}
