package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * GL の装置と物を作る・使う・閉じる間の全ての GL の呼び出しを 1 つずつ失敗させる（BX-389。偽物は {@link FaultyGl}）。どの位置で失敗しても、
 * 残る物 0・ホストの結び付けと状態の差 0・消した回数は各 1 で、装置は次のフレームを描ける。
 */
class GlFailureInjectionTest {
    private GlDevice device;
    private boolean closing;

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    /** 装置を作り、全ての種類の物を作って 3 フレーム描き、閉じる（{@code each} なら物を 1 つずつ先に閉じる）。 */
    private void life(GlApi gl, boolean persistent, boolean each) {
        GlDevice d = device = new GlDevice(gl, persistent, 2);
        List<AutoCloseable> things = new ArrayList<>();
        GpuBuffer records = d.createBuffer(new BufferDesc(256, BufferUsage.RECORD));
        GpuBuffer vertices = d.createBuffer(new BufferDesc(64, BufferUsage.VERTEX), direct(64));
        GpuBuffer indices = d.createBuffer(new BufferDesc(64, BufferUsage.INDEX));
        GpuTexture color = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuTexture samples = d.createTexture(new TextureDesc(8, 8, TextureFormat.RGBA8, true, 4));
        GpuTexture depth = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
        GpuTexture depth2 = d.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
        GpuPipeline flat = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        GpuPipeline lists = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("rects"), BlendOp.PREMULTIPLIED));
        GpuPipeline mesh = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK, VertexLayout.SCENE3D));
        GpuPipeline glow = d.createPipeline(new PipelineDesc(ShaderPrograms.byId("tex"), BlendOp.ADDITIVE, CompareOp.ALWAYS, false, false, CullMode.NONE, VertexLayout.SCENE3D));
        GpuTexture small = d.createTexture(new TextureDesc(8, 8, TextureFormat.RGBA8, false, 1, FilterMode.LINEAR, 4)); // 縮小した段つき
        things.addAll(List.of(records, vertices, indices, color, samples, depth, depth2, flat, lists, mesh, glow, small));
        for (int i = 0; i < 3; i++) {
            records.markDirty(0, 16);
            vertices.markDirty(0, 16);
            GpuTexture fresh = d.createTexture(TextureDesc.rgba8(8, 8, true));
            GpuFrame f = d.beginFrame();
            try {
                GpuTexture image = d.createImage(TextureDesc.rgba8Linear(4, 4, false), direct(64)), shared = d.shareTexture(image); // 分け合う画像（BX-396）
                things.add(shared);
                image.close(); // 作った側が先に閉じる
                GpuPass p = f.beginPass(color, i == 1 ? depth2 : depth, LoadOp.CLEAR, 0xFF112233, 1f, null);
                try {
                    p.bind(mesh, bindings(mesh.desc().shader(), records, samples));
                    p.bindMesh(vertices, indices);
                    p.drawIndexedInstanced(3, 0, 1, 0, 0);
                    p.depthBias(-1f, -2f);
                    p.bind(glow, bindings(glow.desc().shader(), records, small));
                    p.drawIndexedInstanced(3, 0, 1, 0, 0);
                    p.bind(flat, bindings(flat.desc().shader(), records, shared));
                    p.drawInstanced(4, 1, 0);
                    p.bind(flat, bindings(flat.desc().shader(), records, fresh));
                    p.drawInstanced(4, 1, 0);
                    p.bind(lists, bindings(lists.desc().shader(), records, fresh));
                    p.drawInstanced(4, 1, 0);
                } finally {
                    p.end();
                }
                f.beginPass(samples, LoadOp.CLEAR, 0, new int[]{0, 0, 4, 4, 4, 4, 4, 4}).end();
                f.upload(fresh, 0, 0, 2, 2, direct(16));
                f.upload(small, 3, 0, 0, 1, 1, direct(4));
                f.copy(color, fresh, new int[]{0, 0, 4, 4});
                f.readback(fresh, new int[]{0, 0, 2, 2}, direct(16));
            } finally {
                f.end();
            }
            fresh.close();
        }
        closing = true;
        if (each) for (AutoCloseable t : things) close(t);
        d.close();
    }

    private static GpuBindings bindings(ShaderProgram sh, GpuBuffer records, GpuTexture texture) {
        GpuBuffer[] r = new GpuBuffer[sh.recordBuffers()];
        java.util.Arrays.fill(r, records);
        GpuTexture[] t = new GpuTexture[sh.samplers().size()];
        java.util.Arrays.fill(t, texture);
        return new GpuBindings(r, t, direct(Math.max(1, sh.uniformBytes())));
    }

    private static void close(AutoCloseable t) {
        try {
            t.close();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test void everyCallMayFailWhenTheDeviceClosesEverything() { failEveryCall(false, false); }

    @Test void everyCallMayFailWhenEachThingIsClosedFirst() { failEveryCall(false, true); }

    @Test void everyCallMayFailWithPersistentBuffers() { failEveryCall(true, false); }

    @Test void everyCallMayFailWithPersistentBuffersClosedFirst() { failEveryCall(true, true); }

    private void failEveryCall(boolean persistent, boolean each) {
        FaultyGl whole = new FaultyGl(persistent, true);
        life(whole.api, persistent, each);
        whole.assertNothingLeft("失敗なし");
        whole.assertHostState("失敗なし");
        assertTrue(whole.calls > 300, "呼び出しの数: " + whole.calls);

        List<String> wrong = new ArrayList<>();
        for (int at = 1; at <= whole.calls; at++) {
            FaultyGl gl = new FaultyGl(persistent, true);
            gl.failAt = at;
            device = null;
            closing = false;
            int n = at;
            FaultyGl.Injected injected = assertThrows(FaultyGl.Injected.class, () -> life(gl.api, persistent, each), () -> n + " 番目の失敗が届かない");
            String when = at + " 番目の失敗 " + injected.getMessage();
            try {
                gl.assertHostState(when);
                if (device == null) {
                    gl.assertNothingLeft(when);
                    continue;
                }
                if (!closing) device.beginFrame().end(); // 失敗の後も装置は使える
                gl.assertHostState(when + "（次のフレームの後）");
                device.close();
                device.close();
                gl.assertNothingLeft(when);
                gl.assertHostState(when + "（閉じた後）");
            } catch (AssertionError | RuntimeException e) {
                wrong.add(when + " → " + String.valueOf(e.getMessage()).replace('\n', ' '));
            }
        }
        assertEquals(0, wrong.size(), () -> wrong.size() + " 箇所: " + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))));
    }

    /** 文脈を分け合う 2 つの装置（BX-403）: 1 つ目の描く口と画像を 2 つ目も使い、1 つ目が先に閉じても 2 つ目は描ける。 */
    private static final class Pair {
        GlDevice first, second;

        void life(GlApi gl) {
            first = new GlDevice(gl, false, 2);
            second = new GlDevice(gl, false, 2);
            GpuPipeline made = first.createPipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED));
            GpuFrame f = first.beginFrame();
            GpuTexture image;
            try {
                image = first.createImage(TextureDesc.rgba8Linear(4, 4, false), direct(64));
            } finally {
                f.end();
            }
            GpuPipeline shared = second.sharePipeline(new PipelineDesc(ShaderPrograms.TEX, BlendOp.NONE), made);
            GpuTexture read = second.shareTexture(image);
            draw(first, made, image);
            draw(second, shared, read);
            first.close();
            draw(second, shared, read);
            shared.close();
            second.close();
        }

        private static void draw(GlDevice d, GpuPipeline p, GpuTexture image) {
            GpuTexture to = d.createTexture(TextureDesc.rgba8(8, 8, true));
            GpuFrame f = d.beginFrame();
            try {
                GpuPass pass = f.beginPass(to, LoadOp.CLEAR, 0, null);
                try {
                    pass.bind(p, bindings(ShaderPrograms.TEX, null, image));
                    pass.drawInstanced(4, 1, 0);
                } finally {
                    pass.end();
                }
            } finally {
                f.end();
            }
            to.close();
        }

        void close() {
            for (int i = 0; i < 2; i++) {
                if (first != null) first.close();
                if (second != null) second.close();
            }
        }
    }

    @Test
    void everyCallMayFailWhileTwoDevicesShareAShader() {
        FaultyGl whole = new FaultyGl(false, true);
        new Pair().life(whole.api);
        whole.assertNothingLeft("失敗なし");
        whole.assertHostState("失敗なし");
        List<String> wrong = new ArrayList<>();
        for (int at = 1; at <= whole.calls; at++) {
            FaultyGl gl = new FaultyGl(false, true);
            gl.failAt = at;
            Pair pair = new Pair();
            int n = at;
            FaultyGl.Injected injected = assertThrows(FaultyGl.Injected.class, () -> pair.life(gl.api), () -> n + " 番目の失敗が届かない");
            String when = at + " 番目の失敗 " + injected.getMessage();
            try {
                gl.assertHostState(when);
                pair.close();
                gl.assertNothingLeft(when);
                gl.assertHostState(when + "（閉じた後）");
            } catch (AssertionError | RuntimeException e) {
                wrong.add(when + " → " + String.valueOf(e.getMessage()).replace('\n', ' '));
            }
        }
        assertEquals(0, wrong.size(), () -> whole.calls + " 箇所のうち " + wrong.size() + " 箇所: " + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))));
    }

    /** 点検の再現（計画書 §1.2 の 12）: 閉じる途中で 1 つ失敗しても残りを消し、もう 1 度閉じても消し直さない。 */
    @Test
    void oneFailedDeleteDoesNotKeepTheRest() {
        FaultyGl gl = new FaultyGl(false, true);
        GlDevice d = new GlDevice(gl.api, false, 1);
        for (int i = 0; i < 3; i++) d.createBuffer(new BufferDesc(128, BufferUsage.VERTEX));
        gl.failAt = gl.calls + 1;
        assertThrows(FaultyGl.Injected.class, d::close);
        gl.assertNothingLeft("1 つ目の削除が失敗");
        d.close();
        gl.assertNothingLeft("もう 1 度閉じた後");
        gl.assertHostState("閉じた後");
    }

    /** 写しの元を結んだ後に写し先のフレームバッファを初めて作っても、写しの元の結び付けは変わらない（以前は両方を戻し、別の描画先から写した）。 */
    @Test
    void copyingIntoAFreshTextureReadsTheSource() {
        FaultyGl gl = new FaultyGl(false, true);
        List<Object> reads = new ArrayList<>();
        GlDevice d = new GlDevice(gl.api, false, 1);
        GpuTexture src = d.createTexture(TextureDesc.rgba8(8, 8, true)), dst = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuFrame f = d.beginFrame();
        f.copy(src, dst, new int[]{0, 0, 4, 4});
        reads.add(gl.state.get("framebuffer." + Gl.GL_READ_FRAMEBUFFER));
        f.copy(src, dst, new int[]{0, 0, 4, 4});
        reads.add(gl.state.get("framebuffer." + Gl.GL_READ_FRAMEBUFFER));
        f.end();
        assertEquals(reads.get(1), reads.get(0), "1 度目の写しの元");
        d.close();
        gl.assertNothingLeft("閉じた後");
    }
}
