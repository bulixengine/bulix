package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;

/** ビューの部品（{@link DomEdits}・{@link Scene3DWorlds}）がビューへ求めること: 節を引く・点を当てる・描き直しを求める。部品はビューの型を知らない。 */
interface ViewNodes {
    HtmlNode rootNode();

    HtmlNode findNode(String nodeId);

    HtmlNode findInteractiveNode(String baseId);

    SceneHit hitTest(double pixelX, double pixelY);

    void requestRestyle();

    void requestRender();
}
