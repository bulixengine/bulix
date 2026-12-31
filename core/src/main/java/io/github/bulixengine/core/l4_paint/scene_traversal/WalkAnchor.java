package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l2_document.css.animation.MotionCurve;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

/**
 * 走査の節の錨（BX-206B。計画書 §3.4）: 変形・不透明度・グループを子孫へ渡す箱の錨・スクロールの中身の節・つまみの節・文字の影の層の錨。
 * 描かない。走査（{@link SceneTraversal}）が層をたどりながら作り、子孫の項目はこの参照で親を引く（列の位置・項目の鍵で引き直さない）。
 * 走査器（{@link SceneWalker}）は錨ごとに姿勢を 1 度だけ作る。1 回の走査の間だけ有効で、フレームをまたいで持たない。
 *
 * <p><b>錨は描く項目ではない</b>（BX-209A）: 錨の値（位置・変形の目標・補間の指定・層の指定）は層の命令の列の錨の記録（描く命令に数えない）から、
 * 錨が持つ使い回しの読み口へ直接写す。錨は組み立て（{@link ItemComposer}）が走査をまたいで使い回し（走査の中では錨ごとに別の実体）、
 * 描くフレームで錨ごとにオブジェクトを作らない。</p>
 */
public final class WalkAnchor {
    /** 錨の値（走査の間だけ有効。使い回す錨では {@link #own}）。 */
    PaintItem item;
    WalkAnchor parent;
    /** 錨が持つ読み口。 */
    final OpItem own;
    /** 組み立てた側が足すスクロールの移動量（中身の節・つまみ・中身の中の sticky の箱。{@link #moved} のときだけ）。 */
    float dx, dy;
    boolean moved;

    // ---- 走査器が 1 回の走査の間だけ書く ----
    SceneWalker.Resolved resolved;
    /** property tree の動いている値の、この錨の曲線（{@link #curveLooked} のときだけ有効。無ければ null）。 */
    MotionCurve curve;
    boolean curveLooked;
    /** この錨の今の値（曲線の値か錨の静的な値。走査器が錨ごとに 1 度だけ書く。使い回す錨が持つので、フレームごとに作らない）。 */
    final AnimatedValues values = new AnimatedValues();
    /** 走査の中の通し番号（グループの錨の番号。まだ振っていなければ -1）。 */
    int seq = -1;
    /**
     * 錨の箱の部分木が 2 つ以上の項目を描きうるか（{@link io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer#paintsMany}。箱の錨は箱が書く。
     * 箱の無い錨は真）。不透明度のグループを層にするかをこれで決める（BX-322）。
     */
    boolean many = true;
    /** 層の指定の {@code backdrop-filter} を貼る箱か（見えない箱は貼らない。{@link SceneWalker#backdropOf}。箱の錨は箱が書く）。 */
    boolean pastesBackdrop;
    /**
     * 変形の参照の箱の大きさ（{@code transform-box}。補間の途中の割合の移動を解く。箱の錨は箱が書く。{@link
     * io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D#refW}）。箱の無い錨は変形を補間しない（0）。
     */
    float refW, refH;
    boolean resolving;
    /** 自分か祖先の錨の補間が今動いているか（{@link MotionDamage#cause}。0 = まだ求めていない・1 = 止まっている・2 = 動いている）と、その補間が止まる時刻。 */
    byte motion;
    double causeUntil = Double.NEGATIVE_INFINITY;
    /** 保つ層（BX-293）: 錨が保つ層の錨なら層割りの位置、違えば -1（まだ求めていなければ {@link #UNKNOWN}。{@link WalkPoses#retainedIndex}）。 */
    int retained = UNKNOWN;
    /** 錨の子孫が属する保つ層（根の段は -1。まだ求めていなければ {@link #UNKNOWN}。{@link WalkPoses#surfaceOf}）。 */
    int surface = UNKNOWN;
    /** 保つ層の錨なら、子孫が基準にする層の画素の座標の姿勢と、層の画素の大きさ（{@link WalkPoses#anchor}。それ以外は null）。 */
    SceneWalker.Resolved inner;
    int innerW, innerH;
    /** 保つ層の窓（層の画素の {@code {x0, y0, x1, y1}}。{@link WalkPoses#window}。入れ物は走査をまたいで使い回す）。 */
    int[] window;
    /** 保つ層の動く範囲（画面の画素 {@code {x0, y0, x1, y1}}。見積もれなければ null。{@code WalkPoses#envelope}。入れ物は走査をまたいで使い回す）。 */
    int[] envelope;
    /**
     * 保つ層の錨なら、層の窓のビューポートの座標の矩形（CSS px の {@code {x0, y0, x1, y1}}。中身の子をたどる範囲。BX-313F。BX-313K で全ての保つ層）。
     * それ以外は null。
     */
    float[] view;
    /** 保つ層の錨なら、層の画素からビューポートの座標への写し（{@link #view} はその窓の矩形の写し。BX-313K）。それ以外は null。 */
    Matrix2D viewMap;
    /** 描き直す範囲をビューポートの座標へ写した矩形の列（使い回す。{@link WalkPoses#viewOf}）。 */
    float[] redrawView;
    /** 保つ層の錨なら、根の基準を層の画素の座標へ写した姿勢（錨の無い持ち主のクリップ。{@link WalkPoses#ancestor}。まだ作っていなければ null）。 */
    SceneWalker.Resolved rootIn;

    /** まだ求めていない印。 */
    static final int UNKNOWN = -2;

    /** 組み立てが使い回す錨（{@link #reuse} してから読み口へ錨の記録を写す）。 */
    WalkAnchor() {
        this.own = new OpItem();
        this.item = own;
    }

    /** 使い回す錨を空にする（走査の中で次の錨にする前）。 */
    void reuse() {
        item = own;
        parent = null;
        dx = 0f;
        dy = 0f;
        moved = false;
        resolved = null;
        curve = null;
        curveLooked = false;
        seq = -1;
        many = true;
        pastesBackdrop = false;
        refW = refH = 0f;
        resolving = false;
        motion = 0;
        causeUntil = Double.NEGATIVE_INFINITY;
        retained = UNKNOWN;
        surface = UNKNOWN;
        inner = null;
        view = null;
        viewMap = null;
        rootIn = null;
    }

    /** 走査の終わりに、前のシーンの値を持ち続けないよう参照を放す。 */
    void release() {
        parent = null;
        resolved = null;
        curve = null;
        curveLooked = false;
        causeUntil = Double.NEGATIVE_INFINITY;
        inner = null;
        rootIn = null;
        own.release();
    }

    /** 錨の値（位置・変形の目標・補間の指定・層の指定。走査の間だけ有効な読み口で、持ち続けない）。 */
    public PaintItem item() { return item; }

    /** 親の錨（無ければ null）。 */
    public WalkAnchor parent() { return parent; }

    /** スクロールの移動量を決める（組み立てた側。走査器が姿勢を作るときに足す）。 */
    void move(float dx, float dy) {
        this.dx = dx;
        this.dy = dy;
        this.moved = true;
    }

    @Override
    public String toString() { return "WalkAnchor[" + item.id() + "]"; }
}
