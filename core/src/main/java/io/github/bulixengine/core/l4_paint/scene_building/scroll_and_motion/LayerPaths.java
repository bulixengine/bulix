package io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneNodeSearch;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 保つ層の錨への根からの道（BX-313K）: 層割り（{@link Layerization}）が層を選ぶときに引いた、曲線を持たない層（スクロールの中身の層のコンテナ・
 * {@code will-change} の印の層）の根からの層と、それを含む親のチャンク。走査器は描く範囲の外でもこの道を飛ばさず、保つ層の錨へ毎フレーム届く。
 * 曲線の節の層の道は変形の木の値（{@link MovingLayers}）が持つので持たない（曲線が動いている間だけ層になる）。
 *
 * <p>以前は根の段の描き直す範囲が無く層の中だけが変わるフレーム（層の中で補間が終わり、論理の側が曲線を捨てた後）に、走査が層の錨を飛ばし、
 * 層の並びが変わったと見なした描き直しが層の中身を描かずに重ねたので、古い画素が残った。根の段の別の所だけが変わるフレームも、層の錨を飛ばして
 * 並びの違いから 2 度目の走査をしていた。</p>
 *
 * <p>値だけで決まる不変の値（層割りと同じく、層割りを作るときに 1 度だけ作る）。費用は層の数 × 道の長さ。</p>
 */
public final class LayerPaths {
    public static final LayerPaths NONE = new LayerPaths(new Path[0]);

    /** 根から層までの層と、それを含む親のチャンク（根は null）。 */
    record Path(SceneLayer[] layers, SceneChunk[] chunks) { }

    /** 保つ層ごとの道（曲線の節の層は null）。 */
    private final Path[] paths;
    private final Set<SceneLayer> layerSet = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<SceneChunk> chunkSet = Collections.newSetFromMap(new IdentityHashMap<>());

    LayerPaths(Path[] paths) {
        this.paths = paths;
        for (Path p : paths) {
            if (p == null) continue;
            Collections.addAll(layerSet, p.layers());
            for (SceneChunk c : p.chunks()) if (c != null) chunkSet.add(c);
        }
    }

    /** 層 {@code l} が保つ層の錨か、その祖先か。 */
    public boolean contains(SceneLayer l) {
        return !layerSet.isEmpty() && layerSet.contains(l);
    }

    /** チャンク {@code c} が保つ層の錨か、その祖先を含むか。 */
    public boolean contains(SceneChunk c) {
        return !chunkSet.isEmpty() && chunkSet.contains(c);
    }

    /**
     * シーンの根 {@code root} から層 {@code layer}（実体で探す）までの道。見つからなければ null。同じ番号の層が他にもあれば道が続くので、根で
     * 切る（費用は道の長さ。{@link SceneNodeSearch}）。
     */
    static Path pathTo(SceneLayer root, SceneLayer layer) {
        if (layer == root) return new Path(new SceneLayer[]{root}, new SceneChunk[1]); // ビューポートの中身の層のコンテナ（BX-356 ④）
        List<SceneLayer> up = new ArrayList<>();
        List<SceneChunk> in = new ArrayList<>();
        SceneNodeSearch.forEachToRoot(root, layer.nodeId(), false, null, (l, c) -> {
            up.add(l);
            in.add(c);
        });
        int at = 0, end;
        while (at < up.size() && up.get(at) != layer) at++;
        if (at == up.size()) return null;
        end = at;
        while (end < up.size() && up.get(end) != root) end++;
        if (end == up.size()) return null;
        SceneLayer[] ls = new SceneLayer[end - at + 1];
        SceneChunk[] cs = new SceneChunk[ls.length];
        for (int k = 0; k < ls.length; k++) { // 受け手は内から外へ渡すので逆にする
            ls[k] = up.get(end - k);
            cs[k] = in.get(end - k);
        }
        return new Path(ls, cs);
    }

    /** {@code keep} が真の層の道だけ（{@link Layerization} の部分の層割り）。 */
    LayerPaths subset(boolean[] keep) {
        List<Path> out = new ArrayList<>();
        for (int i = 0; i < keep.length; i++) if (keep[i]) out.add(paths[i]);
        return new LayerPaths(out.toArray(new Path[0]));
    }
}
