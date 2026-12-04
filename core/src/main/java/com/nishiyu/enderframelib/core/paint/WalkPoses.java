package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.SceneWalker.Group;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.PaintKeys;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;
import com.nishiyu.enderframelib.core.raster.Matrix2D;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 走査器（{@link SceneWalker}）の姿勢（M3b-4.24b。走査器から分けた）: 錨（{@link WalkAnchor}）ごとに 1 度だけ作る姿勢（親の錨から引き継ぐ
 * 変形）・祖先の不透明度・グループの鎖と、項目の姿勢（補間の無い項目は親の錨のものを共有する）。平行移動は錨の姿勢を作るときに足す（スクロールの
 * 移動は走査が錨に書いたもの、利用者の移動は同じ ID の最初の錨へ 1 度だけ）。1 回の走査の間だけ使い、前のフレームの姿勢は使い回さない。
 *
 * <p>錨の今の値（変形・不透明度）は property tree の動いている値（{@link MotionFrame}。論理の側が目標を渡した不変の曲線。M3d-5）をこの走査の時刻で
 * 引き、曲線の無い錨は錨の静的な値を使う。部品（背景・文字）の色も同じ節の曲線から引く（M3d-6。描画の側は補間の表を持たない。値の入れ物は
 * 走査の間だけ使い回す）。</p>
 */
final class WalkPoses {
    float scrollSnapDpr;
    long built;
    private final PoseMath poseMath = new PoseMath();
    private Matrix2D frame = Matrix2D.IDENTITY;
    private long now;
    /** 部品の値の入れ物（1 回の走査の間、部品ごとに別の実体。走査をまたいで使い回す）。 */
    private AnimatedValues[] pool = new AnimatedValues[64];
    private int poolN;
    /** 直近の {@link #anim} の部品の曲線（無ければ null）。 */
    private MotionCurve itemCurve;
    private MotionFrame motion = MotionFrame.NONE;
    private int seq;
    /** 利用者の平行移動の表の ID → 番号と移動量（1 回の走査の間だけ。姿勢を作るときに、同じ ID の最初の錨へ 1 度だけ足す）。 */
    private final Map<String, Integer> offsetOf = new HashMap<>();
    private float[] offDx = new float[8], offDy = new float[8];

    void begin(Matrix2D frame, long now, PaintOffsets offsets, MotionFrame motion) {
        this.frame = frame;
        this.now = now;
        this.motion = motion != null ? motion : MotionFrame.NONE;
        this.poolN = 0;
        this.itemCurve = null;
        this.seq = 0;
        offsetOf.clear();
        if (offsets == null || offsets.isEmpty()) return;
        if (offsets.isImmutable()) collectOffsets(offsets);
        else synchronized (offsets) { collectOffsets(offsets); }
    }

    void end() {
        offsetOf.clear();
        itemCurve = null;
        motion = MotionFrame.NONE;
    }

    /** 走査の動いている値（{@link #begin} で渡したもの）。 */
    MotionFrame motion() { return motion; }

    /** この走査で番号を振った錨の数。 */
    int seqCount() { return seq; }

    Matrix2D frame() { return frame; }

    private void collectOffsets(PaintOffsets eff) {
        int n = eff.size();
        if (offDx.length < n) {
            offDx = new float[Math.max(n, offDx.length * 2)];
            offDy = new float[offDx.length];
        }
        for (int k = 0; k < n; k++) {
            if (offsetOf.putIfAbsent(eff.idAt(k), k) != null) continue;
            offDx[k] = eff.dxAt(k);
            offDy[k] = eff.dyAt(k);
        }
    }

    /** 錨 {@code a} の走査の中の通し番号（グループの錨の番号。初めて聞いたときに振る）。 */
    int seqOf(WalkAnchor a) {
        if (a.seq < 0) a.seq = seq++;
        return a.seq;
    }

    /** 錨 {@code a} の動いている値の曲線（無ければ null。1 度だけ引く）。 */
    MotionCurve curve(WalkAnchor a) {
        if (!a.curveLooked) {
            a.curveLooked = true;
            // 節の曲線を読むのは節の錨だけ（スクロールの中身・つまみの錨は同じ節でも変形と不透明度を持たない）
            a.curve = motion.isEmpty() || !(a.item instanceof OpItem it) || !it.isNodeAnchor() ? null : motion.curve(it.motionKey());
        }
        return a.curve;
    }

    /** 錨 {@code a} の今の値（曲線があればこの走査の時刻の値、無ければ錨の静的な値）。 */
    AnimatedValues values(WalkAnchor a) {
        MotionCurve c = curve(a);
        AnimatedValues v = a.values;
        if (c != null) {
            c.sampleAnchor(now, a.item, v);
        } else {
            PaintItem el = a.item;
            v.set(el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor());
        }
        return v;
    }

    /**
     * 部品 {@code el} の今の値（色は節の曲線から引く。曲線の無い節・補間を受けない部品は静的な値）と、描くときに読むスタイルの写し。入れ物は
     * この走査の間だけ有効。
     */
    AnimatedValues anim(PaintItem el) {
        if (poolN == pool.length) pool = java.util.Arrays.copyOf(pool, poolN * 2);
        AnimatedValues v = pool[poolN];
        if (v == null) v = pool[poolN] = new AnimatedValues();
        poolN++;
        MotionCurve c = null;
        boolean keyframesOnly = false;
        if (!motion.isEmpty() && el instanceof OpItem it) {
            boolean animated = el.animDef() != null && !el.animDef().isEmpty();
            if (animated && it.animKey() != 0) { // 祖先から継いだ文字色のキーフレーム: 開始時刻は祖先の曲線が持つ
                c = motion.curve(it.animKey());
                keyframesOnly = true;
            } else if (animated || el.transitionDuration() > 0) {
                c = motion.curve(it.motionKey());
            }
        }
        itemCurve = c;
        if (c != null) {
            c.sampleItem(now, el, keyframesOnly, v);
        } else {
            v.set(el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor());
        }
        v.style(el);
        return v;
    }

