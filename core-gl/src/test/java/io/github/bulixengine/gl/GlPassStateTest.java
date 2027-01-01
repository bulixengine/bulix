package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms;
import io.github.bulixengine.spi.gpu.GpuBindings;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuPipeline;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.CompareOp;
import io.github.bulixengine.spi.gpu.description.CullMode;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.ShaderProgram;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * BX-213M: 描く命令ごとに GL へ出す呼び出しは、前の命令から変わった分だけ（{@link GlPassState}）。何が遅かったか: 命令ごとに状態を全て設定し直し、400 命令の
 * 場面の描画が 2.4 ms かかった。試験は GL の偽物（{@link FaultyGl}）で、呼び出しの数と、命令を出した時の状態を見る。
 */
class GlPassStateTest {
    private static final ShaderProgram SCENE = ShaderPrograms.byId("scene3d_lit");

    private final FaultyGl gl = new FaultyGl(true, true);
    private final GlDevice device = new GlDevice(gl.api, true, 2);
    private final GpuTexture color = device.createTexture(TextureDesc.rgba8(8, 8, true)), image = device.createTexture(TextureDesc.rgba8(1, 1, false));
    private final GpuTexture depth = device.createTexture(new TextureDesc(8, 8, TextureFormat.DEPTH24, true, 1));
    private final GpuBuffer records = device.createBuffer(new BufferDesc(256, BufferUsage.RECORD));
    private final GpuBuffer vertices = device.createBuffer(new BufferDesc(64, BufferUsage.VERTEX)), indices = device.createBuffer(new BufferDesc(64, BufferUsage.INDEX));
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(SCENE.uniformBytes()).order(ByteOrder.nativeOrder());

    private GpuPipeline pipeline(BlendOp blend, CompareOp compare, boolean depthWrite, boolean colorWrite, CullMode cull) {
        return device.createPipeline(new PipelineDesc(SCENE, blend, compare, depthWrite, colorWrite, cull, VertexLayout.SCENE3D));
    }

    private GpuBindings with(GpuTexture map) { return new GpuBindings(new GpuBuffer[] {records, records}, new GpuTexture[] {map, image, image}, uniforms); }

    private static void draw(GpuPass p, GpuPipeline look, GpuBindings bindings) {
        p.bind(look, bindings);
        p.drawIndexedInstanced(3, 0, 1, 0, 0);
    }

    /** 前に数えた所からの呼び出し。 */
    private Map<String, Integer> since(Map<String, Integer> before) {
        Map<String, Integer> out = new TreeMap<>(gl.counts);
        before.forEach((k, n) -> out.merge(k, -n, Integer::sum));
        out.values().removeIf(n -> n == 0);
        return out;
    }

    @Test
    void anotherDrawOnlySetsWhatChanged() {
        GpuPipeline opaque = pipeline(BlendOp.NONE, CompareOp.LESS_EQUAL, true, true, CullMode.BACK);
        GpuPipeline glow = pipeline(BlendOp.ADDITIVE, CompareOp.LESS_EQUAL, false, true, CullMode.BACK);
        GpuFrame f = device.beginFrame();
        GpuPass p = f.beginPass(color, depth, LoadOp.CLEAR, 0, 1f, null);
        p.bind(opaque, with(image));
        p.bindMesh(vertices, indices);
        draw(p, opaque, with(image));

        var now = new TreeMap<>(gl.counts);
        draw(p, opaque, with(image));
        assertEquals(Map.of("glDrawElementsInstanced", 1), since(now), "同じ物をもう 1 度");

        now = new TreeMap<>(gl.counts);
        uniforms.putInt(uniforms.capacity() - 4, 7);
        draw(p, opaque, with(image));
        assertEquals(Map.of("glDrawElementsInstanced", 1, "glBufferSubData", 1), since(now), "定数だけが違う");

        now = new TreeMap<>(gl.counts);
        p.drawIndexedInstanced(3, 0, 1, 0, 5);
        p.drawIndexedInstanced(3, 0, 1, 0, 5);
        assertEquals(Map.of("glDrawElementsInstanced", 2, "glVertexAttribI4i", 1), withoutQueries(since(now)), "実体の番号だけが違う");
        p.drawIndexedInstanced(3, 0, 1, 0, 0);

        now = new TreeMap<>(gl.counts);
        draw(p, glow, with(image));
        assertEquals(Map.of("glDrawElementsInstanced", 1, "glEnablei", 1, "glBlendFuncSeparatei", 1, "glDepthMask", 1), since(now), "重ね方だけが違う");

        now = new TreeMap<>(gl.counts);
        draw(p, glow, with(color));
        assertEquals(Map.of("glDrawElementsInstanced", 1, "glBindTexture", 1, "glActiveTexture", 2), withoutQueries(since(now)), "材質の画像だけが違う");
        p.end();
        f.end();
        gl.assertHostState("フレームの後");
        device.close();
        gl.assertNothingLeft("閉じた後");
    }

