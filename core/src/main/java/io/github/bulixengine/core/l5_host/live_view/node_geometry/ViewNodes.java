package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;

/**
 * ビューの部品（{@code LiveDocument} とその {@link DomEdits}・{@link Scene3DWorlds}）がビューへ求めること: 節を引く・点を当てる・描き直しを求める・
 * CSSOM の問いに答える面を選ぶ。部品はビューの型を知らない。
 */
public interface ViewNodes {
    HtmlNode rootNode();

    HtmlNode findNode(String nodeId);

    SceneHit hitTest(double pixelX, double pixelY);

    void requestRestyle();

    void requestRender();

    /** CSSOM の問いに答える面（問いのスレッドで選ぶ。BX-352）。 */
    BoxLayoutQuery.Frame queryFrame();
}
