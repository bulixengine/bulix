package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.LayerMeasures;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

/**
 * シーンの補間（{@code @keyframes}・{@code transition}）が描き続けさせる時刻（BX-206B。表示項目の列を組まずに、層の描画命令から読む。
 * 以前はホストが描画器の準備した列を走査していた）。長さは層を作るときに補間を宣言した層の命令から求めて子から親へ集めた値
 * （{@link SceneLayer#motionMs}。BX-237B）で、シーンをたどらない（以前は補間を宣言した部分木の命令を全部読んでいた）。
 */
public final class SceneAnimations {
    private SceneAnimations() {}

    /**
     * シーン {@code scene} の補間を、時刻 {@code nowMs} から描き続ける終わりの時刻（無限に続くものがあれば {@code Double#POSITIVE_INFINITY}、無ければ
     * {@code nowMs}）。opacity・transform・色は描画側が補間するので、再レイアウトの後はその長さの間描き続ける。
     */
    public static double until(DisplayScene scene, double nowMs) {
        if (scene == null) return nowMs;
        SceneLayer root = scene.root;
        // 根の命令は宣言の印によらず読む（以前のたどりと同じ。子は宣言のある層だけが長さを持つ）
        int ms = Math.max(root.motionMs(), root.declaresMotion() ? 0 : LayerMeasures.ownMotionMs(root.ops(), null));
        if (ms == SceneLayer.MOTION_FOREVER) return Double.POSITIVE_INFINITY;
        return nowMs + ms;
    }
}
