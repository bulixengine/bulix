package io.github.bulixengine.core.l1_base.raster.image_decoding;

import io.github.bulixengine.core.l1_base.raster.Pixmap;

/**
 * 圧縮画像の頭（ヘッダ）だけから画素の寸法を読む（BX-290・決定 BZ。Chrome は復号の前に頭から寸法を読んで組み、画素の復号は後で行う）。
 * 画素は復号しないので、レイアウトが {@code <img>} の固有の大きさを決めるのに使える。対応は既定の復号器（{@link ImageDecoder}）が読める
 * PNG・GIF・JPEG・BMP。読めない・壊れている・{@link Pixmap#fits} の外の寸法は null（小さいファイルが巨大な寸法を名乗っても大きさにしない）。
 * JPEG の向き（EXIF）は回さない（復号器も回さない）。
 */
public final class ImageHeader {
    private ImageHeader() {}

    /** 寸法を探すのに要る頭の長さの目安（JPEG は EXIF の後ろに寸法の区切りがあるので長め）。これより短い頭でも読める形式はそのまま読む。 */
    public static final int HEAD_BYTES = 256 * 1024;

    /** {@code head}（画像の先頭のバイト列。全体でも頭だけでもよい）の寸法 {@code [w, h]}。分からなければ null。 */
    public static int[] size(byte[] head) {
        if (head == null || head.length < 10) return null;
        int[] s = png(head);
        if (s == null) s = gif(head);
        if (s == null) s = bmp(head);
        if (s == null) s = jpeg(head);
        return s != null && s[0] > 0 && s[1] > 0 && Pixmap.fits(s[0], s[1]) ? s : null;
    }

    private static int[] png(byte[] b) {
        // 署名 8 バイト、IHDR の長さ 4・型 4、幅 4・高さ 4（大きい桁から）
        if (b.length < 24 || (b[0] & 0xFF) != 0x89 || b[1] != 'P' || b[2] != 'N' || b[3] != 'G') return null;
        if (b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') return null;
        return new int[]{be32(b, 16), be32(b, 20)};
    }

    private static int[] gif(byte[] b) {
        // "GIF87a" / "GIF89a" の後の論理画面の幅・高さ（小さい桁から 2 バイトずつ）
        if (b[0] != 'G' || b[1] != 'I' || b[2] != 'F' || b[3] != '8') return null;
        return new int[]{le16(b, 6), le16(b, 8)};
    }

    private static int[] bmp(byte[] b) {
        // "BM"、情報ヘッダの長さ（14 から）が 12 なら 16 ビットの寸法、それ以外は 32 ビット（高さは負なら上から下）
        if (b.length < 26 || b[0] != 'B' || b[1] != 'M') return null;
        int info = le32(b, 14);
        if (info == 12) return new int[]{le16(b, 18), le16(b, 20)};
        return new int[]{le32(b, 18), Math.abs(le32(b, 22))};
    }

    private static int[] jpeg(byte[] b) {
        if ((b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) return null;
        int i = 2;
        while (i + 3 < b.length) {
            if ((b[i] & 0xFF) != 0xFF) return null; // 区切りの印でない（壊れている）
            int marker = b[i + 1] & 0xFF;
            if (marker == 0xFF) { // 詰め物の 0xFF
                i++;
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { // 長さを持たない区切り
                i += 2;
                continue;
            }
            if (marker == 0xD9 || marker == 0xDA) return null; // 画像の終わり・走査の始まりまでに寸法が無い
            int len = be16(b, i + 2);
            if (len < 2) return null;
            // 寸法の区切り SOF0〜SOF15（ハフマンの表 C4・算術符号の C8・CC を除く）: 長さ 2・精度 1・高さ 2・幅 2
            if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                if (i + 9 > b.length) return null;
                return new int[]{be16(b, i + 7), be16(b, i + 5)};
            }
            i += 2 + len;
        }
        return null;
    }

    private static int be16(byte[] b, int i) {
        return (b[i] & 0xFF) << 8 | (b[i + 1] & 0xFF);
    }

    private static int be32(byte[] b, int i) {
        return (b[i] & 0xFF) << 24 | (b[i + 1] & 0xFF) << 16 | (b[i + 2] & 0xFF) << 8 | (b[i + 3] & 0xFF);
    }

    private static int le16(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8;
    }

    private static int le32(byte[] b, int i) {
        return (b[i] & 0xFF) | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }
}
