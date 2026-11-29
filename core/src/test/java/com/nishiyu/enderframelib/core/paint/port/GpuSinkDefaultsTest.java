package com.nishiyu.enderframelib.core.paint.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.paint.RetainPlan;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import org.junit.jupiter.api.Test;

/**
 * {@link GpuSink} の既定は「受け取らない」: 図形の口だけを実装した画布は、層（グループ・スナップショット・スクロール層）を断り、
 * 描画器は CPU で描く。再生の口 {@code GpuReplaySink} を消した番人は {@code ArchitectureHealthTest}（M3b-4.28）。
 */
class GpuSinkDefaultsTest {

    @Test
    void portsDefaultToDecliningEverything() {
        GpuSink s = new GpuSink() {
            public boolean fillRoundRect(Matrix2D p, float a, float b, float c, float d, float[] rx, float[] ry, int argb, GpuClip[] g, float o) { return false; }
            public boolean strokeRoundBorder(Matrix2D p, float a, float b, float c, float d, float[] rx, float[] ry,
                    float e, float f, float g, float h, float[] irx, float[] iry, boolean ie, int[] cs, float[] w, GpuClip[] gc, float o) { return false; }
        };
        assertFalse(s.beginGroup(0.5f));
        assertNull(s.snapshotTarget());
        assertEquals(RetainPlan.NONE, s.planScrollLayer(null));
        assertTrue(s.endScrollLayer(null));
    }
}
