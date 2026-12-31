package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageCrop;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * 画像の切り出し（{@link ImageCrop}。9-slice の区画）を元の画像から作る。切り出した画素は元の画素が持ち（{@link Pixmap#derived}）、同じ元の
 * 同じ範囲なら使い回す（GPU のテクスチャが引けるように）。元の画素を手放せば一緒に手放す。
 */
public final class CropImages {
    private CropImages() {}

    /**
     * {@code crop} の範囲を元の画像 {@code source} から切り出す。範囲が画像の外なら・元の画像が無ければ null。
     * 同じ元画素・同じ範囲なら同じ画素の面を返す。
     */
    public static ImageProvider.Image crop(ImageCrop crop, ImageProvider.Image source) {
        if (source == null) return null;
        Pixmap pm = source.pixmap();
        int x = crop.x(), y = crop.y(), w = crop.width(), h = crop.height();
        if (x + w > pm.width() || y + h > pm.height()) return null;
        Pixmap part = pm.derived(crop, whole -> cut(whole, x, y, w, h));
        // CSS px の固有の大きさは、元の画素と CSS px の比のまま
        float kx = source.cssW() > 0 ? source.cssW() / pm.width() : 1f, ky = source.cssH() > 0 ? source.cssH() / pm.height() : 1f;
        return new ImageProvider.Image(part, w * kx, h * ky);
    }

    private static Pixmap cut(Pixmap pm, int x, int y, int w, int h) {
        Pixmap out = new Pixmap(w, h);
        int[] src = pm.pixels(), dst = out.pixels();
        for (int row = 0; row < h; row++) System.arraycopy(src, (y + row) * pm.width() + x, dst, row * w, w);
        return out;
    }
}
