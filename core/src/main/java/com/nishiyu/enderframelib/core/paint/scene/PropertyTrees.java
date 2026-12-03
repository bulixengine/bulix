package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.layout.model.ScrollOffsets;

/**
 * 描くフレームの property tree（M3d-3。計画書 §2.2・§2.4・§3.5a）: 不変の {@link DisplayScene} と並べて描画・当たり判定・CSSOM の問い・描き直す範囲へ
 * 渡す、フレームごとの値。シーンを作り直さずに変わる値（今はスクロール量とビューポート）は、全てこの値から読む。
 *
 * <p>今の木は scroll の 1 本（{@link ScrollTree}。スクロール・sticky・アンカー追従。以前の {@code DynamicSceneState} を置き換えた）。transform・clip・
 * effect の木は M3d-4 でここに並べ、層の欄（{@link SceneLayer#transform}・{@link SceneLayer#clip}・{@link SceneLayer#effects}）を木の節へ移す。</p>
 *
 * <p>不変の値で、フレームをまたいで持つのは前のフレームの値と比べる読み手（描き直す範囲）だけ。プロセス共有の状態は持たない。</p>
 */
public final class PropertyTrees {
    /** スクロールの木（根の節のポートがビューポート）。 */
    public final ScrollTree scroll;

    private PropertyTrees(ScrollTree scroll) {
        this.scroll = scroll;
    }

    /** スクロール量 {@code scroll}（null は全て 0）・ビューポートの大きさ {@code viewportW × viewportH} のフレームの木。 */
    public static PropertyTrees of(ScrollOffsets scroll, float viewportW, float viewportH) {
        return new PropertyTrees(new ScrollTree(scroll, viewportW, viewportH));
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