    /** パスの中で 2 つのシェーダーを行き来しても、定数を送り直さず、バッファも増やさない（BX-405C）。 */
    @Test
    void goingBackToAShaderKeepsItsConstants() {
        GpuPipeline lit = pipeline(BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK);
        GpuPipeline plain = device.createPipeline(new PipelineDesc(ShaderPrograms.byId("scene3d_plain"), BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK, VertexLayout.SCENE3D));
        GpuBindings one = new GpuBindings(new GpuBuffer[] {records, records}, new GpuTexture[] {image}, uniforms);
        GpuFrame f = device.beginFrame();
        GpuPass p = f.beginPass(color, depth, LoadOp.CLEAR, 0, 1f, null);
        p.bind(lit, with(image));
        p.bindMesh(vertices, indices);
        draw(p, lit, with(image));
        draw(p, plain, one);
        var now = new TreeMap<>(gl.counts);
        for (int i = 0; i < 50; i++) {
            draw(p, lit, with(image));
            draw(p, plain, one);
        }
        assertEquals(Map.of("glDrawElementsInstanced", 100, "glUseProgram", 100, "glBindBufferBase", 100), since(now));
        now = new TreeMap<>(gl.counts);
        uniforms.putInt(0, 7);
        draw(p, lit, with(image));
        assertEquals(1, since(now).get("glBufferSubData"), "変わった定数だけは送る");
        p.end();
        f.end();
        gl.assertHostState("フレームの後");
        device.close();
        gl.assertNothingLeft("閉じた後");
    }

    private static Map<String, Integer> withoutQueries(Map<String, Integer> calls) {
        calls.keySet().removeIf(k -> k.startsWith("glGet"));
        return calls;
    }

    /** どの順で描いても、命令を出す時の GL の状態は、そのパイプラインとずらしだけで決まる（前の命令・ホストの設定が残らない）。 */
    @Test
    void theStateOfADrawDoesNotDependOnTheDrawsBeforeIt() {
        GpuPipeline[] looks = {
                pipeline(BlendOp.NONE, CompareOp.LESS_EQUAL, true, true, CullMode.BACK), pipeline(BlendOp.MULTIPLY, CompareOp.ALWAYS, false, true, CullMode.NONE),
                pipeline(BlendOp.ADDITIVE, CompareOp.EQUAL, true, true, CullMode.BACK), pipeline(BlendOp.PREMULTIPLIED, null, false, true, CullMode.NONE),
                pipeline(BlendOp.NONE, CompareOp.GREATER, true, false, CullMode.NONE)};
        float[][] offsets = {{0, 0}, {-1, 2}, {0, 0}};
        Map<String, Object> alone = new TreeMap<>();
        for (int round = 0; round < 2; round++) {
            for (int a = 0; a < looks.length; a++) {
                for (int b = 0; b < looks.length; b++) {
                    for (int o = 0; o < offsets.length; o++) {
                        GpuFrame f = device.beginFrame();
                        GpuPass p = f.beginPass(color, depth, LoadOp.CLEAR, 0, 1f, null);
                        if (round == 1) {
                            p.depthBias(offsets[(o + 1) % 3][0], offsets[(o + 1) % 3][1]);
                            draw(p, looks[a], with(image));
                        }
                        p.depthBias(offsets[o][0], offsets[o][1]);
                        draw(p, looks[b], with(image));
                        String key = b + "/" + offsets[o][0];
                        Object was = alone.putIfAbsent(key, drawState());
                        if (was != null) assertEquals(was, drawState(), a + " の後の " + key);
                        p.end();
                        f.end();
                        gl.assertHostState("フレームの後");
                    }
                }
            }
        }
        device.close();
    }

    /** 描く結果を決める状態（切ってある機能の細かい設定は除く）。 */
    private Object drawState() {
        Map<String, Object> out = new TreeMap<>();
        for (int cap : new int[] {Gl.GL_BLEND, Gl.GL_DEPTH_TEST, Gl.GL_CULL_FACE, Gl.GL_POLYGON_OFFSET_FILL}) out.put("" + cap, gl.state.get("enabled." + cap));
        boolean tested = Boolean.TRUE.equals(out.get("" + Gl.GL_DEPTH_TEST));
        if (!tested) out.remove("" + Gl.GL_POLYGON_OFFSET_FILL); // 奥行きを見なければ、ずらしは効かない
        if (Boolean.TRUE.equals(out.get("" + Gl.GL_BLEND))) out.put("blend", gl.state.get("blendFunc"));
        if (tested) out.put("func", gl.state.get("depthFunc"));
        if (tested) out.put("write", gl.state.get("depthMask"));
        if (Boolean.TRUE.equals(out.get("" + Gl.GL_POLYGON_OFFSET_FILL))) out.put("offset", gl.state.get("polygonOffset"));
        out.put("color", gl.state.get("colorMask"));
        out.put("front", gl.state.get("frontFace")); // 裏の面も描くときも、シェーダーが読む
        out.put("program", gl.state.get("program"));
        return out;
    }

    /** 重ね方だけが違うパイプラインは、プログラムを分け合う。最後の 1 つが閉じると消す。 */
    @Test
    void pipelinesOfOneShaderShareTheProgram() {
        var now = new TreeMap<>(gl.counts);
        GpuPipeline a = pipeline(BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK), b = pipeline(BlendOp.ADDITIVE, CompareOp.LESS, false, true, CullMode.BACK);
        assertEquals(1, since(now).get("glCreateProgram"));
        GpuPipeline flat = device.createPipeline(new PipelineDesc(SCENE, BlendOp.NONE));
        assertEquals(2, since(now).get("glCreateProgram"), "頂点の並びが違えば別のプログラム");
        a.close();
        a.close();
        assertNull(since(now).get("glDeleteProgram"), "まだ b が使う");
        GpuFrame f = device.beginFrame();
        GpuPass p = f.beginPass(color, depth, LoadOp.CLEAR, 0, 1f, null);
        p.bind(b, with(image));
        p.end();
        f.end();
        b.close();
        assertEquals(1, since(now).get("glDeleteProgram"));
        pipeline(BlendOp.NONE, CompareOp.LESS, true, true, CullMode.BACK);
        assertEquals(3, since(now).get("glCreateProgram"), "消した後は作り直す");
        flat.close();
        device.close();
        gl.assertNothingLeft("閉じた後");
    }
}
