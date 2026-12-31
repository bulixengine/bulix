package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Group;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.LayerDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import java.util.Arrays;
import java.util.List;

/**
 * 走査器（{@link SceneWalker}）が前の走査で描いた、シーンの違いに現れない理由で絵が変わりうる項目の記録（BX-206A。計画書 §3.4）:
 * 補間の状態を持つ項目（補間が走った・キーフレームを持つ）と外の事情で描く項目（画像・動画・キャンバス・3D）の、範囲（CSS px）と補間の状態。
 * 描く前の判定（{@link SceneWalker#changesOutsideScene}）と、描き直す範囲に足す補間・外の事情の分は、列を先にたどらずにこれを読む
 * （以前は描く前に列の全部の項目の補間の状態を引いていた）。
 *
 * <p>前の走査の範囲を今のフレームに使ってよいのは、項目の範囲を変える変化が、どれもシーンの違い（層の移動・スクロール。{@link SceneDamage}）・
 * 動く項目の今の範囲（{@link MotionDamage}。BX-275）・全面（利用者の平行移動・描かない節の変化）のどれかで描き直す範囲に入るから。動く項目
 * （自分か祖先の錨の補間が動いている）は、前に描いた範囲をここから、今の範囲を描く前の走査から足す（変形・不透明度の補間でも全面にしない）。</p>
 *
 * <p>前の走査の記録（読む）と今の走査の記録（書く）の 2 つを入れ替えて使う。覚えて描くのを省くものではなく、前のフレームの重ね描きの範囲と同じ
 * 比べる相手。スレッドセーフではない。</p>
 */
final class OutsideSceneRecord {
    /** 記録の 1 本（項目ごとに補間の状態・外の事情の印・範囲の有無と範囲）。 */
    private static final class Rec {
        /** 項目の補間が止まる時刻（この時刻より前は動いている。補間の無い項目は {@link #NONE}）。 */
        double[] until = new double[16];
        /** 動く項目を動かしていた補間が止まる時刻（{@link MotionDamage#cause}。動かない項目は {@link #NONE}）。 */
        double[] causes = new double[16];
        boolean[] external = new boolean[16];
        boolean[] hasBox = new boolean[16];
        /** 項目の属する保つ層（根の段は -1。範囲はその層の画素の座標。BX-299）。 */
        int[] surfaces = new int[16];
        float[] box = new float[64];
        int n;

        void clear() {
            n = 0;
        }

        void add(double st, boolean ext, double cause, int surface, boolean withBox, float x0, float y0, float x1, float y1) {
            if (n == until.length) {
                int cap = n * 2;
                until = Arrays.copyOf(until, cap);
                causes = Arrays.copyOf(causes, cap);
                external = Arrays.copyOf(external, cap);
                hasBox = Arrays.copyOf(hasBox, cap);
                surfaces = Arrays.copyOf(surfaces, cap);
                box = Arrays.copyOf(box, cap * 4);
            }
            until[n] = st;
            causes[n] = cause;
            external[n] = ext;
            hasBox[n] = withBox;
            surfaces[n] = surface;
            box[n * 4] = x0;
            box[n * 4 + 1] = y0;
            box[n * 4 + 2] = x1;
            box[n * 4 + 3] = y1;
            n++;
        }
    }

    /** 補間の無い・動かす補間の無い印。 */
    static final double NONE = Double.NEGATIVE_INFINITY;

    private Rec prev = new Rec(), cur = new Rec();

    /** 止まる時刻 {@code until} の補間が、時刻 {@code now} か前の時刻 {@code prevNow}（無ければ NaN）に動いているか。 */
    private static boolean activeAt(double until, double now, double prevNow) {
        return now < until || prevNow < until;
    }

    /** 今の走査の記録を始める（前の走査の記録は {@link #commit} まで読める）。 */
    void begin() { cur.clear(); }

    /**
     * 描いた項目を記録する。{@code until} は項目の補間が止まる時刻（補間の無い項目は {@link #NONE}）。{@code cause} は動く項目を動かしている
     * 補間が止まる時刻（自分か祖先の錨の補間。{@link MotionDamage#cause}。動かない項目は {@link #NONE}）。{@code surface} は項目の属する保つ層
     * （根の段は -1）。範囲は根の段なら CSS px、保つ層ならその層の画素の座標（節の錨は範囲を持たない）。
     */
    void add(double until, boolean external, double cause, int surface, boolean hasBox, float x0, float y0, float x1, float y1) {
        cur.add(until, external, cause, surface, hasBox, x0, y0, x1, y1);
    }

    /** 今の走査の記録を、次のフレームが読む記録にする。 */
    void commit() {
        Rec t = prev;
        prev = cur;
        cur = t;
        cur.clear();
    }

    /** 記録を全部捨てる（描く項目が無いフレーム）。 */
    void clear() {
        prev.clear();
        cur.clear();
    }

    /** 前の走査で描いた項目に、外の事情で描くものか、時刻 {@code now} か前の時刻 {@code prevNow}（無ければ NaN）に補間が動いているものがあるか。 */
    boolean changes(double now, double prevNow) {
        Rec r = prev;
        for (int k = 0; k < r.n; k++) {
            if (r.external[k]) return true;
            if (activeAt(r.until[k], now, prevNow)) return true;
        }
        return false;
    }

