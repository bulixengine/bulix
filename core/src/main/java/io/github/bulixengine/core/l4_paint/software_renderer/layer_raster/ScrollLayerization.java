package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering;

import java.util.List;

/**
 * 描画器ごとの、スクロールの中身の層を足した層割り（BX-313F。{@link Layerization#withScrollers}）の 1 層のメモ化: 変形の木の層割りの実体と、
 * スクロール量が 0 でないコンテナの層の列（実体）が前と同じ（{@code ==}）なら前に求めた値を使う（スクロールのフレームごとに求め直さない）。
 * 中身を続けて描けるかの絞り込み（{@link ScrollLayering#together(SceneLayer, List)}。シーンの兄弟を読む）は、シーンの根の実体と候補の列で同じく覚える。
 * 値だけで決まるので、一から描いた描画器も同じ層割りになる。スレッドセーフではない。
 */
final class ScrollLayerization {
    /** 前のシーンの根と、スクロール量が 0 でないコンテナの列 {@code scrolled}、そのうち中身を続けて描けるもの {@code together}。 */
    private record Flow(SceneLayer root, List<SceneLayer> scrolled, List<SceneLayer> together) {}

    /** 変形の木の層割り {@code base} に {@code containers} の中身の層を足したもの {@code wanted}。 */
    private record Added(Layerization base, List<SceneLayer> containers, Layerization wanted) {}

    /** 前に求めた値（足す層の無いシーンでは持たない: 前のシーンを残さない）。 */
    private Flow flow;
    private Added added;

    /** シーン {@code scene} と動的な値 {@code p} の時刻 {@code now} の層割り（コンテナが無ければ変形の木の層割りのまま）。 */
    Layerization at(DisplayScene scene, PropertyTrees p, double now) {
        Layerization b = p.transform.layers().at(now);
        List<SceneLayer> s = ScrollLayering.scrolled(scene, p.scroll.offsets());
        if (s.isEmpty()) {
            flow = null;
            added = null;
            return b;
        }
        if (flow == null || scene.root != flow.root || !same(s, flow.scrolled)) { // 中身を続けて描けるかはシーンの兄弟を読む（BX-313K）
            flow = new Flow(scene.root, s, ScrollLayering.together(scene.root, s));
        }
        List<SceneLayer> c = flow.together;
        if (c.isEmpty()) {
            added = null;
            return b;
        }
        if (added == null || b != added.base || !same(c, added.containers)) {
            added = new Added(b, c, Layerization.withScrollers(b, scene, p.transform.motion(), p.transform.unculled(), now, c));
        }
        return added.wanted;
    }

    private static boolean same(List<SceneLayer> a, List<SceneLayer> b) {
        if (a.size() != b.size()) return false;
        for (int k = 0; k < a.size(); k++) if (a.get(k) != b.get(k)) return false;
        return true;
    }
}
