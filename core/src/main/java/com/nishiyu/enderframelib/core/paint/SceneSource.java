package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.DynamicSceneState;

import java.util.Map;

/**
 * フレームのシーンと、その時の動的な値・組み方の入力（M3b-4b-4a。M3b-4c-2a からフレームの値 {@link RenderFrame} の一部）。描画器はこれから
 * 描き直す範囲（{@link SceneDamage}）を求め、走査器（{@link SceneWalker}）が描くときにシーンをたどる（M3b-4.24b。保持層にできるスクロール
 * コンテナの中身は、たどりの入れ子で決まる）。
 *
 * @param scene              シーン
 * @param dynamic            今のスクロール量とビューポート
 * @param userOffsetsVersion 利用者の描画上の平行移動（{@code EngineView#setPaintOffset}）の版。変わったフレームは全面を描き直す
 * @param keyframes          シーンを組んだ文書のキーフレーム（列を組むときにアニメーションを引く。同じ実体なら組み方は同じ）
 * @param devicePixelRatio   シーンを組んだ装置の画素比
 * @param animations         シーンを組んだビューの補間の状態（M4-2a。ビューが持ち、描画は書き足して読む。以前はセッション ID で引くプロセス共有の表）
 */
public record SceneSource(DisplayScene scene, DynamicSceneState dynamic, int userOffsetsVersion,
                          Map<String, Keyframes> keyframes, float devicePixelRatio, AnimationStates animations) {
    public SceneSource {
        java.util.Objects.requireNonNull(scene, "scene");
        java.util.Objects.requireNonNull(dynamic, "dynamic");
        java.util.Objects.requireNonNull(animations, "animations");
        keyframes = keyframes != null ? keyframes : Map.of();
    }
}
