package com.nishiyu.enderframelib.core.paint.model;

/**
 * 描く項目が持つ置換の中身の指定（M9-3B ②）。エンジンが箱の組み立てと項目の生成で解いた不変の値で、描画器・ホスト（{@code HostTextures}・
 * MOD の動画と 3D）が読む。以前は項目が属性の写しの文字列の表（{@code events}）を持ち、読み手が {@code media-loop}・{@code canvas-width}・
 * 3D の世界の番号などの名前で引いて文字列を解いていた。
 *
 * <p>中身の指定の無い項目（矩形・文字・枠・画像）は null。項目の命令の比較（{@code DrawOps#sameAs}）は値の等しさで照らす。</p>
 */
public sealed interface ItemContent permits VideoContent, CanvasContent, WorldContent, HostSceneContent {
}
