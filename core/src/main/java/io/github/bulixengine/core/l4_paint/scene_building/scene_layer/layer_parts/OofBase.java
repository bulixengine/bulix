package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

/**
 * 通した流れの外の層の位置の基準（BX-313C。計画書 §3.5 BX-313C の Transform・Scroll の参照）: 層を置いた包含ブロックの層（{@code placer}。流れの外の断片を
 * 持つ断片の箱）と、その層の子の座標での層の位置 {@code (x, y)}。
 *
 * <p>流れの外の層は描く順の親（道の上の重ねの文脈）の子に置くが、位置は包含ブロックに従う。間の層がスクロール・sticky で動くときは、描く順の親からの
 * 位置では表せないので、層を置く式（{@code ScrollTree#place}）がこの基準から求める: 置いた層の子の原点（たどる側が {@code OofBases} で渡す）に
 * {@code (x, y)} を足す。以前は間のスクロールコンテナを列にして量を戻し（{@code AnchorScroll#undone}）、sticky は道を止めた。</p>
 */
public record OofBase(BoxNode placer, float x, float y) {
    boolean same(OofBase o) {
        return o != null && o.placer == placer && Float.compare(o.x, x) == 0
                && Float.compare(o.y, y) == 0;
    }
}
