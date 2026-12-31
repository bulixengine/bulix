package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;

/**
 * シーンをたどるときの、層 1 つの今のフレームの置き場所（BX-202）: 層・絶対位置（スクロール・sticky・アンカーの追従を足した後）・親と、
 * この層を置いた枠（親から受けた原点と最も近いスクロールのポート。{@link ScrollTree}）。
 *
 * <p>層は親相対・スクロール 0 で位置を持つので、たどる側が親から子の位置を {@link #child} で求める（式は {@link ScrollTree#place} の 1 つで、
 * 当たり判定・CSSOM の問いと同じ。BX-279）。描き直す範囲（{@code SceneDamage}）がシーンを直接たどるのに使う。記憶ではなく、1 回のたどりの間だけの値。</p>
 */
public final class PlacedLayer {
    public final SceneLayer layer;
    public final float x, y;
    private final PlacedLayer parent;
    /** 層の座標の原点（{@link ScrollTree#childOriginX}。行の中の層の断片と命令の基準）。 */
    public final float originX, originY;
    /** この層を置いた枠の最も近いポート。 */
    private final float portX, portY, portW, portH;
    /** 置く式の出力（1 回のたどりで根から共有する。たどりは 1 つのスレッドで、出力は読んですぐ写す）。 */
    private final float[] out3;
    /** この層を置いた枠の、祖先の基準の層の子の原点（{@link OofBases}。BX-313C）。 */
    private final OofBases bases;

    private PlacedLayer(SceneLayer layer, PlacedLayer parent, float x, float y,
                        float originX, float originY, float portX, float portY, float portW, float portH, float[] out3, OofBases bases) {
        this.layer = layer;
        this.parent = parent;
        this.x = x;
        this.y = y;
        this.originX = originX;
        this.originY = originY;
        this.portX = portX;
        this.portY = portY;
        this.portW = portW;
        this.portH = portH;
        this.out3 = out3;
        this.bases = bases;
    }

    /** 根の層（位置 0。根の枠のポートは {@code props} のビューポート）。 */
    public static PlacedLayer root(SceneLayer root, PropertyTrees props) {
        return new PlacedLayer(root, null, 0f, 0f, 0f, 0f, 0f, 0f, props.viewportW(), props.viewportH(), new float[3], null);
    }

    public PlacedLayer parent() {
        return parent;
    }

    /** 子の層 {@code c}（この層の子のチャンクの 1 つで、チャンクの位置が {@code (chunkX, chunkY)}）の置き場所。 */
    public PlacedLayer child(SceneLayer c, float chunkX, float chunkY, PropertyTrees props) {
        ScrollTree tree = props.scroll;
        float cox = tree.childOriginX(layer, x, originX), coy = tree.childOriginY(layer, y, originY);
        float px = ScrollTree.childPortX(layer, x, portX), py = ScrollTree.childPortY(layer, y, portY);
        float pw = ScrollTree.childPortW(layer, portW), ph = ScrollTree.childPortH(layer, portH);
        OofBases kb = OofBases.enter(layer, cox, coy, bases);
        tree.place(layer, x, y, cox, coy, px, py, pw, ph, chunkX, chunkY, c, kb, out3);
        return new PlacedLayer(c, this, out3[0], out3[1], cox + chunkX, coy + chunkY, px, py, pw, ph, out3, kb);
    }

    @Override
    public String toString() {
        return "PlacedLayer[" + layer + " @" + x + "," + y + "]";
    }
}
