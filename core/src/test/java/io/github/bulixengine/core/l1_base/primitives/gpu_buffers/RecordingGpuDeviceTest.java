package io.github.bulixengine.core.l1_base.primitives.gpu_buffers;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.spi.gpu.*;
import io.github.bulixengine.spi.gpu.description.*;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

/** GL を使わない {@link RecordingGpuDevice}。共通の振る舞い（{@link GpuDeviceContract}）と、命令の記録・呼び出し数の性質。 */
class RecordingGpuDeviceTest extends GpuDeviceContract {
    @Override
    protected GpuDevice open() {
        return new RecordingGpuDevice();
    }

    @Override
    protected boolean draws() { return false; }

    @Override
    protected GpuDevice peer(GpuDevice d) {
        return new RecordingGpuDevice().shareGroup(d.shareGroup());
    }

    /** 描画側が 1 フレームに RHI を呼ぶ形（レコードは直接バッファへ書き、パスは層ごと）。図形の数を変えても呼び出し数は同じ。 */
    private static int callsForOneFrame(int rows) {
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuBuffer records = d.createBuffer(new BufferDesc(64L * 4096, BufferUsage.RECORD));
        GpuTexture target = d.createTexture(TextureDesc.rgba8(800, 600, true));
        GpuPipeline rects = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("tex"), BlendOp.PREMULTIPLIED));
        d.clearLog();
        GpuFrame f = d.beginFrame();
        ByteBuffer w = records.map();
        for (int i = 0; i < rows; i++) w.putInt(i * 64, i); // 図形 1 つ = レコード 1 件の書き込み（RHI を呼ばない）
        GpuPass p = f.beginPass(target, LoadOp.CLEAR, 0xFFFFFFFF, null);
        p.bind(rects, new GpuBindings(new GpuBuffer[]{records}, new GpuTexture[]{target}, ByteBuffer.allocateDirect(32)));
        p.drawInstanced(6, rows, 0);
        p.end();
        f.end();
        return d.commandCount();
    }

    @Test
    void theNumberOfCallsDoesNotGrowWithTheNumberOfShapes() {
        assertEquals(callsForOneFrame(500), callsForOneFrame(2000));
        assertEquals(6, callsForOneFrame(2000), "BeginFrame・BeginPass・Bind・Draw・EndPass・EndFrame");
    }

    @Test
    void commandsAreRecordedInOrder() {
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
        GpuFrame f = d.beginFrame();
        f.beginPass(t, LoadOp.CLEAR, 0xFF000000, new int[]{1, 1, 2, 2}).end();
        f.readback(t, new int[]{0, 0, 1, 1}, ByteBuffer.allocateDirect(4));
        f.end();
        var c = d.commands();
        assertInstanceOf(RecordingGpuDevice.Command.CreateTexture.class, c.get(0));
        assertInstanceOf(RecordingGpuDevice.Command.BeginFrame.class, c.get(1));
        assertInstanceOf(RecordingGpuDevice.Command.BeginPass.class, c.get(2));
        assertArrayEquals(new int[]{1, 1, 2, 2}, ((RecordingGpuDevice.Command.BeginPass) c.get(2)).scissor());
        assertInstanceOf(RecordingGpuDevice.Command.EndPass.class, c.get(3));
        assertInstanceOf(RecordingGpuDevice.Command.Readback.class, c.get(4));
        assertInstanceOf(RecordingGpuDevice.Command.EndFrame.class, c.get(5));
        assertEquals(1, d.framesBegun());
    }

    @Test
    void drawingRequiresABoundPipeline() {
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuTexture t = d.createTexture(TextureDesc.rgba8(4, 4, true));
        GpuFrame f = d.beginFrame();
        GpuPass p = f.beginPass(t, LoadOp.LOAD, 0, null);
        assertThrows(IllegalStateException.class, () -> p.drawInstanced(3, 1, 0));
        p.end();
        assertThrows(IllegalStateException.class, p::end, "パスは 2 度終えられない");
        f.end();
    }

    @Test
    void bufferWritesAreVisibleThroughMap() {
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuBuffer b = d.createBuffer(new BufferDesc(256, BufferUsage.RECORD));
        b.map().putInt(8, 0x1234);
        assertEquals(0x1234, b.map().getInt(8));
        assertEquals(256, b.size());
    }

    /** 重ね方と奥行きの設定（BX-213M）は値で比べられ、奥行きのずらしは命令として記録する。 */
    @Test
    void drawSettingsAreValuesAndTheDepthBiasIsACommand() {
        var shader = io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("scene3d_lit");
        PipelineDesc glow = new PipelineDesc(shader, BlendOp.ADDITIVE, CompareOp.LESS_EQUAL, false, true, CullMode.BACK, VertexLayout.SCENE3D);
        assertEquals(glow, new PipelineDesc(shader, BlendOp.ADDITIVE, CompareOp.LESS_EQUAL, false, true, CullMode.BACK, VertexLayout.SCENE3D));
        assertNotEquals(glow, new PipelineDesc(shader, BlendOp.ADDITIVE, CompareOp.EQUAL, false, true, CullMode.BACK, VertexLayout.SCENE3D));
        PipelineDesc flat = new PipelineDesc(shader, BlendOp.PREMULTIPLIED);
        assertNull(flat.depthCompare(), "奥行きを見ない");
        assertTrue(flat.colorWrite() && !flat.depthWrite());
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(d.createTexture(TextureDesc.rgba8(8, 8, true)), LoadOp.LOAD, 0, null);
        pass.depthBias(-1f, -2f);
        pass.end();
        assertThrows(IllegalStateException.class, () -> pass.depthBias(0f, 0f), "終えたパス");
        f.end();
        assertTrue(d.commands().contains(new RecordingGpuDevice.Command.DepthBias(-1f, -2f)));
    }

    @Test
    void theRectProgramNeedsFiveRecordBuffersAndNineTextures() {
        RecordingGpuDevice d = new RecordingGpuDevice();
        GpuTexture t = d.createTexture(TextureDesc.rgba8(8, 8, true));
        GpuPipeline p = d.createPipeline(new PipelineDesc(io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.byId("rects"), BlendOp.PREMULTIPLIED));
        GpuBuffer[] five = new GpuBuffer[5];
        for (int i = 0; i < 5; i++) five[i] = d.createBuffer(new BufferDesc(256, BufferUsage.RECORD));
        GpuTexture[] nine = new GpuTexture[1 + io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderPrograms.RECT_IMAGES];
        java.util.Arrays.fill(nine, t);
        ByteBuffer u = ByteBuffer.allocateDirect(16);
        GpuFrame f = d.beginFrame();
        GpuPass pass = f.beginPass(t, LoadOp.LOAD, 0, null);
        assertThrows(IllegalArgumentException.class, () -> pass.bind(p, new GpuBindings(java.util.Arrays.copyOf(five, 4), nine, u)), "4 本では足りない（図形・描画順・変換・効果・クリップの 5 本。決定 BL）");
        assertThrows(IllegalArgumentException.class, () -> pass.bind(p, new GpuBindings(five, java.util.Arrays.copyOf(nine, 8), u)), "アトラスと画像の 9 枚");
        pass.bind(p, new GpuBindings(five, nine, u));
        pass.drawInstanced(4, 1000, 0);
        pass.end();
        f.end();
        assertEquals(1, d.count(RecordingGpuDevice.Command.Draw.class));
    }
}
