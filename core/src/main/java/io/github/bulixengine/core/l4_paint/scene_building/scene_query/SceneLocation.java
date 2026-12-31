package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.box_tree.box_node.DomValues;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

/**
 * {@code DisplayScene} 上で {@code PropertyTrees}（スクロール・アンカー追従・sticky）を適用した
 * 1 要素の解決済み位置と節への参照。親参照や子リストを持たない純粋な値（BX-197）。
 *
 * <p>{@code originX/Y} と {@code portX/Y/W/H} は、この層を置いた枠（層の座標の原点と最も近いスクロールのポート。{@code ScrollTree}）。
 * 子の位置はこの枠から {@link SceneQuery#children} が求める（BX-279）。{@code bases} は同じ枠の祖先の基準の層の子の原点（{@link OofBases}。BX-313C）。</p>
 */
public record SceneLocation(
        SceneLayer layer,
        float x,
        float y,
        float originX,
        float originY,
        float portX,
        float portY,
        float portW,
        float portH,
        float stickyDy,
        OofBases bases
) {
    public HtmlNode node() { return layer.node(); }
    public int nodeId() { return layer.nodeId(); }
    public boolean anonymous() { return layer.anonymous(); }
    public float w() { return layer.w; }
    public float h() { return layer.h; }
    public float bT() { return layer.bT(); }
    public float bR() { return layer.bR(); }
    public float bB() { return layer.bB(); }
    public float bL() { return layer.bL(); }
    public float pT() { return layer.pT(); }
    public float pR() { return layer.pR(); }
    public float pB() { return layer.pB(); }
    public float pL() { return layer.pL(); }
    public float mT() { return layer.mT(); }
    public float mR() { return layer.mR(); }
    public float mB() { return layer.mB(); }
    public float mL() { return layer.mL(); }
    public Style style() { return layer.source().style(); }
    public Display display() { return layer.source().display(); }
    public float scrollWidth() { return layer.scrollWidth(); }
    public float scrollHeight() { return layer.scrollHeight(); }
    /** 部品の文字のベースライン（border-box の上端から。{@code LayerSource#textBaseline}。無ければ NaN）。 */
    public float textBaseline() { return layer.source().textBaseline(); }
    public boolean isScrollContainer() { return layer.isScrollContainer(); }
    public boolean hasUsedEdges() { return layer.hasUsedEdges(); }
    public boolean isCollapsedTable() { return layer.isCollapsedTable(); }
    public boolean displayNone() { return layer.displayNone(); }
    public DomValues values() { return layer.values(); }
}
