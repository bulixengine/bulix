package com.nishiyu.enderframelib.core.paint.resource;


import com.nishiyu.enderframelib.core.paint.model.ImageCrop;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 画像の切り出し（{@link ImageCrop}。9-slice の区画）を元の画像から作る。切り出した {@link Pixmap} は元の画素ごとに使い回す（GPU の
 * テクスチャが同一性で引けるように）。
 */
public final class CropImages {
    private CropImages() {}

    private static final Map<Pixmap, Map<ImageCrop, ImageProvider.Image>> CACHE = new WeakHashMap<>();

    /**
     * {@code crop} の範囲を元の画像 {@code source} から切り出す。範囲が画像の外なら・元の画像が無ければ null。
     * 同じ元画素・同じ範囲なら同じインスタンスを返す。
     */
    public static synchronized ImageProvider.Image crop(ImageCrop crop, ImageProvider.Image source) {
        if (source == null) return null;
        Pixmap pm = source.pixmap();
        int x = crop.x(), y = crop.y(), w = crop.width(), h = crop.height();
        if (x + w > pm.width() || y + h > pm.height()) return null;
        Map<ImageCrop, ImageProvider.Image> per = CACHE.computeIfAbsent(pm, k -> new java.util.HashMap<>());
        ImageProvider.Image hit = per.get(crop);
        if (hit != null) return hit;
        Pixmap out = new Pixmap(w, h);
        int[] src = pm.pixels(), dst = out.pixels();
        for (int row = 0; row < h; row++) System.arraycopy(src, (y + row) * pm.width() + x, dst, row * w, w);
        // CSS px の固有の大きさは、元の画素と CSS px の比のまま
        float kx = source.cssW() > 0 ? source.cssW() / pm.width() : 1f, ky = source.cssH() > 0 ? source.cssH() / pm.height() : 1f;
        ImageProvider.Image img = new ImageProvider.Image(out, w * kx, h * ky);
        per.put(crop, img);
        return img;
    }
}
