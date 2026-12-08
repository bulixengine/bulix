package com.nishiyu.enderframelib.core.raster;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * ラスタライズした画像（インライン SVG・画像としての SVG）の置き場。表示項目の {@code raster:<key>} が指す先。
 *
 * 描画の項目は文字列しか持てないので、中身（{@link Pixmap}）はここに置き、キーで引く。
 * キーには内容と大きさが入り、置き場の 1 つは描いた持ち主（字を引いた書体の解決。M8-3）も覚えるので、同じキーで同じ持ち主なら
 * 同じ画素（版は変わらない）。持ち主が違えば描き直して版を上げる（書体の違う面が同じ SVG の字を前の面の書体で描いた画素を
 * 使い回さない）。古いものから捨てる。
 */
public final class RasterImageStore {

    public static final String PREFIX = "raster:";
    private static final int MAX_ENTRIES = 96;

    /** 置き場の 1 つ: 画素と、それを描いた持ち主（参照で比べる）。 */
    private record Slot(RasterImageEntry entry, Object owner) {}

    private static final Map<String, Slot> ENTRIES = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Slot> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    private RasterImageStore() {}

    /** キーが無いか、別の持ち主が描いたものなら {@code supplier} で作って置く（描き直しは版を上げる）。作れなければ null。 */
    public static synchronized RasterImageEntry getOrCreate(String key, Object owner, java.util.function.Supplier<Pixmap> supplier) {
        Slot s = ENTRIES.get(key);
        if (s != null && s.owner() == owner) return s.entry();
        Pixmap p = supplier.get();
        if (p == null) return null;
        RasterImageEntry e = new RasterImageEntry(p, s == null ? 1 : s.entry().version() + 1);
        ENTRIES.put(key, new Slot(e, owner));
        return e;
    }

    public static synchronized RasterImageEntry get(String key) {
        Slot s = ENTRIES.get(key);
        return s == null ? null : s.entry();
    }

    public static synchronized int size() {
        return ENTRIES.size();
    }

    public static synchronized void clear() {
        ENTRIES.clear();
    }

    /** 表示項目の {@code text} に入れる値。 */
    public static String src(String key) {
        return PREFIX + key;
    }

    public static boolean isRasterSrc(String src) {
        return src != null && src.startsWith(PREFIX);
    }

    public static String keyOf(String src) {
        return src.substring(PREFIX.length());
    }
}
