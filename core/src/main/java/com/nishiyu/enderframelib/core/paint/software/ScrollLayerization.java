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
 * 値だけで決まるので、一から描いた描画器も同じ層割りになる。スレッドセーフではない。
 */
final class ScrollLayerization {
    private Layerization base, wanted;
    private List<SceneLayer> containers;

    /** シーン {@code scene} と動的な値 {@code p} の時刻 {@code now} の層割り（コンテナが無ければ変形の木の層割りのまま）。 */
    Layerization at(DisplayScene scene, PropertyTrees p, long now) {
        Layerization b = p.transform.layers().at(now);
        List<SceneLayer> c = ScrollLayering.scrolled(scene, p.scroll.offsets());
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
