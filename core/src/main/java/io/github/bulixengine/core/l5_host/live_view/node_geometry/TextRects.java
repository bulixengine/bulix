package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.List;

/** 範囲の文字の矩形 {@code {x, y, w, h}}（行ごと。ビューポートの座標）を求める部品。行と文字の対応を持つ、入力の側が実装する。 */
public interface TextRects {
    List<float[]> rangeRects(HtmlNode start, int startOffset, HtmlNode end, int endOffset);
}
