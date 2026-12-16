package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.scene3d.Scene3DSnapshots;

import java.util.Map;

/**
 * フレームのシーンと、その時の動的な値・組み方の入力（M3b-4b-4a。M3b-4c-2a からフレームの値 {@link RenderFrame} の一部）。描画器はこれから
 * 描き直す範囲（{@link SceneDamage}）を求め、走査器（{@link SceneWalker}）が描くときにシーンをたどる（M3b-4.24b。保持層にできるスクロール
 * コンテナの中身は、たどりの入れ子で決まる）。
 *
 * <p>論理の側がフレームを確定するたびに作る値で（M3f-6）、前のフレームの組と照らして使い回さない。読み手は中の値を {@code ==} で比べる。
 * 利用者の平行移動は {@link RenderFrame#offsets} の不変の表で渡す（M3f-6 で版の数の欄を消した）。</p>
 *
 * @param scene            シーン
 * @param properties       このフレームの property tree（スクロールの木・変形の木）
 * @param keyframes        シーンを組んだ文書のキーフレーム（列を組むときにアニメーションを引く。同じ実体なら組み方は同じ）
 * @param devicePixelRatio シーンを組んだ装置の画素比
 * @param scene3d          このフレームの 3D ワールドの不変の写し（M4-5b。描画器は {@code <scene-3d>} の項目をこれから描く）
 */
public record SceneSource(DisplayScene scene, PropertyTrees properties, Map<String, Keyframes> keyframes, float devicePixelRatio,
                          Scene3DSnapshots scene3d) {
    public SceneSource {
        java.util.Objects.requireNonNull(scene, "scene");
        java.util.Objects.requireNonNull(properties, "properties");
        keyframes = keyframes != null ? keyframes : Map.of();
        scene3d = scene3d != null ? scene3d : Scene3DSnapshots.EMPTY;
    }

    /**
     * 変形の木の時刻を {@code ms} に替えた値（描く時刻の値。M9-4 ⑥）。動いている値が無ければこの値のまま。シーン・スクロールの木・3D の写しは
     * 共有する。
     */
    public SceneSource at(long ms) {
        PropertyTrees p = properties.withTransform(properties.transform.at(ms));
        return p == properties ? this : new SceneSource(scene, p, keyframes, devicePixelRatio, scene3d);
    }

    /** 3D ワールドの無いフレーム。 */
    public SceneSource(DisplayScene scene, PropertyTrees properties, Map<String, Keyframes> keyframes, float devicePixelRatio) {
        this(scene, properties, keyframes, devicePixelRatio, Scene3DSnapshots.EMPTY);
    }
}
