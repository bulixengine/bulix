package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.paint.scene.ScrollLayering;

import java.util.List;

/**
 * 描画器ごとの、スクロールの中身の層を足した層割り（M9-2F。{@link Layerization#withScrollers}）の 1 層のメモ化: 変形の木の層割りの実体と、
 * スクロール量が 0 でないコンテナの層の列（実体）が前と同じ（{@code ==}）なら前に求めた値を使う（スクロールのフレームごとに求め直さない）。
 * 中身を続けて描けるかの絞り込み（{@link ScrollLayering#together(SceneLayer, List)}。シーンの兄弟を読む）は、シーンの根の実体と候補の列で同じく覚える。
 * 値だけで決まるので、一から描いた描画器も同じ層割りになる。スレッドセーフではない。
 */
final class ScrollLayerization {
    private Layerization base, wanted;
    private List<SceneLayer> containers, scrolled, together;
    private SceneLayer root;

    /** シーン {@code scene} と動的な値 {@code p} の時刻 {@code now} の層割り（コンテナが無ければ変形の木の層割りのまま）。 */
    Layerization at(DisplayScene scene, PropertyTrees p, long now) {
        Layerization b = p.transform.layers().at(now);
        List<SceneLayer> s = ScrollLayering.scrolled(scene, p.scroll.offsets());
        if (s.isEmpty()) return b;
        if (scene.root != root || !same(s, scrolled)) { // 中身を続けて描けるかはシーンの兄弟を読む（M9-2K）
            together = ScrollLayering.together(scene.root, s);
            root = scene.root;
            scrolled = s;
        }
        List<SceneLayer> c = together;
        if (c.isEmpty()) return b;
        if (b != base || !same(c, containers)) {
            wanted = Layerization.withScrollers(b, scene, p.transform.motion(), p.transform.unculled(), now, c);
            base = b;
            containers = c;
        }
        return wanted;
    }

    private static boolean same(List<SceneLayer> a, List<SceneLayer> b) {
        if (b == null || a.size() != b.size()) return false;
        for (int k = 0; k < a.size(); k++) if (a.get(k) != b.get(k)) return false;
        return true;
    }
}
