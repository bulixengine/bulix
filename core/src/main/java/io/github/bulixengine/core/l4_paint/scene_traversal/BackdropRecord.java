package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import java.util.Arrays;
import java.util.List;

/**
 * 走査器（{@link SceneWalker}）が描いた {@code backdrop-filter} の要素の、背景を読む範囲の記録と、描き直す範囲の広げ（BX-305。計画書 §3.5d）。
 *
 * <p>背景のフィルターは、貼る形の外接矩形をフィルターの届く幅だけ広げた範囲（読む範囲）の、描く順で前の絵を読む。差分のフレームでは、読む範囲の
 * どこかが描き直す範囲に掛かれば、読む範囲をまるごと描き直す範囲に足す（範囲の外の画素は前のフレームの絵で、要素より上の中身も含むので読めない。
 * 足した範囲が別の要素の読む範囲に掛かれば、それも足す）。保つ層の描画器は、前のフレームに保った層の動く範囲（{@link Painter#movingBounds}）も
 * 掛かる所として渡す（保つ層の動きは根の描き直す範囲に入らないが、背景を変える）。以前は {@code backdrop-filter} のあるシーンで補間が動けば
 * 根を全面にしていた。シーンが変わったフレームも全面にしない（BX-313I）: 変わった効果の新旧の読む範囲はシーンの違いが足し、ここはそれに掛かる
 * 変わらない効果へ広げる（描く順を問わない保守的な広げ。効果より上に描く変化でも読む範囲を描き直す）。</p>
 *
 * <p>記録は箱（{@link Group#box}。作者の {@code id} は重なるので使わない）ごとに 1 つ（CSS px）。全面の走査は記録を作り直し、差分の走査はたどった要素の記録だけを書き換えて、たどった範囲の外の記録を持ち越す
 * （たどらなかった要素は前と同じ所にある: 動いた・出入りした・効果の変わった要素は、シーンの違い〈{@link SceneDamage}〉が新旧の読む範囲を
 * 範囲に入れるので、この走査がたどる。BX-313I）。スレッドセーフではない。</p>
 */
final class BackdropRecord {
    private int[] ids = new int[4], nextIds = new int[4];
    private float[] boxes = new float[16], nextBoxes = new float[16];
    private int n, nextN;
    private boolean replace;
    private boolean[] taken = new boolean[4];
    private Group last;
    private final float[] scratch = new float[4], cover = new float[4];

    /**
     * 描き直す範囲 {@code damage}（CSS px）に、掛かる要素の読む範囲を足す。{@code moving}（CSS px の矩形を 4 語ずつ。null 可）は、範囲のほかに
     * 掛かる所として見る矩形。{@code tile} が正なら、描画器は範囲の外接矩形をその格子へ広げた所を塗り直す（{@link Painter#damageTile}）ので、
     * 掛かるかはその所で決める。全面なら何もしない。
     */
    void expand(SceneDamage.Rects damage, float[] moving, float tile) {
        if (damage == null || damage.full() || n == 0) return;
        if (taken.length < n) taken = new boolean[n];
        Arrays.fill(taken, 0, n, false);
        boolean grew = true;
        while (grew) {
            grew = false;
            boolean boxed = tile > 0f && box(damage, tile);
            for (int k = 0; k < n; k++) {
                if (taken[k] || !((boxed ? overlaps(cover[0], cover[1], cover[2], cover[3], k) : hits(damage, k)) || hits(moving, k))) continue;
                damage.add(boxes[4 * k], boxes[4 * k + 1], boxes[4 * k + 2], boxes[4 * k + 3]);
                taken[k] = true;
                grew = true;
            }
        }
    }

    /** 走査を始める（{@code everything}: 全面の走査。記録を作り直す）。 */
    void begin(boolean everything) {
        replace = everything;
        nextN = 0;
        last = null;
    }

