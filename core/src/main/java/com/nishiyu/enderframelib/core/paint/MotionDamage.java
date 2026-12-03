package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.SceneWalker.Group;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;

import java.util.List;
import java.util.function.Predicate;

/**
 * 動いている項目の今の範囲（M3e-7。計画書 §1.14 決定 BQ）: 走査器（{@link SceneWalker}）が描く前に、動いている節とシーンが変わったフレームで
 * 補間が始まりうる層だけを描く範囲の外としてたどり（{@link WalkMotion} がカリングから外す範囲。描く範囲は空）、動く項目の今の姿勢の範囲を
 * 描き直す範囲に足す受け手。前の位置の範囲は前の走査の記録（{@link OutsideSceneRecord}）が足すので、変形・不透明度の補間でも全面にしない。
 *
 * <p><b>動く項目</b>（{@link #cause}）: 自分の補間か、祖先の錨の補間が今の時刻に動いている項目。描く走査の記録も同じ規則で選ぶので、前の範囲と
 * 今の範囲は同じ項目の集まりになる。動かした補間が前のフレームの後に終わったら、終わった後の位置を範囲から求めずに全面にする
 * （{@link OutsideSceneRecord#addDamage}）。画素を外へ広げる効果（フィルター）の層の中で動く項目と、{@code backdrop-filter} のあるシーンも
 * 全面にする（効果の届く範囲を項目の範囲から求めない）。</p>
 *
 * <p>記憶は持たない（時刻と受け手は 1 回の走査の間だけ使う。動いているかの答えは錨に書き、錨は走査ごとに作り直す）。スレッドセーフではない。</p>
 */
final class MotionDamage implements SceneTraversal.Visitor {
    private static final byte STILL = 1, MOVING = 2;

    private final WalkPoses poses;
    private final float[] scratch = new float[4];
    private long now;

    // ---- 描く前の走査（{@link #begin}〜{@link #end}）の間だけ使う ----
    private SceneDamage.Rects damage;
    private AnimationStates anims;
    private Predicate<PaintItem> exclude;

    MotionDamage(WalkPoses poses) {
        this.poses = poses;
    }

    /** 動いているかを問う時刻（走査ごと）。 */
    void at(long now) { this.now = now; }

    /**
     * 項目（自分の補間が止まる時刻 {@code ownUntil}・親の錨 {@code parent}）を動かしている補間が止まる時刻: 自分の補間が今動いていればそれ、
     * そうでなければ今動いている一番近い祖先の錨の補間（祖先の補間は色も子孫へ引き継ぐので種類を問わない）。動いていなければ {@link #NO_CAUSE}。
     */
    long cause(long ownUntil, WalkAnchor parent) {
        if (now < ownUntil) return ownUntil;
        return movingAt(parent, 0) ? parent.causeUntil : NO_CAUSE;
    }

    /** 動かす補間が無い（{@link #cause}）。 */
    static final long NO_CAUSE = Long.MIN_VALUE;

    /** 錨 {@code a} か祖先の錨の補間が今動いているか（錨ごとに 1 度だけ求めて錨に書く。錨の曲線は property tree の動いている値から引く）。 */
    private boolean movingAt(WalkAnchor a, int depth) {
        if (a == null) return false;
        if (a.motion != 0) return a.motion == MOVING;
        if (depth > 1024) return false; // 親子が輪になっている（姿勢と同じく止める）
        MotionCurve c = poses.curve(a); // property tree の動いている値（論理の側が目標を渡した錨だけ）
        if (c != null && c.activeAt(now)) {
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

    /** グループの鎖に、画素を層の外へ広げる効果（フィルター）を持つものがあるか。 */
    static boolean spreads(List<Group> groups) {
        for (int i = 0, n = groups.size(); i < n; i++) {
            LayerSpec s = groups.get(i).spec();
            if (s != null && !s.filters().isEmpty()) return true;
        }
        return false;
    }

    /** 描く前の走査を始める（{@code damage} へ足す。{@code exclude} は描かない節の部品）。 */
    void begin(SceneDamage.Rects damage, AnimationStates anims, Predicate<PaintItem> exclude) {
        this.damage = damage;
        this.anims = anims;
        this.exclude = exclude;
    }

    /** 描く前の走査を終える（前のシーンの値を持ち続けない）。 */
    void end() {
        damage = null;
        anims = null;
        exclude = null;
    }

    @Override
    public void anchor(WalkAnchor a) { } // 錨の姿勢と状態は項目が聞いたときに作る

    @Override
    public void item(OpItem el, WalkAnchor parent, boolean mask) {
        if (damage.full() || (exclude != null && exclude.test(el))) return;
        CssAnimator.AnimState st = CssAnimator.stateFor(anims, el, now);
        if (cause(st.activeUntil(), parent) == NO_CAUSE) return;
        Resolved r = poses.item(el, parent, st.getInterpolatedValues(now));
        if (r.opacity() <= 0.005f) return; // 今は描かない（前に描いた範囲は前の走査の記録が足す）
        if (spreads(r.groups())) {
            damage.setFull("animation-filter");
            return;
        }
        float[] b = OutsideSceneRecord.bounds(el, r.pose(), poses.frame(), scratch);
        damage.add(b[0], b[1], b[2], b[3]);
    }
}
