package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.model.ImageRepeat;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 画像を格子に並べた 1 枚（{@link ImageRepeat}。敷き詰めの背景・マスクの層。M9-3B）を、元の画素ごとに作って使い回す。描画器 1 つが
 * 持つ（プロセスに 1 つの表ではない）。並べた画素は同じインスタンスを返すので、GPU のテクスチャも同一性で引ける。元の画素が書き換わった
 * （{@link Pixmap#version()} が進んだ）ら作り直す。
 */
final class RepeatedImages {
    /** 元の画素 1 つあたりに覚える並べ方の数（大きさが動く箱でも表が膨らまない）。 */
    private static final int PER_SOURCE = 8;

    private record Entry(int x, int y, int version, ImageProvider.Image image) {}

    private final Map<Pixmap, List<Entry>> cache = new WeakHashMap<>();

    /** {@code src} を横 {@code r.x()}・縦 {@code r.y()} 枚並べた画像（固有の大きさも並べた分）。作れなければ（大きすぎる）null。 */
    ImageProvider.Image of(ImageProvider.Image src, ImageRepeat r) {
        if (r.x() == 1 && r.y() == 1) return src;
        Pixmap pm = src.pixmap();
        int sw = pm.width(), sh = pm.height();
        long w = (long) sw * r.x(), h = (long) sh * r.y();
        if (w > Integer.MAX_VALUE || h > Integer.MAX_VALUE || !Pixmap.fits((int) w, (int) h)) return null;
        List<Entry> list = cache.computeIfAbsent(pm, k -> new ArrayList<>(2));
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            if (e.x() == r.x() && e.y() == r.y()) {
                if (e.version() == pm.version()) return e.image();
                list.remove(i);
                break;
            }
        }
        Pixmap out = new Pixmap((int) w, (int) h);
        int[] s = pm.pixels(), d = out.pixels();
        int ow = (int) w;
        for (int ty = 0; ty < r.y(); ty++) {
            for (int y = 0; y < sh; y++) {
                int row = (ty * sh + y) * ow;
                for (int tx = 0; tx < r.x(); tx++) System.arraycopy(s, y * sw, d, row + tx * sw, sw);
            }
        }
        ImageProvider.Image img = new ImageProvider.Image(out, src.cssW() * r.x(), src.cssH() * r.y());
        if (list.size() >= PER_SOURCE) list.remove(0);
        list.add(new Entry(r.x(), r.y(), pm.version(), img));
        return img;
    }
}