    /** 描いた項目のグループの鎖 {@code groups}（根の座標。{@code frame} は CSS px → デバイス画素）のうち、背景のフィルターを持つものを記録する。 */
    void note(List<Group> groups, Matrix2D frame) {
        for (int gi = 0, gn = groups.size(); gi < gn; gi++) {
            Group g = groups.get(gi);
            LayerSpec s = g.spec();
            if (s == null || !s.hasBackdrop() || g == last) continue;
            last = g;
            if (indexOf(nextIds, nextN, g.box()) >= 0) continue;
            float[] b = s.backdropShape().bounds();
            OutsideSceneRecord.rect(b[0], b[1], b[2], b[3], g.pose(), frame, scratch);
            double[] m = g.map();
            double k = m != null ? Math.max(Math.hypot(m[0], m[1]), Math.hypot(m[2], m[3])) : 1.0;
            double unit = Math.max(Math.abs(frame.a()), Math.abs(frame.d()));
            float r = (float) (LayerEffects.backdropReachOf(s.backdrop()) * k / (unit > 0.0 ? unit : 1.0)) + LayerEffects.BACKDROP_READ_PAD;
            add(g.box(), scratch[0] - r, scratch[1] - r, scratch[2] + r, scratch[3] + r);
        }
    }

    /**
     * 走査を終える: 全面の走査なら記録を入れ替え、差分ならたどらなかった要素の記録を持ち越す。{@code repaint}（走査がたどった範囲。CSS px の矩形を
     * 4 語ずつ。{@link Painter#repaintBounds}）に掛かる記録は持ち越さない: 掛かる記録は {@link #expand} が読む範囲ごと範囲に入れたので、要素が
     * 今もそこで背景を読むならこの走査が記録し直した（BX-313I: シーンが変わる差分のフレームで、消えた・層へ移った要素の記録を持ち続けない）。
     */
    void commit(float[] repaint) {
        if (!replace) {
            for (int k = 0; k < n; k++) {
                if (indexOf(nextIds, nextN, ids[k]) >= 0 || hits(repaint, k)) continue;
                add(ids[k], boxes[4 * k], boxes[4 * k + 1], boxes[4 * k + 2], boxes[4 * k + 3]);
            }
        }
        int[] t = ids;
        ids = nextIds;
        nextIds = t;
        float[] f = boxes;
        boxes = nextBoxes;
        nextBoxes = f;
        n = nextN;
        nextN = 0;
        last = null;
    }

    /** 記録を全部捨てる（描く項目の無いフレーム）。 */
    void clear() {
        n = 0;
        nextN = 0;
        last = null;
    }

    /** 記録の数（試験）。 */
    int size() { return n; }

    private void add(int id, float x0, float y0, float x1, float y1) {
        if (nextN == nextIds.length) {
            nextIds = Arrays.copyOf(nextIds, nextN * 2);
            nextBoxes = Arrays.copyOf(nextBoxes, nextN * 8);
        }
        nextIds[nextN] = id;
        nextBoxes[4 * nextN] = x0;
        nextBoxes[4 * nextN + 1] = y0;
        nextBoxes[4 * nextN + 2] = x1;
        nextBoxes[4 * nextN + 3] = y1;
        nextN++;
    }

    private static int indexOf(int[] ids, int n, int id) {
        for (int k = 0; k < n; k++) if (ids[k] == id) return k;
        return -1;
    }

    /** 範囲の矩形の外接矩形を、縁の 1 px を足して格子 {@code tile} へ外へ広げた所（{@link #cover}）。範囲が空なら偽。 */
    private boolean box(SceneDamage.Rects d, float tile) {
        int m = d.size();
        if (m == 0) return false;
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int i = 0; i < m; i++) {
            x0 = Math.min(x0, d.x0(i));
            y0 = Math.min(y0, d.y0(i));
            x1 = Math.max(x1, d.x1(i));
            y1 = Math.max(y1, d.y1(i));
        }
        cover[0] = (float) Math.floor((x0 - 1f) / tile) * tile;
        cover[1] = (float) Math.floor((y0 - 1f) / tile) * tile;
        cover[2] = (float) Math.ceil((x1 + 1f) / tile) * tile;
        cover[3] = (float) Math.ceil((y1 + 1f) / tile) * tile;
        return true;
    }

    private boolean hits(SceneDamage.Rects d, int k) {
        for (int i = 0, m = d.size(); i < m; i++) if (overlaps(d.x0(i), d.y0(i), d.x1(i), d.y1(i), k)) return true;
        return false;
    }

    private boolean hits(float[] r, int k) {
        if (r == null) return false;
        for (int i = 0; i + 3 < r.length; i += 4) if (overlaps(r[i], r[i + 1], r[i + 2], r[i + 3], k)) return true;
        return false;
    }

    private boolean overlaps(float x0, float y0, float x1, float y1, int k) {
        return x0 < boxes[4 * k + 2] && boxes[4 * k] < x1 && y0 < boxes[4 * k + 3] && boxes[4 * k + 1] < y1;
    }
}
