package io.github.bulixengine.core.paint.model;

/**
 * ビルトインの 3D ビューポート（{@code <scene-3d>}）が描く世界（M9-3B ②）。描画器は番号でフレームの 3D の写し（{@code Scene3DSnapshot}）を引く。
 * 拡張の描き手の場面（{@link DrawnSceneContent}）と違い、コアが描く。ドラッグで回すか（{@code data-orbit}）は入力の側が要素から読む。
 *
 * @param world 世界の番号（要素の節の番号）
 */
public record WorldContent(long world) implements ItemContent {
}
