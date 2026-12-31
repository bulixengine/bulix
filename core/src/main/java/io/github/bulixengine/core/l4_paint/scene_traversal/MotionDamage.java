package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.LayerDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import java.util.function.Predicate;

/**
 * 動いている項目の今の範囲（BX-275。計画書 §1.14 決定 BQ）: 走査器（{@link SceneWalker}）が描く前に、曲線を持つ節から根までの層だけを描く範囲の
 * 外としてたどり（{@link WalkMotion} がカリングから外す範囲。変形の木の不変の値。描く範囲は空）、動く項目の今の姿勢の範囲を
 * 描き直す範囲に足す受け手。前の位置の範囲は前の走査の記録（{@link OutsideSceneRecord}）が足すので、変形・不透明度の補間でも全面にしない。
 *
 * <p><b>動く項目</b>（{@link #cause}）: 自分の補間か、祖先の錨の補間が今の時刻に動いている項目。描く走査の記録も同じ規則で選ぶので、前の範囲と
 * 今の範囲は同じ項目の集まりになる。動かした補間が前に描いたフレームの後に終わったら、そのフレームの時刻に動いていた節もたどり、
 * 止まった後の今の姿勢の範囲を足す（論理の側が終わった曲線を捨てた後は、前に描いたフレームの値から引く。BX-313K。以前は全面にした）。
 * 画素を外へ広げる効果（フィルター）の層の中で動く項目の範囲は、フィルターの届く幅だけ広げる（BX-303）。{@code backdrop-filter} の読む範囲に掛かれば、走査器が読む範囲ごと足す（{@link BackdropRecord}。BX-305）。</p>
 *
 * <p><b>保つ層</b>（BX-299）: 保つ層の錨の補間は子孫を動かす理由にしない（層の画素を重ね直すだけ。描画側が重ねる範囲を決める）。保つ層の中で
 * 動く項目の範囲は、層の画素の座標で層の範囲（{@link LayerDamage}）へ足す。</p>
 *
 * <p>記憶は持たない（時刻と受け手は 1 回の走査の間だけ使う。動いているかの答えは錨に書き、錨は走査ごとに作り直す）。スレッドセーフではない。</p>
 */
final class MotionDamage implements SceneTraversal.Visitor {
    private static final byte STILL = 1, MOVING = 2;

    private final WalkPoses poses;
    private final float[] scratch = new float[4];
    private double now;

    // ---- 描く前の走査（{@link #begin}〜{@link #end}）の間だけ使う ----
    private SceneDamage.Rects damage;
    private LayerDamage layers;
    private Predicate<PaintItem> exclude;
    /** 前に描いたフレームの時刻（無ければ {@link #NO_CAUSE}）と、その時刻に動いていて今は止まった曲線（{@link #begin}）。 */
    private double since = NO_CAUSE;
    private MotionFrame settled = MotionFrame.NONE;

    MotionDamage(WalkPoses poses) {
        this.poses = poses;
    }

    /** 動いているかを問う時刻（走査ごと）。 */
    void at(double now) { this.now = now; }

    /**
     * 項目（自分の補間が止まる時刻 {@code ownUntil}・親の錨 {@code parent}）を動かしている補間が止まる時刻: 自分の補間が今動いていればそれ、
     * そうでなければ今動いている一番近い祖先の錨の補間（祖先の補間は色も子孫へ引き継ぐので種類を問わない）。動いていなければ {@link #NO_CAUSE}。
     * 描く前の走査の間は、前に描いたフレームの時刻 {@code since} に動いていた補間も数える（{@link #begin}。BX-313K）。
     */
    double cause(double ownUntil, WalkAnchor parent) {
        if (moves(ownUntil)) return ownUntil;
        return movingAt(parent, 0) ? parent.causeUntil : NO_CAUSE;
    }

    /** 止まる時刻 {@code until} の補間が今か、描く前の走査なら前に描いたフレームの時刻に動いているか。 */
    private boolean moves(double until) {
        return now < until || (since != NO_CAUSE && since < until);
    }

    /** 動かす補間が無い（{@link #cause}）。 */
    static final double NO_CAUSE = Double.NEGATIVE_INFINITY;

