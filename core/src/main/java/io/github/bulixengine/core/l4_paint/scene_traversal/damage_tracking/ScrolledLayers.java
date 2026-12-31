package io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * 1 フレームの、スクロール量の変わったコンテナの層と、その真の祖先の層（今のシーンの層の実体。BX-313F）: シーンの違い（{@link SceneDamage}）が
 * 書き、走査器が保つ層の中身の画素がスクロールで変わるか（{@link #within}）を引く。スクロールしたフレームだけ表を作る。フレームをまたいで値を
 * 持たない（{@link #clear}）。スレッドセーフではない。
 */
public final class ScrolledLayers {
    private Set<SceneLayer> at, in;

    ScrolledLayers() {
    }

    void clear() {
        if (at != null) {
            at.clear();
            in.clear();
        }
    }

    /** スクロール量の変わったコンテナ {@code l}（{@code inside} が偽）か、その真の祖先（真）を覚える。 */
    void mark(SceneLayer l, boolean inside) {
        if (at == null) {
            at = Collections.newSetFromMap(new IdentityHashMap<>());
            in = Collections.newSetFromMap(new IdentityHashMap<>());
        }
        (inside ? in : at).add(l);
    }

    /** 層 {@code l} の部分木の中でスクロール量が変わったか（{@code self} なら {@code l} 自身のスクロールも数え、偽なら子孫のコンテナだけ）。 */
    public boolean within(SceneLayer l, boolean self) {
        return at != null && (in.contains(l) || (self && at.contains(l)));
    }
}
