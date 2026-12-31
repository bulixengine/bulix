package io.github.bulixengine.core.l3_layout.scroll_and_viewport;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 節ごとのスクロール量を読む口（BX-248A）。論理の側の書ける表 {@code ScrollState} と、描画の側へ渡す不変の写し {@link ScrollOffsets} が
 * 同じ口で読める（アンカーの追従のように両方の側が使う計算のため）。
 */
public interface ScrollPositions {
    float getScrollX(HtmlNode node);

    float getScrollY(HtmlNode node);
}
