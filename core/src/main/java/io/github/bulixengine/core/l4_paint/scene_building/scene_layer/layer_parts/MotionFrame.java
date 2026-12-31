package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StackingMotion;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;

import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import java.util.Arrays;

/**
 * property tree の動いている値（BX-281・BX-282。計画書 §3.5a）: 節ごとの、補間の書き手（{@code StyleAnimator}。BX-329 ⑦）がスタイルの変化から作り
 * 補間の表（{@code MotionTable}）に載せた不変の曲線
 * （{@link MotionCurve}）。動いている（遅延の間を含む）か、終わった後も目標と違う値に止まる（キーフレームの
 * {@code animation-fill-mode: forwards}）節だけを持ち、ほかの節は層の静的な値のまま。
 *
 * <p>1 つの節の曲線は 1 本で、節の錨（変形・不透明度）と部品（背景色・文字色）が同じ曲線を引く（CSS の遷移は要素ごと）。transform の木
 * （{@code TransformTree}）と effect（不透明度）の値もこの 1 つ。読み手（走査器・当たり判定・CSSOM）は自分の時刻で曲線を引く。作った後は変えない
 * （スレッドをまたいで読んでよい）。</p>
 *
 * <p><b>鍵</b>（{@link #keyOf}）: 要素は節の番号、疑似要素は持ち主の番号に印（{@link #BEFORE}・{@link #AFTER}）を足した数。</p>
 */
public final class MotionFrame {
    /** 疑似要素の鍵の印（持ち主の節の番号に足す。走っている補間の重ねの文脈 {@link StackingMotion} と同じ鍵）。 */
    public static final int BEFORE = StackingMotion.BEFORE, AFTER = StackingMotion.AFTER;
    private static final int[] NO_INTS = new int[0];

    /** 動いている節の無い値。 */
    public static final MotionFrame NONE = new MotionFrame(NO_INTS, new MotionCurve[0]);

    private final int[] keys;
    private final MotionCurve[] curves;

    private MotionFrame(int[] keys, MotionCurve[] curves) {
        this.keys = keys;
        this.curves = curves;
    }

    /** 鍵の昇順で重なりの無い列（先頭の {@code n} 個）から作る（配列は写す）。 */
    public static MotionFrame of(int[] keys, MotionCurve[] curves, int n) {
        return n == 0 ? NONE : new MotionFrame(Arrays.copyOf(keys, n), Arrays.copyOf(curves, n));
    }

    /** 要素 {@code handle}（節の番号）の疑似要素の鍵（{@code pseudo} は {@code MotionTable#ELEMENT} ほかの種類: 0 要素・1 before・2 after）。 */
    public static int keyOf(int handle, int pseudo) {
        return StackingMotion.keyOf(handle, pseudo);
    }

    /**
     * 箱 {@code b} の層の鍵（無ければ 0）。疑似要素の {@code ::before}・{@code ::after} の箱は持ち主の要素（{@link BoxNode#node}）の番号と
     * 種類で引く。中の文字・マーカー・表の匿名の箱は自分の補間を持たないので 0（BX-330 ②: 以前はシーンが作った仮の節の ID の終わりと
     * {@code node.parent()} で持ち主と種類を読んでいた）。
     */
    public static int keyOf(BoxNode b) {
        return StackingMotion.keyOf(b);
    }

    /** 鍵 {@code key} の（疑似要素なら持ち主の）節の番号。 */
    public static int handleOf(int key) {
        return StackingMotion.handleOf(key);
    }

    /**
     * 時刻 {@code at} に始めた補間を時刻 {@code now} に始めたものに替えた値（{@link MotionCurve#rebased}。1 回だけのフレームが、組み立ての時刻に
     * 始めた補間を描く時刻に始める）。
     */
    public MotionFrame rebased(double at, double now) {
        if (at == now || keys.length == 0) return this;
        MotionCurve[] moved = new MotionCurve[curves.length];
        for (int i = 0; i < curves.length; i++) moved[i] = curves[i].rebased(at, now);
        return new MotionFrame(keys, moved);
    }

    /** 曲線が 1 つも無いか。 */
    public boolean isEmpty() {
        return keys.length == 0;
    }

    /** 曲線の数。 */
    public int size() {
        return keys.length;
    }

    /** {@code i} 番目（鍵の昇順）の鍵。 */
    public int keyAt(int i) {
        return keys[i];
    }

    /** {@code i} 番目（鍵の昇順）の曲線。 */
    public MotionCurve curveAt(int i) {
        return curves[i];
    }

    /** 鍵 {@code key} の曲線（無ければ null）。 */
    public MotionCurve curve(int key) {
        if (key == 0 || keys.length == 0) return null;
        int i = Arrays.binarySearch(keys, key);
        return i >= 0 ? curves[i] : null;
    }

    /**
     * 錨の項目 {@code anchor} が引く曲線（無ければ null）: 節の錨だけが節の曲線を引く（スクロールの中身・つまみの錨は同じ節でも変形と不透明度を
     * 持たない）。
     */
    public MotionCurve anchorCurve(PaintItem anchor) {
        return keys.length == 0 || !(anchor instanceof OpItem it) || !it.isNodeAnchor() ? null : curve(it.motionKey());
    }

    /**
     * 部品 {@code el} が引く曲線（無ければ null）: 文字は継いだ色を持つ祖先（文字色の遷移かキーフレームを宣言した最も近い箱。BX-329 ②）の曲線、
     * 補間を宣言した部品は自分の節の曲線。
     */
    public MotionCurve itemCurve(PaintItem el) {
        if (keys.length == 0 || !(el instanceof OpItem it)) return null;
        if (inheritsColor(el)) return curve(it.animKey());
        boolean animated = el.animDef() != null && !el.animDef().isEmpty();
        return animated || el.transitionDuration() > 0 ? curve(it.motionKey()) : null;
    }

    /**
     * 部品 {@code el} が継いだ文字色の曲線（祖先〈自分の節を含む〉の遷移・キーフレーム）を引くか（{@link #itemCurve}。引くのは文字色だけ）。
     */
    public static boolean inheritsColor(PaintItem el) {
        return el instanceof OpItem it && it.animKey() != 0;
    }

    /** 時刻 {@code now} に動いている曲線があるか。 */
    public boolean activeAt(double now) {
        for (MotionCurve c : curves) if (c.activeAt(now)) return true;
        return false;
    }

    /**
     * 時刻 {@code since} に動いていて、{@code now} には止まった曲線だけの値（無ければ {@link #NONE}。BX-313K）。走査器は前に描いたフレームの値から
     * これを作り、論理の側が終わった曲線を捨てた後のフレームでも、終わった後の姿勢の範囲を求める節を引く。
     */
    public MotionFrame endedBetween(double since, double now) {
        int n = 0;
        for (MotionCurve c : curves) if (c.activeAt(since) && !c.activeAt(now)) n++;
        if (n == 0) return NONE;
        int[] k = new int[n];
        MotionCurve[] cs = new MotionCurve[n];
        for (int i = 0, j = 0; i < curves.length; i++) {
            if (curves[i].activeAt(since) && !curves[i].activeAt(now)) {
                k[j] = keys[i];
                cs[j++] = curves[i];
            }
        }
        return new MotionFrame(k, cs);
    }

}