    /** 錨 {@code a} か祖先の錨の補間が今動いているか（錨ごとに 1 度だけ求めて錨に書く。錨の曲線は property tree の動いている値から引く）。 */
    private boolean movingAt(WalkAnchor a, int depth) {
        if (a == null) return false;
        if (a.motion != 0) return a.motion == MOVING;
        if (depth > 1024) return false; // 親子が輪になっている（姿勢と同じく止める）
        if (poses.retainedIndex(a) >= 0) { // 保つ層の錨の補間は層を重ね直すだけ（祖先は層割りが動かないものに限る）
            a.motion = STILL;
            return false;
        }
        MotionCurve c = poses.curve(a); // property tree の動いている値（論理の側が目標を渡した錨だけ）
        if (c == null || !moves(c.until())) c = settled.anchorCurve(a.item); // 論理の側が捨てた、前のフレームの後に止まった曲線
        if (c != null && moves(c.until())) {
            a.causeUntil = c.until();
            a.motion = MOVING;
            return true;
        }
        if (movingAt(a.parent, depth + 1)) {
            a.causeUntil = a.parent.causeUntil;
            a.motion = MOVING;
            return true;
        }
        a.motion = STILL;
        return false;
    }

    /**
     * 描く前の走査を始める（根の段は {@code damage}、保つ層の中は {@code layers} へ足す。{@code exclude} は描かない節の部品）。{@code since} は
     * 前に描いたフレームの時刻（無ければ {@link #NO_CAUSE}）、{@code settled} はその時刻に動いていて今は止まった曲線（{@link MotionFrame#endedBetween}）:
     * その時刻に動いていた項目も動く項目として今の姿勢（止まった後の姿勢）の範囲を足す（BX-313K。以前は終わった後の位置を求めずに全面にした）。
     */
    void begin(SceneDamage.Rects damage, LayerDamage layers, Predicate<PaintItem> exclude, double since, MotionFrame settled) {
        this.damage = damage;
        this.layers = layers;
        this.exclude = exclude;
        this.since = since;
        this.settled = settled != null ? settled : MotionFrame.NONE;
    }

    /** 描く前の走査を終える（前のシーンの値を持ち続けない。以後の {@link #cause} は今の時刻だけを問う）。 */
    void end() {
        damage = null;
        layers = null;
        exclude = null;
        since = NO_CAUSE;
        settled = MotionFrame.NONE;
    }

    /**
     * 錨の姿勢と状態は項目が聞いたときに作る。グループの効果の内側の保つ層の錨（{@link io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization#nested}）
     * だけは、層の今の画面の範囲を根の段へ足す（BX-303: 層の画素を写すグループの層を、層の動いた・描き直した所で描き直す。前の範囲は前の走査の
     * 記録が足す）。
     */
    @Override
    public void anchor(WalkAnchor a) {
        backdrop(a);
        int i = poses.retainedIndex(a);
        if (i < 0 || damage.full() || !poses.layers().nested(i)) return;
        float[] b = poses.nestedBounds(a, i, scratch);
        damage.add(b[0], b[1], b[2], b[3]);
    }

    /** 動く箱の {@code backdrop-filter} が背景を貼る形の範囲を足す（中に描く項目が無くても貼る。BX-399C）。 */
    private void backdrop(WalkAnchor a) {
        LayerSpec spec = SceneWalker.backdropOf(a);
        if (spec == null || exclude != null && exclude.test(a.item)) return;
        int s = poses.surfaceOf(a);
        SceneDamage.Rects to = s < 0 ? damage : layers.of(s);
        if (to.full() || cause(NO_CAUSE, a) == NO_CAUSE) return;
        Resolved r = poses.anchor(a);
        if (r == null || r.opacity() <= 0.005f) return;
        float[] b = OutsideSceneRecord.backdropBounds(spec, r, s < 0 ? poses.frame() : Matrix2D.IDENTITY, scratch);
        to.add(b[0], b[1], b[2], b[3]);
    }

    @Override
    public void item(OpItem el, WalkAnchor parent, boolean mask) {
        if (exclude != null && exclude.test(el)) return;
        int s = poses.surfaceOf(parent);
        SceneDamage.Rects to = s < 0 ? damage : layers.of(s);
        if (to.full()) return;
        AnimatedValues av = poses.anim(el);
        MotionCurve own = poses.itemCurve();
        if (own == null || !moves(own.until())) own = settled.itemCurve(el); // 論理の側が捨てた、止まった曲線
        if (cause(own != null ? own.until() : NO_CAUSE, parent) == NO_CAUSE) return;
        Resolved r = poses.item(el, parent, av);
        if (r.opacity() <= 0.005f) return; // 今は描かない（前に描いた範囲は前の走査の記録が足す）
        // フィルターのあるグループの中なら、ぼかし・影が届く所まで広げる（BX-303。以前は根を全面にした）
        float[] b = OutsideSceneRecord.bounds(el, r.pose(), s < 0 ? poses.frame() : Matrix2D.IDENTITY, r.groups(), scratch);
        to.add(b[0], b[1], b[2], b[3]);
    }
}
