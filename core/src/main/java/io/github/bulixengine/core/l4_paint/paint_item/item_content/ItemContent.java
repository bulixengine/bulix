package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * 描く項目が持つ置換の中身の指定（BX-323B ②）。エンジンが箱の組み立てと項目の生成で解いた不変の値で、描画器・ホスト（{@code HostTextures}・
 * MOD の動画と 3D）が読む。以前は項目が属性の写しの文字列の表（{@code events}）を持ち、読み手が {@code media-loop}・{@code canvas-width}・
 * 3D の世界の番号などの名前で引いて文字列を解いていた。
 *
 * <p>エンジンが描いた画像の画素（{@link RasterImage}）と画像の切り出し（{@link ImageCrop}）も、描画器がホストの読み手を通さずに解く中身の
 * 指定として同じ欄で運ぶ。中身の指定の無い項目（矩形・文字・枠・URL の画像）は null。項目の命令の比較（{@code DrawOps#sameAs}）は値の等しさで照らす。</p>
 */
public sealed interface ItemContent permits VideoContent, CanvasContent, WorldContent, DrawnSceneContent, RasterImage, ImageCrop,
        StoredOrientation {
}
