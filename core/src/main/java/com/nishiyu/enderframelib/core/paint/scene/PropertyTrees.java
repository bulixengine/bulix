package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.layout.model.ScrollOffsets;

/**
 * 描くフレームの property tree（M3d-3。計画書 §2.2・§2.4・§3.5a）: 不変の {@link DisplayScene} と並べて描画・当たり判定・CSSOM の問い・描き直す範囲へ
 * 渡す、フレームごとの値。シーンを作り直さずに変わる値（今はスクロール量とビューポート）は、全てこの値から読む。
 *
 * <p>今の木は scroll（{@link ScrollTree}。スクロール・sticky・アンカー追従。M3d-3 で以前の {@code DynamicSceneState} を置き換えた）と
 * transform（{@link TransformTree}。今の姿勢。M3d-4）の 2 本。どちらも木の形は層の親子が表し、節の局所の値は層が 1 度だけ持つ
 * （{@link SceneLayer#transform}・{@link SceneLayer#clip}・{@link SceneLayer#effects}）。木が持つのはフレームの値だけ。effect の木は
 * 不透明度の補間を木の値にする M3d-5 で足す（今はフレームの値が無い。clip はフレームで動く値を持たない）。</p>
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
        return of(scroll, viewportW, viewportH, null);
    }

    /** {@link #of(ScrollOffsets, float, float)} に、動いている層の今の姿勢の読み口 {@code moving}（null は無し）を足したフレームの木。 */
    public static PropertyTrees of(ScrollOffsets scroll, float viewportW, float viewportH, TransformTree.Moving moving) {
        return new PropertyTrees(new ScrollTree(scroll, viewportW, viewportH), TransformTree.of(moving));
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
