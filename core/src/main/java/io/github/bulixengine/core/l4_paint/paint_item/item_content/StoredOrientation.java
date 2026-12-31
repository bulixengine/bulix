package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * URL の画像の項目を、ファイルに保存された向きのまま描く印（{@code image-orientation: none}。CSS Images 3 §5.4。BX-323B ②）。中身の指定の
 * 無い URL の画像は、描画器がファイルの向き（EXIF）に直して描く（{@code from-image}。初期値）。切り出し（{@link ImageCrop}）は自分の欄で持つ。
 */
public enum StoredOrientation implements ItemContent {
    INSTANCE
}
