package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;

/**
 * ビューの部品（{@link LiveDocument} とその {@link DomEdits}・{@link Scene3DWorlds}）がビューへ求めること: 節を引く・点を当てる・描き直しを求める・
 * CSSOM の問いに答える面を選ぶ。部品はビューの型を知らない。
 */
interface ViewNodes {
    HtmlNode rootNode();

    HtmlNode findNode(String nodeId);

    HtmlNode findInteractiveNode(String baseId);

    SceneHit hitTest(double pixelX, double pixelY);

    void requestRestyle();

    void requestRender();

    /** CSSOM の問いに答える面（問いのスレッドで選ぶ。M8-21）。 */
    BoxLayoutQuery.Frame queryFrame();
}
