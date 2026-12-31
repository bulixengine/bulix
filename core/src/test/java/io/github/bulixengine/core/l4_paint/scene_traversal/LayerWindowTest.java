package io.github.bulixengine.core.l4_paint.scene_traversal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 保つ層の窓（BX-301 ②。{@link WalkPoses#window}）: 画面を層の画素へ逆に写した範囲を余白とフィルターの届く距離だけ広げ、格子へそろえた値。
 * 少し動いても同じ窓（描き直さない）、格子をまたげば窓が動く、逆に写せない姿勢と画面の大きさが無いときは包含矩形の全部、画面に掛からない層は
 * 1 画素。
 */
class LayerWindowTest {
    private static final int FULL_W = 3000, FULL_H = 900;

    private static WalkPoses poses(double viewW, double viewH) {
        WalkPoses p = new WalkPoses();
        p.begin(Matrix2D.IDENTITY, 0L, null, null, null, viewW, viewH);
        return p;
    }

    /** 層の画素が錨の局所と同じ（倍率 1）で、錨を画面の {@code x} に置いた層の窓。 */
    private static int[] at(WalkPoses p, double x, double reach) {
        return p.window(Matrix2D.IDENTITY, Matrix2D.translate(x, 0), FULL_W, FULL_H, reach, null);
    }

    @Test
    void smallMovesKeepTheWindowAndCrossingTheGridMovesIt() {
        WalkPoses p = poses(400, 300);
        int[] w0 = at(p, -1000, 0);
        assertEquals(0, w0[0] % WalkPoses.WINDOW_GRID, "格子にそろえる: " + Arrays.toString(w0));
        assertTrue(w0[0] <= 1000 - WalkPoses.WINDOW_MARGIN && w0[2] >= 1400 + WalkPoses.WINDOW_MARGIN, "見える範囲と余白を含む: " + Arrays.toString(w0));
        assertTrue(w0[2] - w0[0] < FULL_W / 2, "画面に見える範囲だけ: " + Arrays.toString(w0));
        assertArrayEquals(w0, at(p, -1003, 0), "少し動いても同じ窓");
        assertArrayEquals(w0, at(p, -1030, 0), "格子をまたぐまで同じ窓");
        int[] far = at(p, -1300, 0);
        assertTrue(far[0] > w0[0], "格子をまたげば窓が動く: " + Arrays.toString(w0) + " → " + Arrays.toString(far));
        int[] blurred = at(p, -1000, 300);
        assertTrue(blurred[0] <= 1000 - 300 - WalkPoses.WINDOW_MARGIN && blurred[2] >= 1400 + 300 + WalkPoses.WINDOW_MARGIN,
                "フィルターの届く距離も含む: " + Arrays.toString(blurred));
    }

    @Test
    void degenerateCasesFallBack() {
        assertArrayEquals(new int[]{0, 0, FULL_W, FULL_H}, at(poses(0, 0), -1000, 0), "画面の大きさが無ければ包含矩形の全部");
        int[] flat = poses(400, 300).window(Matrix2D.IDENTITY, Matrix2D.scale(0, 1), FULL_W, FULL_H, 0, null);
        assertArrayEquals(new int[]{0, 0, FULL_W, FULL_H}, flat, "逆に写せない姿勢は包含矩形の全部");
        int[] off = at(poses(400, 300), 5000, 0);
        assertEquals(1, (off[2] - off[0]) * (off[3] - off[1]), "画面に掛からない層は 1 画素: " + Arrays.toString(off));
    }
}
