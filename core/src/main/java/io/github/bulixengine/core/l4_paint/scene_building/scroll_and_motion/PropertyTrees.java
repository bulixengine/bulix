package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;

/**
 * 描くフレームの property tree（BX-279。計画書 §2.2・§2.4・§3.5a）: 不変の {@link DisplayScene} と並べて描画・当たり判定・CSSOM の問い・描き直す範囲へ
 * 渡す、フレームごとの値。シーンを作り直さずに変わる値（今はスクロール量とビューポート）は、全てこの値から読む。
 *
 * <p>今の木は scroll（{@link ScrollTree}。スクロール・sticky・アンカー追従。BX-279 で以前の {@code DynamicSceneState} を置き換えた）と
 * transform（{@link TransformTree}。今の姿勢。BX-280）の 2 本。どちらも木の形は層の親子が表し、節の局所の値は層が 1 度だけ持つ
 * （{@code SceneLayer#transform}・{@code SceneLayer#clip}・{@code SceneLayer#effects}）。木が持つのはフレームの値だけ。動いている変形と
 * 不透明度（effect）の値は、論理の側が目標を渡した錨ごとの不変の曲線（{@code MotionFrame}。BX-281）で、変形の木が持つ
 * （{@link TransformTree#motion}。CSS の遷移は錨ごとに変形と不透明度を一緒に解くので、曲線は 1 つ）。clip はフレームで動く値を持たない。</p>
 *
 * <p>不変の値で、フレームをまたいで持つのは前のフレームの値と比べる読み手（描き直す範囲）だけ。プロセス共有の状態は持たない。</p>
 */
public final class PropertyTrees {
    /** スクロールの木（根の節のポートがビューポート）。 */
    public final ScrollTree scroll;
    /** 変形の木（今の姿勢を解く口）。 */
    public final TransformTree transform;

    private PropertyTrees(ScrollTree scroll, TransformTree transform) {
        this.scroll = scroll;
        this.transform = transform;
    }

    /** スクロール量 {@code scroll}（null は全て 0）・ビューポートの大きさ {@code viewportW × viewportH} の、動いている層の無いフレームの木。 */
    public static PropertyTrees of(ScrollOffsets scroll, float viewportW, float viewportH) {
        return new PropertyTrees(new ScrollTree(scroll, null, viewportW, viewportH), TransformTree.STATIC);
    }

    /** {@link #of(ScrollOffsets, float, float)} に、シーン {@code scene} の減速して動いている箱の曲線 {@code moving}（後で書かない）を添えた木（BX-371 ①）。 */
    public static PropertyTrees of(DisplayScene scene, ScrollOffsets scroll, ScrollCurve[] moving, float viewportW, float viewportH) {
        ScrollMotion motion = moving.length == 0 ? null : new ScrollMotion(scene, scroll, moving);
        return new PropertyTrees(new ScrollTree(scroll, motion, viewportW, viewportH), TransformTree.STATIC);
    }

    /** scroll の木（スクロール量 {@code scroll}・ビューポート）と変形の木 {@code transform}（null は静的な木）の木。 */
    public static PropertyTrees of(ScrollOffsets scroll, float viewportW, float viewportH, TransformTree transform) {
        return new PropertyTrees(new ScrollTree(scroll, null, viewportW, viewportH), transform != null ? transform : TransformTree.STATIC);
    }

    /** 同じ scroll の木で、変形の木を {@code transform} に替えた木。 */
    public PropertyTrees withTransform(TransformTree transform) {
        TransformTree t = transform != null ? transform : TransformTree.STATIC;
        return t == this.transform ? this : new PropertyTrees(scroll, t);
    }

    /** 時刻 {@code ms} の木（描く時刻の値。動いている値が無ければこの値のまま）。 */
    public PropertyTrees at(double ms) {
        ScrollTree s = scroll.at(ms);
        TransformTree t = transform.at(ms);
        return s == scroll && t == transform ? this : new PropertyTrees(s, t);
    }

    /** {@code props} が null なら、シーン {@code scene} の根の大きさをビューポートにした、スクロールしていないフレームの木。 */
    public static PropertyTrees orStatic(DisplayScene scene, PropertyTrees props) {
        if (props != null) return props;
        return of(null, scene != null ? scene.root.w : 0f, scene != null ? scene.root.h : 0f);
    }

    /** {@link #scroll} のビューポートの幅（読み手の多い値の近道）。 */
    public float viewportW() {
        return scroll.viewportW;
    }

    public float viewportH() {
        return scroll.viewportH;
    }
}
