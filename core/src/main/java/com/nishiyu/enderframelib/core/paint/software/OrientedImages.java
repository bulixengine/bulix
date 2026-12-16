package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.ExifOrientation;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * ファイルの向き（EXIF）を持つ画像を、向きを直した画素にして使い回す（{@code image-orientation: from-image}。CSS Images 3 §5.4。M9-3B ②）。
 * 描画器 1 つが持つ（プロセスに 1 つの表ではない）。直した画素は同じインスタンスを返すので、GPU のテクスチャも同一性で引ける。元の画素が
 * 書き換わった（{@link Pixmap#version()} が進んだ）ら作り直す。
 */
final class OrientedImages {
    private record Entry(int version, ImageProvider.Image image) {}

    private final Map<Pixmap, Entry> cache = new WeakHashMap<>();

    /**
     * {@code src} を向きに直した画像（固有の大きさも 5〜8 の向きでは幅と高さを入れ替える）。向きを持たない・{@code src} が null なら
     * {@code src} のまま。
     */
    ImageProvider.Image of(ImageProvider.Image src) {
        if (src == null || src.orientation() == ExifOrientation.NORMAL) return src;
        Pixmap pm = src.pixmap();
        Entry e = cache.get(pm);
        if (e != null && e.version() == pm.version()) return e.image();
        boolean swap = ExifOrientation.swapsAxes(src.orientation());
        ImageProvider.Image out = new ImageProvider.Image(ExifOrientation.apply(pm, src.orientation()),
                swap ? src.cssH() : src.cssW(), swap ? src.cssW() : src.cssH());
        cache.put(pm, new Entry(pm.version(), out));
        return out;
    }
}
