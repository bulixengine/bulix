package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Phase A: 画素を書く命令（{@link PixelOps}）と置き場（{@link OpPool}）を {@code SoftwareRenderBackend} から分離した後の等価性と復活防止。 */
class PixelOpsTest {

    private static final int W = 37, H = 29;

    private static Clip openClip() {
        return new Clip(List.of(), 0, 0, W, H, 0, 0, W, H);
    }

    @Test
    void paintOpWithoutFastRegionMatchesPerPixelReference() {
        Random r = new Random(7);
        for (int round = 0; round < 40; round++) {
            int[] px = new int[W * H], ref = new int[W * H];
            for (int i = 0; i < px.length; i++) ref[i] = px[i] = r.nextInt();
            int c = Pixmap_premul(r.nextInt() | 0x40000000);
            float opacity = 0.25f + r.nextFloat() * 0.75f;
            int x0 = r.nextInt(W - 2), y0 = r.nextInt(H - 2), x1 = x0 + 1 + r.nextInt(W - x0 - 1), y1 = y0 + 1 + r.nextInt(H - y0 - 1);
            Shader shader = (lx, ly) -> lx + ly > 20f ? c : 0;
            // 参照: 画素ごとに shader → 不透明度 → over（恒等姿勢では局所座標 = 画素の中心）
            for (int y = y0; y < y1; y++)
                for (int x = x0; x < x1; x++) {
                    int s = shader.shade(x + 0.5f, y + 0.5f);
                    if (s == 0) continue;
                    if (opacity < 1f) s = SoftShapes.scalePremul(s, opacity);
                    ref[y * W + x] = SoftShapes.over(s, ref[y * W + x]);
                }
            PixelOps.PaintOp op = new PixelOps.PaintOp();
            op.px = px; op.w = W; op.x0 = x0; op.y0 = y0; op.x1 = x1; op.y1 = y1;
            op.pose = Matrix2D.IDENTITY; op.inv = Matrix2D.IDENTITY; op.clip = openClip(); op.clipped = false;
            op.opacity = opacity; op.shader = shader; op.nq = 0; op.rowRing = false;
            op.run(x0, y0, x1, y1, new Scratch());
            assertArrayEquals(ref, px, "round " + round);
        }
    }

    /**
     * BX-401: 半端な位置・拡縮・左右で違う角の箱の塗りが、1 画素ずつ評価したのと同じ画素になる。縁の行は中心の左右で別の角の式になり、距離の末尾の
     * 桁の違いが色の 1 段になるのは 500 通りに 1 つほどなので、数を通す（1 点で行の全体を埋めると落ちる）。
     */
    @Test
    void fractionalBoxesWithUnequalCornersMatchThePixelByPixelReference() {
        Random r = new Random(911);
        int w = 330, h = 40;
        Scratch s = new Scratch();
        for (int round = 0; round < 4000; round++) {
            float scale = new float[]{1f, 1.25f, 2f}[round % 3], ty = -Math.round(400 * scale);
            float x0 = r.nextFloat() * 9, y0 = 400 + r.nextFloat() * 5, x1 = x0 + 60 + r.nextFloat() * 90, y1 = y0 + 6 + r.nextFloat() * 8;
            float[] q = {r.nextInt(3) == 0 ? 0 : r.nextFloat() * 5, r.nextFloat() * 5, r.nextFloat() * 5, r.nextFloat() * 5};
            int c = 0xFF000000 | r.nextInt(0x1000000);
            Shader shader = (lx, ly) -> SoftShapes.scalePremul(c, SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, q, q), scale));
            PixelOps.PaintOp op = new PixelOps.PaintOp();
            op.px = new int[w * h]; op.w = w; op.x1 = w; op.y1 = h;
            op.pose = new Matrix2D(scale, 0, 0, scale, 0, ty); op.inv = op.pose.invert(); op.clip = openClip(); op.opacity = 1f; op.shader = shader;
            int[] want = new int[w * h];
            for (int y = 0; y < h; y++) PixelOps.paintPixels(want, w, y, y + 0.5, 0, w, op.inv, op.clip, false, 1f, shader);
            op.regions(Ring.fill(x0, y0, x1, y1, q, q, scale, c), 1f, true);
            op.run(0, 0, w, h, s);
            assertArrayEquals(want, op.px, "round " + round);
        }
    }

    @Test
    void spanColorMatchesThePerPixelPath() {
        assertEquals(0, PixelOps.spanColor(0, 1f), "透明は塗らない");
        int premul = Pixmap_premul(0x80ff8040); // 勾配の表は事前乗算の色を返す（BX-302 ③）
        assertEquals(premul, PixelOps.spanColor(premul, 1f));
        assertEquals(SoftShapes.scalePremul(premul, 0.5f), PixelOps.spanColor(premul, 0.5f));
    }

    private static int Pixmap_premul(int argb) {
        return io.github.bulixengine.core.l1_base.raster.Pixmap.premultiply(argb);
    }

    @Test
    void poolReusesOpsAndDropsTheirReferences() {
        OpPool pool = new OpPool();
        PixelOps.PaintOp p = pool.acquirePaint();
        p.px = new int[4]; p.clip = openClip(); p.shader = (a, b) -> 1; p.pose = Matrix2D.IDENTITY; p.inv = Matrix2D.IDENTITY;
        pool.release(p);
        assertNull(p.px);
        assertNull(p.clip);
        assertNull(p.shader);
        assertNull(p.pose);
        assertNull(p.inv);
        assertEquals(1, pool.free());
        assertSame(p, pool.acquirePaint(), "解放した命令は次の取得で再利用する");
        assertEquals(0, pool.free());

        GradientOp g = pool.acquireGradient();
        g.px = new int[4]; g.clip = openClip(); g.inv = Matrix2D.IDENTITY; g.rx = new float[4]; g.ry = new float[4];
        pool.release(g);
        assertNull(g.clip); assertNull(g.inv); assertNull(g.rx); assertNull(g.ry); assertNull(g.px);
        assertSame(g, pool.acquireGradient());

        PixelOps.GlyphOp y = pool.acquireGlyph();
        y.px = new int[4]; y.lut = new int[256]; y.clip = openClip();
        pool.release(y);
        assertNull(y.lut); assertNull(y.clip); assertNull(y.px);
        assertSame(y, pool.acquireGlyph());
        assertNotSame(pool.acquirePaint(), pool.acquirePaint(), "置き場が空なら新しい命令");
    }
}
