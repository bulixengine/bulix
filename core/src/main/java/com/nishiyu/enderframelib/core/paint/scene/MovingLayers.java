package com.nishiyu.enderframelib.core.paint.scene;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * いま補間・アニメーションが動いている節の層と、そこから根までの層・それを含むチャンク（M3b-4.26。計画書 §1.4 決定 Y）。
 * 描くフレームのカリングと当たり判定の絞り込みは、包含矩形が描く位置を表さないこれらの層・チャンクを飛ばさない（宣言だけの補間では外さない）。
 *
 * <p>フレームごと（当たり判定は問いごと）に、動いている節の番号からシーンの索引（{@link ScenePaths}）で引いて作る。費用は動いている節の数 ×
 * 深さに比例し、文書の大きさに比例しない（索引はシーンの実体ごとに 1 度作る）。</p>
 */
public final class MovingLayers {
    public static final MovingLayers NONE = new MovingLayers(Set.of(), Set.of());

    private final Set<SceneLayer> layers;
    private final Set<SceneChunk> chunks;

    private MovingLayers(Set<SceneLayer> layers, Set<SceneChunk> chunks) {
        this.layers = layers;
        this.chunks = chunks;
    }

    /** シーン {@code scene} の、節 {@code nodes}（先頭の {@code n} 個）の層から根まで。節が無ければ {@link #NONE}。 */
    public static MovingLayers of(DisplayScene scene, int[] nodes, int n) {
        if (scene == null || nodes == null || n <= 0) return NONE;
        Set<SceneLayer> ls = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<SceneChunk> cs = Collections.newSetFromMap(new IdentityHashMap<>());
        ScenePaths paths = scene.paths();
        for (int i = 0; i < n; i++) {
            paths.forEachToRoot(nodes[i], false, ls, (l, in) -> {
                if (in != null) cs.add(in);
            });
        }
        return ls.isEmpty() ? NONE : new MovingLayers(ls, cs);
    }

    public boolean isEmpty() {
        return layers.isEmpty();
    }

    /** 層 {@code l} が動いている節の層か、その祖先か。 */
    public boolean contains(SceneLayer l) {
        return !layers.isEmpty() && layers.contains(l);
    }

    /** チャンク {@code c} が動いている節の層か、その祖先を含むか。 */
    public boolean contains(SceneChunk c) {
        return !chunks.isEmpty() && chunks.contains(c);
    }
}
