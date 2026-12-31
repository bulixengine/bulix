package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;

/**
 * 要素 {@code <viewport-3d>} 1 つの窓: 要素と、窓の状態 {@link ViewportState} と、利用者へ見せる取っ手。要素の側が持つ（{@link HtmlNode#attachment}）
 * ので、要素を文書から外して戻しても同じ窓のままで、要素を手放せば一緒に集められる。
 */
public final class SceneViewport {
    /** この窓を作ったビュー（別のビューへ移した要素は、移した先で窓を作り直す）。 */
    final ViewNodes view;
    private final HtmlNode element;
    private final ViewportState state = new ViewportState();
    private Object facade;

    SceneViewport(ViewNodes view, HtmlNode element) {
        this.view = view;
        this.element = element;
    }

    public HtmlNode element() { return element; }

    public ViewportState state() { return state; }

    /** 公開の {@code Viewport3D} の実体（まだ作っていなければ null）。 */
    public Object facade() { return facade; }

    public void facade(Object facade) { this.facade = facade; }
}
