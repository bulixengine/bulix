package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;

/**
 * 文書の部分木を貼った板（{@link PanelNodes}）。{@code number} は文書の要素の節の番号、{@code pixelsPerUnit} はワールドの長さ 1 に入る CSS px、
 * {@code width × height} は板の大きさ（CSS px。組む前と箱の無い間は 0）。板はノードの XY の面にあり、中心がノードの位置、表が +Z。
 */
public record PanelPart(int number, float pixelsPerUnit, int width, int height) implements NodePart, PanelFace { }