    /** 直近の {@link #anim} の部品の曲線（無ければ null）。 */
    MotionCurve itemCurve() {
        return itemCurve;
    }

    /** 錨 {@code a} の姿勢（無ければ null。このフレームで 1 度だけ作る）。 */
    Resolved anchor(WalkAnchor a) {
        if (a == null) return null;
        Resolved r = a.resolved;
        if (r != null || a.resolving) return r;
        a.resolving = true; // 親子が輪になっていても止まる
        try {
            Resolved parent = anchor(a.parent);
            AnimatedValues av = values(a);
            boolean node = a.item.type() == ElementType.NODE;
            r = parent != null && !node && isIdentityGeometry(av) ? parent : build(a.item, a, parent, av);
        } finally {
            a.resolving = false;
        }
        a.resolved = r;
        return r;
    }

    /** 錨 {@code parent}（無ければ null）の下の項目 {@code el}（補間値 {@code av}）の姿勢。姿勢の変わらない項目は親の錨のものを共有する。 */
    Resolved item(PaintItem el, WalkAnchor parent, AnimatedValues av) {
        Resolved p = anchor(parent);
        return p != null && el.type() != ElementType.NODE && isIdentityGeometry(av) ? p : build(el, null, p, av);
    }

    /** 錨 {@code from} 自身か祖先のうち、ID が {@code id} の錨の姿勢（無ければ null。クリップの持ち主は項目の祖先の箱）。 */
    Resolved ancestor(WalkAnchor from, String id) {
        if (id == null) return null;
        WalkAnchor a = from;
        for (int guard = 0; a != null && guard < 1024; guard++, a = a.parent) {
            if (a.item.idIs(id)) return anchor(a);
        }
        return null;
    }

    private static boolean isIdentityGeometry(AnimatedValues a) {
        return a.opacity() == 1f && a.tx() == 0f && a.ty() == 0f && a.sx() == 1f && a.sy() == 1f && a.rot() == 0f && a.skew() == 0f;
    }

    private static boolean isScrollContent(PaintItem it) {
        return PaintKeys.partOrdinalOf(it.key()) == PaintKeys.PART_SCROLL_CONTENT || it.isPart(SceneWalker.SCROLL_CONTENT_SUFFIX);
    }

    private static boolean hasFx(LayerSpec spec) { return spec != null && spec.hasEffects(); }

    /** 姿勢を作る（{@code a} は錨。項目なら null）。前のフレームの姿勢は使い回さない。 */
    private Resolved build(PaintItem el, WalkAnchor a, Resolved parent, AnimatedValues anim) {
        built++;
        Matrix2D base = parent != null ? parent.pose() : frame;
        float parentOpacity = parent != null ? parent.opacity() : 1f;
        float parentResidual = parent != null ? parent.residual() : 1f;
        List<Group> parentGroups = parent != null ? parent.groups() : List.of();
        boolean node = el.type() == ElementType.NODE;
        boolean relOrigin = node && el.relativeOrigin();
        float atx = anim.tx(), aty = anim.ty();
        if (node) {
            Integer k = offsetOf.isEmpty() || el.id() == null ? null : offsetOf.remove(el.id());
            if (a != null && a.moved) { // スクロールの移動（走査が書いた）は利用者の移動より先
                atx += a.dx;
                aty += a.dy;
            } else if (k != null) {
                atx += offDx[k];
                aty += offDy[k];
            }
        }
        if (scrollSnapDpr > 0f && node && isScrollContent(el)) {
            atx = Math.round(atx * scrollSnapDpr) / scrollSnapDpr;
            aty = Math.round(aty * scrollSnapDpr) / scrollSnapDpr;
        }
        Matrix2D pose;
        if (anim.rot() == 0f && anim.skew() == 0f && anim.sx() == 1f && anim.sy() == 1f) {
            float tx = atx + (relOrigin ? el.x() : 0f);
            float ty = aty + (relOrigin ? el.y() : 0f);
            pose = tx == 0f && ty == 0f ? base : PoseMath.translated(null, base, tx, ty);
        } else {
            float ox = el.originX(), oy = el.originY();
            double lx = (relOrigin ? 0.0 : el.x()) + el.width() * ox;
            double ly = (relOrigin ? 0.0 : el.y()) + el.height() * oy;
            double px = relOrigin ? el.x() : 0.0;
            double py = relOrigin ? el.y() : 0.0;
            pose = poseMath.transformed(null, base, anim, lx, ly, px + lx + atx, py + ly + aty);
        }
        boolean fx = node && hasFx(el.layer());
        boolean group = node && (anim.opacity() < 0.999f || fx);
        List<Group> groups = parentGroups;
        if (group) {
            groups = new ArrayList<>(parentGroups.size() + 1);
            groups.addAll(parentGroups);
            groups.add(new Group(el.id(), Math.max(0f, anim.opacity()), a != null ? seqOf(a) : -1, fx ? el.layer() : null,
                    new double[]{pose.a(), pose.b(), pose.c(), pose.d()}, null, pose));
        }
        return new Resolved(pose, parentOpacity * anim.opacity(), parentResidual * (group ? 1f : anim.opacity()), groups, anim);
    }
}