    /**
     * 前の走査で描いた項目のうち、動く項目（自分か祖先の錨の補間が動いていた）・時刻 {@code prevNow} か {@code now} に補間が動いている項目・外の事情で
     * 描く項目の、前に描いた範囲を {@code damage} へ足す。変形・不透明度の補間でも全面にしない（BX-275。今の姿勢の範囲は描く前に
     * {@link MotionDamage} が足す。以前は子孫の位置と層が変わるので全面にしていた）。動く項目を動かしていた補間が今は止まっていても（前のフレームの
     * 後に終わった）全面にしない: 止まった後の姿勢の範囲は、描く前の走査が記録を書いた走査の時刻に動いていた節をたどって足す（BX-313K。以前は
     * 終わった後の位置を求めずに全面にし、スクロールの中身の層の中のホバーの補間が終わるたびに層の全部を描き直した）。保つ層の中の項目は、その層の範囲（{@code layers}）へ足す
     * （BX-299）。層割りの形が前の走査と違えば、層の中の項目の記録は振り分けない（残る層は全面で、抜けた層の範囲は描画側が根の段で描き直す。
     * BX-313F。以前は層の位置が無い記録で根を全面にした）。
     */
    void addDamage(SceneDamage.Rects damage, LayerDamage layers, double now, double prevNow) {
        Rec r = prev;
        boolean rootOnly = layers.size() == 0; // 保つ層があれば、根が全面でも層の範囲は振り分け続ける
        for (int k = 0; k < r.n && !(rootOnly && damage.full()); k++) {
            int s = r.surfaces[k];
            if (s >= 0 && layers.renewed()) continue; // 鍵の列が同じなら層の位置も同じ
            SceneDamage.Rects to = s < 0 ? damage : layers.of(s);
            if (to.full()) continue;
            double cause = r.causes[k];
            if (!r.hasBox[k]) continue;
            boolean active = activeAt(r.until[k], now, prevNow);
            if (cause != NONE || r.external[k] || active) to.add(r.box[k * 4], r.box[k * 4 + 1], r.box[k * 4 + 2], r.box[k * 4 + 3]);
        }
    }

    /**
     * 項目 {@code el} の箱（影・文字の余白つき）を姿勢 {@code pose} で写し、フレームの変換 {@code frame}（CSS px → デバイス画素）を戻した
     * CSS px の外接矩形を {@code out}（minX・minY・maxX・maxY）に入れて返す。
     */
    static float[] bounds(PaintItem el, Matrix2D pose, Matrix2D frame, float[] out) {
        float pad = SceneDamage.padOf(el);
        return rect(el.x() - pad, el.y() - pad, el.x() + el.width() + pad, el.y() + el.height() + pad, pose, frame, out);
    }

    /** 局所の矩形 {@code [x0, x1] × [y0, y1]} を姿勢 {@code pose} で写し、フレームの変換 {@code frame} を戻した外接矩形（{@link #bounds} と同じ規則）。 */
    static float[] rect(double x0, double y0, double x1, double y1, Matrix2D pose, Matrix2D frame, float[] out) {
        double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = Double.NEGATIVE_INFINITY, maxY = maxX;
        for (int c = 0; c < 4; c++) {
            double px = (c & 1) == 0 ? x0 : x1, py = (c & 2) == 0 ? y0 : y1;
            double dx = pose.a() * px + pose.c() * py + pose.e(), dy = pose.b() * px + pose.d() * py + pose.f();
            minX = Math.min(minX, dx); maxX = Math.max(maxX, dx); minY = Math.min(minY, dy); maxY = Math.max(maxY, dy);
        }
        double sx = frame.a() != 0.0 ? frame.a() : 1.0, sy = frame.d() != 0.0 ? frame.d() : 1.0;
        out[0] = (float) ((minX - frame.e()) / sx);
        out[1] = (float) ((minY - frame.f()) / sy);
        out[2] = (float) ((maxX - frame.e()) / sx);
        out[3] = (float) ((maxY - frame.f()) / sy);
        return out;
    }

    /**
     * {@link #bounds} を、項目の属するグループの鎖 {@code groups} のフィルターが画素を広げる幅だけ広げる（BX-303: フィルターのあるグループの中で
     * 動く項目は、根の全面でなく、ぼかし・影が届く所までを描き直す。以前は全面にしていた）。幅はグループの姿勢の拡大率で写し、フレームの変換
     * {@code frame} を戻す。入れ子のフィルターの幅は足し合わせる（保守的な範囲）。
     */
    static float[] bounds(PaintItem el, Matrix2D pose, Matrix2D frame, List<Group> groups, float[] out) {
        return spread(bounds(el, pose, frame, out), frame, groups);
    }

    /** 背景のフィルターを持つ錨（指定 {@code spec}・姿勢 {@code r}）が背景を貼る形の範囲（{@link #bounds} と同じ規則。BX-399C）。 */
    static float[] backdropBounds(LayerSpec spec, Resolved r, Matrix2D frame, float[] out) {
        float[] b = spec.backdropShape().bounds();
        return spread(rect(b[0], b[1], b[2], b[3], r.pose(), frame, out), frame, r.groups());
    }

    /** 外接矩形 {@code out} を、グループの鎖 {@code groups} のフィルターが画素を広げる幅だけ広げる（{@link #bounds} の後半。BX-303）。 */
    static float[] spread(float[] out, Matrix2D frame, List<Group> groups) {
        double reach = 0.0;
        for (int i = 0, n = groups.size(); i < n; i++) {
            Group g = groups.get(i);
            LayerSpec s = g.spec();
            if (s == null || s.filters().isEmpty()) continue;
            double[] m = g.map();
            double k = m != null ? Math.max(Math.hypot(m[0], m[1]), Math.hypot(m[2], m[3])) : 1.0;
            reach += LayerEffects.reachOf(s.filters()) * k;
        }
        if (reach > 0.0) {
            double unit = Math.max(Math.abs(frame.a()), Math.abs(frame.d()));
            float r = (float) (reach / (unit > 0.0 ? unit : 1.0)) + 1f;
            out[0] -= r;
            out[1] -= r;
            out[2] += r;
            out[3] += r;
        }
        return out;
    }
}
