package io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;

import java.util.Arrays;

/**
 * 保つ層の簿記（{@code RetainedLayers}）が次の走査の根の段へ足す範囲（デバイス画素の矩形の列。BX-313F）: 段の区切りとタイルの併合が変わった所
 * （層が出入りした・並びか動く範囲が変わったフレームの、前と今の動く範囲と抜けた層の範囲）。動く範囲の外のタイルはどの段も持たず画面が絵を
 * 持つ（{@code RetainedSegments#dropStill}）ので、層の出入りと並びの変化はこの範囲だけを描き直す（以前は全面）。1 フレームの間だけ使う。
 * 保つ層が 0 へ抜けたフレームは、前の動く範囲と層の範囲を層を保たずに描く範囲へ渡す（{@link #addTo(SceneDamage.Rects, float)}。BX-313K）。
 * 多すぎれば全面の印（{@link #overflowed}）。スレッドセーフではない。
 */
public final class StageRanges {
    /** 足す矩形の数の上限（前と今の動く範囲と層の範囲。越えたら全面）。 */
    private static final int MAX = 4 * Layerization.MAX_LAYERS;

    private int[] r = new int[16];
    private int n;
    private boolean overflow;

    /** 矩形の列 {@code e}（4 語ずつ {@code count} 個）を足す。 */
    public void add(int[] e, int count) {
        if (overflow || count == 0) return;
        if (n / 4 + count > MAX) {
            overflow = true;
            return;
        }
        if (r.length < n + 4 * count) r = Arrays.copyOf(r, Math.max(r.length * 2, n + 4 * count));
        System.arraycopy(e, 0, r, n, 4 * count);
        n += 4 * count;
    }

    /** 足しきれなかった（全面で描き直す）。 */
    public boolean overflowed() { return overflow; }

    /** 何も足していない。 */
    boolean isEmpty() { return n == 0 && !overflow; }

    /** 足した範囲を根の段の範囲 {@code damage} と鋏 {@code scissors} へ入れる。 */
    public void addTo(DamageRegion damage, ScissorSet scissors) {
        for (int o = 0; o < n; o += 4) {
            damage.add(r[o], r[o + 1], r[o + 2], r[o + 3]);
            scissors.add(r[o], r[o + 1], r[o + 2], r[o + 3]);
        }
    }

    /**
     * 足した範囲を、層を保たずに描くフレームの描き直す範囲 {@code rects}（CSS px。画素の比 {@code dpr}）へ入れる（保つ層が 0 へ抜けたフレーム。
     * BX-313K）。足しきれなかったなら全面にする。
     */
    public void addTo(SceneDamage.Rects rects, float dpr) {
        if (overflow) {
            rects.setFull("layers-left");
            return;
        }
        for (int o = 0; o < n; o += 4) rects.add(r[o] / dpr, r[o + 1] / dpr, r[o + 2] / dpr, r[o + 3] / dpr);
    }

    /** 足した範囲が全て、封じた範囲 {@code damage}（タイルの境界の外接矩形）に入るか。 */
    public boolean coveredBy(DamageRegion damage) {
        if (overflow) return false;
        for (int o = 0; o < n; o += 4) if (!damage.covers(r[o], r[o + 1], r[o + 2], r[o + 3])) return false;
        return true;
    }

    public void clear() {
        n = 0;
        overflow = false;
    }
}
