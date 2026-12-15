package com.nishiyu.enderframelib.core.paint.model;

/**
 * ビルトインの 3D ビューポート（{@code <scene-3d>}）が描く世界（M9-3B ②）。描画器は番号でフレームの 3D の写し（{@code Scene3DSnapshot}）を引く。
 * ホストの場面（{@link HostSceneContent}）と違い、コアが描く。ドラッグで回すか（{@code data-orbit}）は入力の側が要素から読む。
 *
 * @param world 世界の番号（要素の節の番号）
 */
public record WorldContent(long world) implements ItemContent {
}
