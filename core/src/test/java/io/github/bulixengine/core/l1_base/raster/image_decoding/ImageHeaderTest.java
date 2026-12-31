package io.github.bulixengine.core.l1_base.raster.image_decoding;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** BX-290: 画像の頭だけから寸法を読む（画素を復号せずに {@code <img>} の固有の大きさを決める。決定 BZ）。 */
class ImageHeaderTest {

    static byte[] encode(String format, int w, int h) throws IOException {
        BufferedImage img = new BufferedImage(w, h, format.equals("png") ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, format, out);
        return out.toByteArray();
    }

    @Test
    void readsTheSizeOfEveryFormatTheDecoderReads() throws IOException {
        for (String format : new String[]{"png", "gif", "jpeg", "bmp"}) {
            assertArrayEquals(new int[]{37, 21}, ImageHeader.size(encode(format, 37, 21)), format);
        }
    }

    @Test
    void readsTheJpegSizeAfterOtherSegmentsAndFromAHeadOnly() throws IOException {
        byte[] jpeg = encode("jpeg", 300, 7);
        // SOI の後に 1,000 バイトの APP1（EXIF の代わり）を挟む: 寸法の区切りはその後ろ
        byte[] app1 = new byte[4 + 1000];
        app1[0] = (byte) 0xFF;
        app1[1] = (byte) 0xE1;
        app1[2] = (byte) ((1002 >> 8) & 0xFF);
        app1[3] = (byte) (1002 & 0xFF);
        byte[] withExif = new byte[jpeg.length + app1.length];
        System.arraycopy(jpeg, 0, withExif, 0, 2);
        System.arraycopy(app1, 0, withExif, 2, app1.length);
        System.arraycopy(jpeg, 2, withExif, 2 + app1.length, jpeg.length - 2);
        assertArrayEquals(new int[]{300, 7}, ImageHeader.size(withExif));
        byte[] png = encode("png", 5, 9);
        assertArrayEquals(new int[]{5, 9}, ImageHeader.size(Arrays.copyOf(png, 24)), "PNG は頭の 24 バイトで足りる");
    }

    @Test
    void unknownBrokenAndOversizedHeadersAreNull() throws IOException {
        assertNull(ImageHeader.size(null));
        assertNull(ImageHeader.size("<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes()), "SVG は頭から読まない");
        assertNull(ImageHeader.size(Arrays.copyOf(encode("png", 5, 9), 12)), "IHDR まで届かない");
        byte[] png = encode("png", 5, 9);
        png[16] = 0x7F; // 幅 2,130,706,437: Pixmap#fits の外（小さいファイルが巨大な寸法を名乗る）
        assertNull(ImageHeader.size(png));
        byte[] jpeg = encode("jpeg", 8, 8);
        assertNull(ImageHeader.size(Arrays.copyOf(jpeg, 20)), "寸法の区切りまで届かない JPEG");
    }
}
