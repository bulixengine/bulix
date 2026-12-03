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
 * @param scene              シーン
 * @param properties         このフレームの property tree（今はスクロールの木: スクロール量とビューポート）
 * @param userOffsetsVersion 利用者の描画上の平行移動（{@code EngineView#setPaintOffset}）の版。変わったフレームは全面を描き直す
 * @param keyframes          シーンを組んだ文書のキーフレーム（列を組むときにアニメーションを引く。同じ実体なら組み方は同じ）
 * @param devicePixelRatio   シーンを組んだ装置の画素比
 * @param animations         シーンを組んだビューの補間の状態（M4-2a。ビューが持ち、描画は書き足して読む。以前はセッション ID で引くプロセス共有の表）
 * @param scene3d            このフレームの 3D ワールドの不変の写し（M4-5b。描画器は {@code <scene-3d>} の項目をこれから描く。以前はホストが渡す
 *                           ライブのワールドの引き当てを読んでいた）
 */
public record SceneSource(DisplayScene scene, PropertyTrees properties, int userOffsetsVersion,
                          Map<String, Keyframes> keyframes, float devicePixelRatio, AnimationStates animations, Scene3DSnapshots scene3d) {
    public SceneSource {
        java.util.Objects.requireNonNull(scene, "scene");
        java.util.Objects.requireNonNull(properties, "properties");
        java.util.Objects.requireNonNull(animations, "animations");
        keyframes = keyframes != null ? keyframes : Map.of();
        scene3d = scene3d != null ? scene3d : Scene3DSnapshots.EMPTY;
    }

    /** 3D ワールドの無いフレーム。 */
    public SceneSource(DisplayScene scene, PropertyTrees properties, int userOffsetsVersion, Map<String, Keyframes> keyframes,
                       float devicePixelRatio, AnimationStates animations) {
        this(scene, properties, userOffsetsVersion, keyframes, devicePixelRatio, animations, Scene3DSnapshots.EMPTY);
    }
}
