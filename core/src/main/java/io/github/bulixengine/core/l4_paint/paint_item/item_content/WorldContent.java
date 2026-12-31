package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * 3D を映す窓（{@code <viewport-3d>}）の中身（BX-323B ②）。描画器は番号でフレームの写し（{@code Scene3DSnapshots}）から、映す世界とカメラを引く。
 * 拡張の描き手の場面（{@link DrawnSceneContent}）と違い、コアが描く。
 *
 * @param viewport 窓の番号（要素の節の番号）
 */
public record WorldContent(long viewport) implements ItemContent {
}
