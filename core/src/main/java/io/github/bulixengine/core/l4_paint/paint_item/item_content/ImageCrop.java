package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * 画像の一部を切り出して描く範囲（{@code border-image} の 9 つの区画。BX-323B ②）。項目の文字は元の画像の URL のままで、描画器が元の画像を
 * 引いてから切り出す（元の画素ごとに使い回す）。
 *
 * <p>何が壊れていたか: 以前は項目の文字に {@code crop:<x>,<y>,<w>,<h>|<URL>} を書き、既定の画像の読み手が描くたびに区切り直した。項目ごとに
 * 読み手を差し替えるホスト（MOD）はこの形を知らず、{@code crop:} を資源の名前として引いて枠画像を描かなかった。</p>
 *
 * @param x      元の画像の左端からの画素
 * @param y      上端からの画素
 * @param width  幅（画素。1 以上）
 * @param height 高さ（画素。1 以上）
 * @param stored 元の画像をファイルに保存された向きのまま切るか（{@code image-orientation: none}）。false ならファイルの向き（EXIF）に直した
 *               画像から切る（範囲も直した画像の画素。BX-323B ②）
 */
public record ImageCrop(int x, int y, int width, int height, boolean stored) implements ItemContent {
    public ImageCrop {
        if (x < 0 || y < 0 || width < 1 || height < 1) {
            throw new IllegalArgumentException("切り出しの範囲が不正: " + x + "," + y + " " + width + "x" + height);
        }
    }

    /** 向きを直した画像から切る。 */
    public ImageCrop(int x, int y, int width, int height) {
        this(x, y, width, height, false);
    }
}
