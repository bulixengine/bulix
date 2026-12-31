package io.github.bulixengine.core.l1_base.primitives.gpu_buffers;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.ShaderSources;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

class GpuRecordBufferTest {

    /** 転送を数える偽デバイス。persistent=true なら永続マップを返す。 */
    static final class FakeDevice implements PersistentVramBuffer.Device {
        final boolean persistent;
        int subDataCalls;
        long subDataBytes;
        int lastOffset, lastLength;
        ByteBuffer mapped;

        FakeDevice(boolean persistent) { this.persistent = persistent; }

        @Override public ByteBuffer mapPersistent(long bytes) {
            if (!persistent) return null;
            mapped = ByteBuffer.allocateDirect((int) bytes);
            return mapped;
        }

        @Override public void subData(ByteBuffer src, int offset, int length) {
            subDataCalls++;
            subDataBytes += length;
            lastOffset = offset;
            lastLength = length;
        }
    }

    private static GpuRecords records(PersistentVramBuffer.Device d) {
        return new GpuRecords(256, 64, 256, 512, d);
    }

    // ---- PersistentVramBuffer -----------------------------------------------------------------

    @Test
    void fallbackFlushSendsOnlyTheDirtyRange() {
        FakeDevice dev = new FakeDevice(false);
        PersistentVramBuffer b = new PersistentVramBuffer(64, 100, dev);
        assertFalse(b.isPersistent());
        int a = b.allocate(), c = b.allocate(), d = b.allocate(), e = b.allocate();
        assertEquals(0, b.flush(), "何も書いていなければ転送なし");
        b.putInt(c, 0, 7);
        b.putInt(e, 8, 9);
        assertEquals(3 * 64, b.flush(), "slot 1..3 の連続範囲");
        assertEquals(64, dev.lastOffset);
        assertEquals(192, dev.lastLength);
        assertEquals(0, b.flush());
        b.putInt(c, 0, 7); // 同じ値
        assertFalse(b.isDirty(), "同じ値の書き込みは汚れにしない");
        b.putFloat(a, 4, 1.5f);
        assertEquals(64, b.flush());
        assertEquals(1.5f, b.getFloat(a, 4));
        assertEquals(2, dev.subDataCalls);
        assertTrue(d >= 0);
    }

    @Test
    void persistentMappingWritesStraightIntoGpuMemoryAndNeverUploads() {
        FakeDevice dev = new FakeDevice(true);
        PersistentVramBuffer b = new PersistentVramBuffer(64, 10, dev);
        assertTrue(b.isPersistent());
        int s = b.allocate();
        b.putInt(s, 12, 0xCAFE);
        assertEquals(0xCAFE, dev.mapped.order(java.nio.ByteOrder.nativeOrder()).getInt(s * 64 + 12), "GPU メモリへ直接書かれる");
        assertEquals(0, b.flush());
        assertEquals(0, dev.subDataCalls);
        assertEquals(0L, b.uploadedBytes());
        assertFalse(b.isDirty());
    }

