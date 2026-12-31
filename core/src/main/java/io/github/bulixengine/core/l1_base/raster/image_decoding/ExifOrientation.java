package io.github.bulixengine.core.l1_base.raster.image_decoding;

import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * 画像のファイルが持つ向き（EXIF の {@code Orientation}、タグ 0x0112。値 1〜8）を頭から読み、保存された画素をその向きに直す（CSS Images 3
 * §5.4 {@code image-orientation: from-image}。BX-323B ②）。読むのは JPEG の APP1 {@code Exif} と、PNG の画像の画素（{@code IDAT}）より前の
 * {@code eXIf} だけ（画素の後ろの {@code eXIf} は読まない。CSS Images 3 §4.1 の「後ろの EXIF は無視する」と WPT の exif-png）。
 *
 * <p>何が壊れていたか: 以前は向きを読まず、全ての画像を保存された向きのまま描き、固有の大きさも保存された幅と高さだった（縦に撮った写真が
 * 横に寝て、箱も横長になった）。</p>
 *
 * <p>値の意味（EXIF 2.3 §4.6.4）: 1 そのまま、2 左右反転、3 180°、4 上下反転、5 左上と右下の対角線で反転（転置）、6 時計回りに 90°、
 * 7 右上と左下の対角線で反転、8 反時計回りに 90°。5〜8 は幅と高さが入れ替わる。</p>
 */
public final class ExifOrientation {
    /** 向きの無い画像（そのまま）。 */
    public static final int NORMAL = 1;

    private ExifOrientation() {}

    /** 向き {@code o} が幅と高さを入れ替えるか（5〜8）。 */
    public static boolean swapsAxes(int o) {
        return o >= 5 && o <= 8;
    }

    /** {@code bytes}（画像の先頭。全体でも頭だけでもよい）の向き（1〜8）。読めない・持たない・範囲外の値は {@link #NORMAL}。 */
    public static int of(byte[] bytes) {
        if (bytes == null || bytes.length < 12) return NORMAL;
        int o = NORMAL;
        if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8) o = jpeg(bytes);
        else if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') o = png(bytes);
        return o >= 1 && o <= 8 ? o : NORMAL;
    }

    private static int jpeg(byte[] b) {
        int i = 2;
        while (i + 3 < b.length) {
            if ((b[i] & 0xFF) != 0xFF) return NORMAL;
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) return NORMAL; // 走査の始まりより後の EXIF は読まない
            int len = be16(b, i + 2);
            if (len < 2) return NORMAL;
            // APP1: "Exif\0\0" の後に TIFF の頭
            if (marker == 0xE1 && len >= 8 && i + 10 <= b.length && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i'
                    && b[i + 7] == 'f' && b[i + 8] == 0 && b[i + 9] == 0) {
                return tiff(b, i + 10, Math.min(b.length, i + 2 + len));
            }
            i += 2 + len;
        }
        return NORMAL;
    }

    private static int png(byte[] b) {
        int i = 8;
        while (i + 8 <= b.length) {
            long len = be32(b, i) & 0xFFFFFFFFL;
            int type = be32(b, i + 4);
            if (type == 0x49444154) return NORMAL; // "IDAT": 画素の後ろの eXIf は読まない
            if (type == 0x65584966) { // "eXIf"
                long end = Math.min(b.length, i + 8 + len);
                return tiff(b, i + 8, (int) end);
            }
            if (len > Integer.MAX_VALUE - 12 - i) return NORMAL;
            i += 12 + (int) len;
        }
        return NORMAL;
    }

    /** {@code [start, end)} の TIFF の頭（"II"/"MM"・42・IFD0 の位置）から IFD0 の向きのタグを読む。 */
    private static int tiff(byte[] b, int start, int end) {
        if (start + 8 > end) return NORMAL;
        boolean le;
        if (b[start] == 'I' && b[start + 1] == 'I') le = true;
        else if (b[start] == 'M' && b[start + 1] == 'M') le = false;
        else return NORMAL;
        if (u16(b, start + 2, le) != 42) return NORMAL;
        long ifd = u32(b, start + 4, le);
        if (ifd < 8 || start + ifd + 2 > end) return NORMAL;
        int at = start + (int) ifd;
        int count = u16(b, at, le);
        for (int k = 0; k < count; k++) {
            int e = at + 2 + k * 12;
            if (e + 12 > end) return NORMAL;
            if (u16(b, e, le) != 0x0112) continue;
            int type = u16(b, e + 2, le);
            if (type != 3 || u32(b, e + 4, le) < 1) return NORMAL; // SHORT が 1 つ（値は欄の頭の 2 バイト）
            return u16(b, e + 8, le);
        }
        return NORMAL;
    }

    /**
     * {@link #apply} の結果を {@code src} に持たせて使い回す（{@link Pixmap#derived}）: 同じ画素を描くビューと描画器の間で、直すのは 1 度だけ。
     */
    public static Pixmap upright(Pixmap src, int o) {
        return o <= NORMAL || o > 8 || src.width() <= 0 || src.height() <= 0 ? src : src.derived(o, p -> apply(p, o));
    }

    /**
     * 保存された画素 {@code src}（事前乗算）を向き {@code o} に直した新しい画素。{@link #NORMAL} なら {@code src} をそのまま返す。
     */
    public static Pixmap apply(Pixmap src, int o) {
        if (o <= NORMAL || o > 8 || src.width() <= 0 || src.height() <= 0) return src;
        int sw = src.width(), sh = src.height();
        boolean swap = swapsAxes(o);
        int dw = swap ? sh : sw, dh = swap ? sw : sh;
        Pixmap out = new Pixmap(dw, dh);
        int[] s = src.pixels(), d = out.pixels();
        for (int y = 0; y < dh; y++) {
            for (int x = 0; x < dw; x++) {
                // 表示の画素 (x, y) に来る保存の画素 (sx, sy)
                int sx, sy;
                switch (o) {
                    case 2 -> { sx = sw - 1 - x; sy = y; }
                    case 3 -> { sx = sw - 1 - x; sy = sh - 1 - y; }
                    case 4 -> { sx = x; sy = sh - 1 - y; }
                    case 5 -> { sx = y; sy = x; }
                    case 6 -> { sx = y; sy = sh - 1 - x; }
                    case 7 -> { sx = sw - 1 - y; sy = sh - 1 - x; }
                    default -> { sx = sw - 1 - y; sy = x; } // 8
                }
                d[y * dw + x] = s[sy * sw + sx];
            }
        }
        return out;
    }

    private static int be16(byte[] b, int i) {
        return (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
    }

    private static int be32(byte[] b, int i) {
        return (b[i] & 0xFF) << 24 | (b[i + 1] & 0xFF) << 16 | (b[i + 2] & 0xFF) << 8 | (b[i + 3] & 0xFF);
    }

    private static int u16(byte[] b, int i, boolean le) {
        return le ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 : be16(b, i);
    }

    private static long u32(byte[] b, int i, boolean le) {
        long v = le ? (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (long) (b[i + 3] & 0xFF) << 24
                : be32(b, i) & 0xFFFFFFFFL;
        return v & 0xFFFFFFFFL;
    }
}
