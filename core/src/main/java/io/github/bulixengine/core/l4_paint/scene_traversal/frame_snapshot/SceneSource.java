package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;

import java.util.Map;

/**
 * フレームのシーンと、その時の動的な値・組み方の入力（BX-217。BX-205 からフレームの値 {@link RenderFrame} の一部）。描画器はこれから
 * 描き直す範囲（{@code SceneDamage}）を求め、走査器（{@code SceneWalker}）が描くときにシーンをたどる（BX-206B。保持層にできるスクロール
 * コンテナの中身は、たどりの入れ子で決まる）。
 *
 * <p>論理の側がフレームを確定するたびに作る値で（BX-273）、前のフレームの組と照らして使い回さない。読み手は中の値を {@code ==} で比べる。
 * 利用者の平行移動は {@link RenderFrame#offsets} の不変の表で渡す（BX-273 で版の数の欄を消した）。</p>
 *
 * @param scene            シーン
 * @param properties       このフレームの property tree（スクロールの木・変形の木）
 * @param keyframes        シーンを組んだ文書のキーフレーム（列を組むときにアニメーションを引く。同じ実体なら組み方は同じ）
 * @param devicePixelRatio シーンを組んだ装置の画素比
 * @param scene3d          このフレームの 3D の窓の不変の写し（BX-248B。描画器は {@code <viewport-3d>} の項目をこれから描く）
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
     * 変形とスクロールの木の時刻を {@code ms} に替えた値（描く時刻の値。BX-329 ⑥・BX-371 ①）。動いている値が無ければこの値のまま。シーンと 3D の写しは
     * 共有する。
     */
    public SceneSource at(double ms) {
        PropertyTrees p = properties.at(ms);
        return p == properties ? this : new SceneSource(scene, p, keyframes, devicePixelRatio, scene3d);
    }

    /** 3D ワールドの無いフレーム。 */
    public SceneSource(DisplayScene scene, PropertyTrees properties, Map<String, Keyframes> keyframes, float devicePixelRatio) {
        this(scene, properties, keyframes, devicePixelRatio, Scene3DSnapshots.EMPTY);
    }
}
