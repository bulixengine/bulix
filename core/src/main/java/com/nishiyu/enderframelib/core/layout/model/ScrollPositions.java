package com.nishiyu.enderframelib.core.layout.model;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

/**
 * 節ごとのスクロール量を読む口（M4-5a）。論理の側の書ける表 {@link ScrollState} と、描画の側へ渡す不変の写し {@link ScrollOffsets} が
 * 同じ口で読める（アンカーの追従のように両方の側が使う計算のため）。
 */
public interface ScrollPositions {
    float getScrollX(HtmlNode node);

    float getScrollY(HtmlNode node);
}
