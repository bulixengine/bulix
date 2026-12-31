package io.github.bulixengine.core.l1_base.raster.awt_decoder;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.raster.image_decoding.DecodedBitmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * 画像は復号の前にヘッダの寸法を確かめる（BX-263 ⑤・決定 BO）。以前の {@code AwtImageDecoder#decode} は {@code ImageIO.read} を直接呼び、
 * 小さいファイルが巨大な寸法を名乗ると、{@link Pixmap} の上限で断る前に画素の面を確保した（数百 MB。上限の判定の前にメモリが尽きる）。
 */
class ImageHeaderLimitTest {

    private static final com.sun.management.ThreadMXBean MX =
            (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
    /** 断るまでに許す確保（ヘッダの解析と読み手の準備だけ。画素の面は数十 MB 以上になる）。 */
    private static final long SMALL = 8L * 1024 * 1024;

    private static void chunk(DataOutputStream out, String type, byte[] data) throws IOException {
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.writeInt(data.length);
        out.write(t);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(t);
        crc.update(data);
        out.writeInt((int) crc.getValue());
    }

    /** {@code w × h} を名乗る RGBA の PNG（画素は先頭の数行分だけ）。 */
    static byte[] pngClaiming(int w, int h) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream ih = new DataOutputStream(ihdr);
        ih.writeInt(w);
        ih.writeInt(h);
        ih.write(new byte[] {8, 6, 0, 0, 0});
        chunk(out, "IHDR", ihdr.toByteArray());
        Deflater d = new Deflater();
        d.setInput(new byte[4 * (1 + Math.min(w, 4096) * 4)]); // 先頭の 4 行分（名乗る寸法が大きければ途中で切れた画像）
        d.finish();
        byte[] z = new byte[1 << 16];
        int n = d.deflate(z);
        chunk(out, "IDAT", java.util.Arrays.copyOf(z, n));
        chunk(out, "IEND", new byte[0]);
        return bytes.toByteArray();
    }

    /** 論理画面は 2×2 だが、1 枚目のフレームが {@code fw × fh} を名乗る GIF。 */
    static byte[] gifWithFrame(int fw, int fh) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("GIF89a".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(new byte[] {2, 0, 2, 0, 0, 0, 0}); // 論理画面 2×2・全体の色表なし
        out.writeBytes(new byte[] {0x2C, 0, 0, 0, 0, (byte) fw, (byte) (fw >> 8), (byte) fh, (byte) (fh >> 8), (byte) 0x80});
        out.writeBytes(new byte[] {0, 0, 0, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}); // 局所の色表 2 色
        out.writeBytes(new byte[] {2, 1, 0x2C, 0}); // LZW: 消去の符号と終わりの符号だけ
        out.write(0x3B);
        return out.toByteArray();
    }

    @Test
    void pngClaimingMoreThanAPixmapIsRejectedBeforeDecoding() throws IOException {
        AwtImageDecoder decoder = new AwtImageDecoder();
        for (int[] wh : new int[][] {{Pixmap.MAX_DIMENSION + 1, 2048}, {20_000, 20_000}, {Integer.MAX_VALUE, 1}}) {
            byte[] png = pngClaiming(wh[0], Math.max(1, wh[1]));
            long before = MX.getCurrentThreadAllocatedBytes();
            assertNull(decoder.decode(png), wh[0] + "×" + wh[1]);
            long allocated = MX.getCurrentThreadAllocatedBytes() - before;
            assertTrue(allocated < SMALL, wh[0] + "×" + wh[1] + " を断るのに " + allocated + " バイト確保した");
        }
    }

    @Test
    void gifFrameLargerThanItsScreenIsRejectedBeforeDecoding() {
        AwtImageDecoder decoder = new AwtImageDecoder();
        long before = MX.getCurrentThreadAllocatedBytes();
        assertNull(decoder.decodeGif(gifWithFrame(Pixmap.MAX_DIMENSION + 1, 8000), 100, 64L * 1024 * 1024));
        long allocated = MX.getCurrentThreadAllocatedBytes() - before;
        assertTrue(allocated < SMALL, "断るのに " + allocated + " バイト確保した");
        assertNull(decoder.decodeGif(gifWithFrame(4000, 4000), 100, 1000), "フレームの画素の合計も上限で見る");
        assertNotNull(decoder.decodeGif(gifWithFrame(2, 2), 100, 1000), "名乗る寸法が小さければ読める（作った GIF は壊れていない）");
    }

    @Test
    void ordinaryImagesStillDecode() throws IOException {
        BufferedImage img = new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, 0xFFFF0000);
        img.setRGB(2, 1, 0x800000FF);
        for (String format : new String[] {"png", "gif", "bmp"}) {
            BufferedImage src = format.equals("png") ? img : new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
            if (src != img) src.setRGB(0, 0, 0xFFFF0000);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertTrue(ImageIO.write(src, format, out), format);
            DecodedBitmap bmp = ImageDecoder.standard().decode(out.toByteArray());
            assertNotNull(bmp, format);
            assertEquals(3, bmp.width(), format);
            assertEquals(2, bmp.height(), format);
            assertEquals(0xFFFF0000, bmp.argb()[0], format);
            if (format.equals("png")) assertEquals(0x800000FF, bmp.argb()[5]);
        }
        assertNotNull(new AwtImageDecoder().decode(pngClaiming(16, 4)), "名乗る寸法が上限の内なら読める（作った PNG は壊れていない）");
        assertNull(new AwtImageDecoder().decode(new byte[] {1, 2, 3}), "画像でない");
    }
}