    @Test
    void slotsAreReusedAndBoundsAreChecked() {
        PersistentVramBuffer b = new PersistentVramBuffer(32, 3, (PersistentVramBuffer.Device) null);
        int a = b.allocate(), c = b.allocate(), d = b.allocate();
        assertEquals(-1, b.allocate(), "容量いっぱい");
        b.putInt(c, 0, 5);
        b.free(c);
        assertEquals(0, b.getInt(c, 0), "解放で 0 クリア");
        assertEquals(c, b.allocate());
        assertEquals(3, b.liveCount());
        assertThrows(IndexOutOfBoundsException.class, () -> b.putInt(a, 32, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> b.putInt(99, 0, 1));
        assertTrue(d >= 0);
    }

    @Test
    void recordLayoutsRoundTripAndStayInsideTheirStride() {
        GpuRecords t = records(null);
        int tr = t.addTransform();
        assertEquals(1f, t.transforms.getFloat(tr, 0), "作ったスロットは恒等の姿勢");
        assertEquals(1f, t.transforms.getFloat(tr, 12));
        t.setTransformMatrix(tr, 2, 0.5f, -0.25f, 3, 10, 20);
        float[] m = new float[6];
        for (int i = 0; i < 6; i++) m[i] = t.transforms.getFloat(tr, 4 * i);
        assertArrayEquals(new float[]{2, 0.5f, -0.25f, 3, 10, 20}, m, "行列は a b c d e f の順で、分解し直さない");
        assertTrue(24 <= GpuRecords.TRANSFORM_STRIDE);

        int clip = t.clips.allocate();
        t.setClip(clip, 1, 0, 0, 1, 5, 6, 2f, 1, 2, 30, 40, new float[]{4, 8, 12, 16}, new float[]{1, 2, 3, 4});
        assertEquals(30f, t.clips.getFloat(clip, GpuRecords.C_RECT + 8));
        assertEquals(12f, t.clips.getHalf(clip, GpuRecords.C_RX + 4));
        assertEquals(4f, t.clips.getHalf(clip, GpuRecords.C_RY + 6));
        assertEquals(2f, t.clips.getFloat(clip, GpuRecords.C_SCALE));
        assertEquals(6f, t.clips.getFloat(clip, GpuRecords.C_INV_T + 4));

        int ef = t.addEffect(0.5f);
        assertEquals(0.5f, t.effects.getFloat(ef, 0));
        t.setEffect(ef, 0.25f);
        assertEquals(0.25f, t.effects.getFloat(ef, 0));

        int p = t.addPrimitive();
        assertEquals(GpuRecords.NONE, t.primitives.getInt(p, GpuRecords.P_TRANSFORM), "作った図形は変換も効果も持たない");
        assertEquals(GpuRecords.NONE, t.primitives.getInt(p, GpuRecords.P_EFFECT));
        t.setPrimitive(p, 9, tr, clip, ef, 1, 2, 3, 4, 0xFF112233, 0x80445566);
        t.setPrimitiveClips(p, 3, 7, 65535, 0, 1);
        assertEquals(3, t.primitives.getInt(p, GpuRecords.P_CLIP));
        assertEquals(65535, t.primitives.getShort(p, GpuRecords.P_CLIPS + 2));
        t.setPrimitiveRadiiXY(p, new float[]{1, 2, 3, 4}, new float[]{5, 6, 7, 8});
        t.setPrimitiveBorderWidths(p, 5, 6, 7, 8);
        t.setPrimitiveAtlas(p, 10, 20, 30, 40);
        assertEquals(0xFF112233, t.primitives.getInt(p, GpuRecords.P_COLOR));
        assertEquals(4f, t.primitives.getHalf(p, GpuRecords.P_RX + 6));
        assertEquals(8f, t.primitives.getHalf(p, GpuRecords.P_RY + 6));
        assertEquals(7f, t.primitives.getHalf(p, GpuRecords.P_WIDTHS + 4));
        assertEquals(40, t.primitives.getShort(p, GpuRecords.P_UV + 6));
        assertEquals(GpuRecords.PRIMITIVE_STRIDE, GpuRecords.P_CLIPS + 8, "プリミティブは 128 バイト（末尾の 8 B はクリップ ID）");
        assertEquals(GpuRecords.CLIP_STRIDE, GpuRecords.C_RY + 8);
    }

    /** 決定 BL: シェーダーは記録の行列と不透明度をそのまま読み、時刻・補間・スクロール・親の鎖を持たない。 */
    @Test
    void shaderReadsTheFlatRecordsWithoutTimeOrHierarchy() {
        String src = ShaderSources.RECORDS + ShaderSources.RECT_VERTEX + ShaderSources.RECT_FRAGMENT;
        for (String needle : new String[]{"recPose", "recOpacity"}) assertTrue(src.contains(needle), needle);
        for (String gone : new String[]{"uFrameTimeMs", "uScroll", "uCurves", "efEase", "efProgress", "efWorld", "uTrI", "uEfI"}) {
            assertFalse(src.contains(gone), "GPU に補間・スクロール・階層を戻さない: " + gone);
        }
    }

    @Test
    void steadyStatePoseStepAllocatesNothingAndWritesOnlyThatRecord() {
        GpuRecords warm = records(new FakeDevice(true));
        int s = warm.addTransform();
        for (int i = 0; i < 20_000; i++) { warm.flush(); warm.setTransformMatrix(s, 1, 0, 0, 1, 0, i); }
        var mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        long before = mx.getThreadAllocatedBytes(tid);
        for (int i = 0; i < 20_000; i++) { warm.flush(); warm.setTransformMatrix(s, 1, 0, 0, 1, 0, i); }
        long used = mx.getThreadAllocatedBytes(tid) - before;
        assertTrue(used < 8192, "定常状態の転送・姿勢の更新がヒープを確保している: " + used + " B");

        FakeDevice dev = new FakeDevice(false);
        GpuRecords t = records(dev);
        int a = t.addTransform(), b = t.addTransform();
        t.flush();
        for (int i = 1; i <= 100; i++) {
            t.setTransformMatrix(b, 1, 0, 0, 1, 0, i * 3f);
            assertEquals(GpuRecords.TRANSFORM_STRIDE, t.flush(), "動いた図形 1 つ = 変換の記録 1 つだけ");
        }
        assertEquals(1f, t.transforms.getFloat(a, 0), "動いていない記録は書き換えない");
        GpuRecords persistent = records(new FakeDevice(true));
        persistent.setTransformMatrix(persistent.addTransform(), 1, 0, 0, 1, 0, 9f);
        assertEquals(0, persistent.flush(), "永続マップなら転送そのものが無い");
    }
}
