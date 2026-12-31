package io.github.bulixengine.core.l1_base.raster.awt_decoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * 白黒の画像は、標本の値がそのまま明るさになる（BX-402）。
 *
 * <p>何が壊れていたか: 8・16 bit の白黒の PNG・JPEG が明るくなった（61 が 134、128 が 188）。{@code BufferedImage#getRGB} は JDK の白黒の色空間を
 * 線形とみなし、sRGB へ変換する。画像の標本は、もう sRGB の値になっている。</p>
 */
class GrayImageBrightnessTest {
    private static final int[] LEVELS = {0, 1, 16, 61, 128, 200, 254, 255};

    @Test
    void eightAndSixteenBitGrayKeepTheirLevels() throws IOException {
        for (int g : LEVELS) {
            assertPixels("8 bit " + g, 0xFF000000 | g * 0x010101, png(8, 0, row(8, g), null));
            assertPixels("16 bit " + g, 0xFF000000 | g * 0x010101, png(16, 0, row(8, g, g), null));
            for (int a : new int[]{0, 1, 128, 255}) {
                assertPixels("8 bit " + g + " 透明度 " + a, a << 24 | g * 0x010101, png(8, 4, row(8, g, a), null));
                assertPixels("16 bit " + g + " 透明度 " + a, a << 24 | g * 0x010101, png(16, 4, row(8, g, g, a, a), null));
            }
        }
    }

    @Test
    void packedGrayAndOtherColorTypesStayTheSame() throws IOException {
        assertPixels("1 bit", 0xFFFFFFFF, png(1, 0, row(1, 0xFF), null));
        assertPixels("2 bit", 0xFF555555, png(2, 0, row(2, 0x55), null));
        assertPixels("4 bit", 0xFF444444, png(4, 0, row(4, 0x44), null));
        assertPixels("8 bit、別の値を透明にする tRNS", 0xFF3D3D3D, png(8, 0, row(8, 61), new byte[]{0, 5}));
        assertPixels("色 8 bit", 0xFF3D3D3D, png(8, 2, row(8, 61, 61, 61), null));
        assertPixels("色と透明度 8 bit", 0x803D3D3D, png(8, 6, row(8, 61, 61, 61, 128), null));
    }

    /** 行と列ごとに値の違う画像（読み出しの行の幅・列の取り違えが見える）。 */
    @Test
    void everyPixelLandsInItsPlace() throws IOException {
        byte[] rows = new byte[8 * 8];
        int[] want = new int[8 * 8];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = (byte) (i * 4 + 1);
            want[i] = 0xFF000000 | (i * 4 + 1) * 0x010101;
        }
        assertArrayEquals(want, decode(png(8, 0, rows, null)));
    }

    @Test
    void aGrayJpegKeepsItsLevel() throws IOException {
        for (int g : LEVELS) {
            BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY);
            Arrays.fill(((DataBufferByte) img.getRaster().getDataBuffer()).getData(), (byte) g);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "jpg", out);
            for (int p : decode(out.toByteArray())) assertEquals(g, p & 255, 1, "JPEG " + g); // JPEG の丸めの分
        }
    }

    /** 別の色空間の白黒（色のプロファイルの付いた画像）は、これまでどおり変換する。 */
    @Test
    void otherColorSpacesAreStillConverted() {
        ColorSpace linear = ColorSpace.getInstance(ColorSpace.CS_LINEAR_RGB);
        ComponentColorModel model = new ComponentColorModel(linear, false, false, ComponentColorModel.OPAQUE, DataBuffer.TYPE_BYTE);
        BufferedImage img = new BufferedImage(model, model.createCompatibleWritableRaster(2, 2), false, null);
        img.getRaster().setPixels(0, 0, 2, 2, new int[]{61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61, 61});
        assertArrayEquals(img.getRGB(0, 0, 2, 2, null, 0, 2), AwtImageDecoder.argb(img));
    }

    private static void assertPixels(String what, int argb, byte[] image) throws IOException {
        int[] want = new int[8 * 8];
        Arrays.fill(want, argb);
        int[] got = decode(image);
        assertEquals(Integer.toHexString(argb), Integer.toHexString(got[0]), what);
        assertArrayEquals(want, got, what);
    }

    private static int[] decode(byte[] image) throws IOException {
        DecodedBitmap bitmap = ImageDecoder.standard().decode(image);
        assertNotNull(bitmap);
        return bitmap.argb();
    }

    /** 8×8 の PNG。{@code rows} が 1 行の分だけなら、全ての行に使う。 */
    private static byte[] png(int bits, int type, byte[] rows, byte[] trns) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(), head = new ByteArrayOutputStream(), data = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes), h = new DataOutputStream(head);
        out.write(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10});
        h.writeInt(8);
        h.writeInt(8);
        h.write(new byte[]{(byte) bits, (byte) type, 0, 0, 0});
        chunk(out, "IHDR", head.toByteArray());
        if (trns != null) chunk(out, "tRNS", trns);
        int stride = bits * switch (type) { case 2 -> 3; case 4 -> 2; case 6 -> 4; default -> 1; };
        try (DeflaterOutputStream z = new DeflaterOutputStream(data)) {
            for (int y = 0; y < 8; y++) {
                z.write(0);
                z.write(rows, rows.length == stride ? 0 : y * stride, stride);
            }
        }
        chunk(out, "IDAT", data.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return bytes.toByteArray();
    }

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        out.writeInt(data.length);
        out.write(name);
        out.write(data);
        out.writeInt((int) crc.getValue());
    }

    /** {@code n} 回くり返したバイトの並び。 */
    private static byte[] row(int n, int... pixel) {
        byte[] out = new byte[n * pixel.length];
        for (int i = 0; i < out.length; i++) out[i] = (byte) pixel[i % pixel.length];
        return out;
    }
}
