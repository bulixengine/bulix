package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.core.l4_paint.scene_building.scene_query.PlacedLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;

import java.util.Arrays;

/**
 * 描き直す範囲（{@link SceneDamage}）の、祖先の変形とフィルターの広がりの鎖（外側が先。BX-313I で {@code SceneDamage} から分けた部品）。
 * 箱の座標の矩形を内側から外へ写して範囲に足す。回転・せん断は原点のまわりの外接円（向きの取り違えに依らない保守的な範囲）。
 * 1 回の比較の間だけ使い、積んだ数（{@link #n}）を覚えて戻す。スレッドセーフではない。
 */
final class DamageChain {
    private float[] e = new float[8 * 9];
    /** 積んだ数（呼び手が覚えて戻す）。 */
    int n;

    /** 箱の変形とフィルターの広がりを積む（自分の描画と子孫に掛かる）。 */
    void push(PlacedLayer box) {
        SceneLayer l = box.layer;
        if (l.transform() != null) pushTransform(box, l.transform());
        if (l.effects() != null && !l.effects().filters().isEmpty()) {
            float outset = l.effects().filterReach();
            if (outset > 0f) pushOutset(outset);
        }
    }

    private void pushTransform(PlacedLayer box, Transform2D t) {
        ensure();
        int b = n++ * 9;
        e[b] = 0f;
        e[b + 1] = box.x + box.layer.w * t.originX();
        e[b + 2] = box.y + box.layer.h * t.originY();
        e[b + 3] = t.tx(); e[b + 4] = t.ty(); e[b + 5] = t.sx(); e[b + 6] = t.sy();
        e[b + 7] = t.rotate(); e[b + 8] = t.skew();
    }

    private void pushOutset(float outset) {
        ensure();
        int b = n++ * 9;
        e[b] = 1f;
        e[b + 1] = outset;
    }

    private void ensure() { if ((n + 1) * 9 > e.length) e = Arrays.copyOf(e, e.length * 2); }

    /** 箱の座標の矩形を、鎖（内側から外へ）で写し、{@code pad} だけ広げて {@code out} へ足す。 */
    void add(SceneDamage.Rects out, float x0, float y0, float x1, float y1, float pad) {
        for (int k = n - 1; k >= 0; k--) {
            int b = k * 9;
            if (e[b] == 1f) {
                float o = e[b + 1];
                x0 -= o; y0 -= o; x1 += o; y1 += o;
                continue;
            }
            float ox = e[b + 1], oy = e[b + 2], tx = e[b + 3], ty = e[b + 4], sx = e[b + 5], sy = e[b + 6], rot = e[b + 7], skew = e[b + 8];
            if (rot == 0f && skew == 0f) {
                float ax = ox + tx + sx * (x0 - ox), bx = ox + tx + sx * (x1 - ox);
                float ay = oy + ty + sy * (y0 - oy), by = oy + ty + sy * (y1 - oy);
                x0 = Math.min(ax, bx); x1 = Math.max(ax, bx); y0 = Math.min(ay, by); y1 = Math.max(ay, by);
            } else {
                float r = 0f;
                for (int c = 0; c < 4; c++) {
                    float dx = sx * ((c & 1) == 0 ? x0 - ox : x1 - ox), dy = sy * ((c & 2) == 0 ? y0 - oy : y1 - oy);
                    r = Math.max(r, (float) Math.hypot(dx, dy));
                }
                r *= 1f + (float) Math.abs(Math.tan(Math.toRadians(skew)));
                x0 = ox + tx - r; x1 = ox + tx + r; y0 = oy + ty - r; y1 = oy + ty + r;
            }
        }
        out.add(x0 - pad, y0 - pad, x1 + pad, y1 + pad);
    }
}
