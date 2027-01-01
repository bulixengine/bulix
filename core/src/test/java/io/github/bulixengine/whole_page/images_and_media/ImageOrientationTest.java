package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.zip.CRC32;

/**
 * BX-323B ②: 画像のファイルの向き（EXIF の {@code Orientation}）と {@code image-orientation}（CSS Images 3 §5.4）。既定の {@code from-image} は
 * ファイルの向きに直して描き、固有の大きさも 5〜8 の向きで幅と高さを入れ替える。{@code none} は保存の向きのまま。以前は向きを読まず、
 * 縦に撮った写真が横に寝て、箱も横長になった（WPT の image-orientation の 12 本）。
 */
class ImageOrientationTest {
    /** 名前が {@code o6.png} で終わる URL に、向き 6 の画像を答える（取得はしない）。他は既定の解決。 */
    private static final ImageProvider NAMED = new ImageProvider() {
        @Override
        public Image load(String src, int boxW, int boxH) {
            return src.endsWith("o6.png") ? new Image(Pixmap.fromStraightArgb(40, 20, halves()), 40, 20, 6) : ImageProvider.standard().load(src, boxW, boxH);
        }

        @Override
        public int[] intrinsicSize(String src) {
            return src.endsWith("o6.png") ? new int[]{40, 20, 6} : ImageProvider.standard().intrinsicSize(src);
        }
    };
    private static final int W = 120, H = 80, WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    /** PNG の画素より前の {@code eXIf} を読み、画素の後ろの {@code eXIf} は読まない（WPT の image-orientation-exif-png）。 */
    @Test
    void readsTheExifChunkOnlyBeforeTheImageData() throws Exception {
        byte[] png = PngEncoder.encode(2, 1, new int[]{RED, BLUE});
        assertEquals(6, ExifOrientation.of(withExif(png, 6, true)));
        assertEquals(8, ExifOrientation.of(withExif(png, 8, true)));
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.of(withExif(png, 6, false)), "IDAT の後ろ");
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.of(png));
    }

    /** JPEG の APP1 の {@code Exif} の頭（大きい桁からの TIFF・小さい桁からの TIFF）から向きを読む。 */
    @Test
    void readsTheOrientationFromAJpegApp1Segment() {
        assertEquals(6, ExifOrientation.of(jpegHead(tiff(6, false))));
        assertEquals(3, ExifOrientation.of(jpegHead(tiff(3, true))));
        assertEquals(ExifOrientation.NORMAL, ExifOrientation.of(jpegHead(tiff(9, true))), "範囲外の値はそのまま");
    }

    /** 8 つの向きの画素の並び（EXIF 2.3 §4.6.4）。3×2 の画素 a b c / d e f を直した並び。 */
    @Test
    void appliesEachOfTheEightOrientations() {
        Pixmap src = new Pixmap(3, 2);
        int[] p = src.pixels();
        for (int i = 0; i < 6; i++) p[i] = 0xFF000000 | (i + 1); // a=1 … f=6
        assertArrayEquals(new int[]{1, 2, 3, 4, 5, 6}, low(ExifOrientation.apply(src, 1)));
        assertArrayEquals(new int[]{3, 2, 1, 6, 5, 4}, low(ExifOrientation.apply(src, 2)), "左右反転");
        assertArrayEquals(new int[]{6, 5, 4, 3, 2, 1}, low(ExifOrientation.apply(src, 3)), "180°");
        assertArrayEquals(new int[]{4, 5, 6, 1, 2, 3}, low(ExifOrientation.apply(src, 4)), "上下反転");
        assertArrayEquals(new int[]{1, 4, 2, 5, 3, 6}, low(ExifOrientation.apply(src, 5)), "転置（2×3）");
        assertArrayEquals(new int[]{4, 1, 5, 2, 6, 3}, low(ExifOrientation.apply(src, 6)), "時計回りに 90°");
        assertArrayEquals(new int[]{6, 3, 5, 2, 4, 1}, low(ExifOrientation.apply(src, 7)), "逆の転置");
        assertArrayEquals(new int[]{3, 6, 2, 5, 1, 4}, low(ExifOrientation.apply(src, 8)), "反時計回りに 90°");
        assertEquals(2, ExifOrientation.apply(src, 6).width());
    }

    /**
     * {@code <img>} は向き 6（時計回りに 90°）の 40×20 の画像（左半分が赤）を 20×40 の箱に、上半分が赤になるよう描く。{@code none} は保存の
     * 向きのまま 40×20。
     */
    @Test
    void anImageFollowsItsFileOrientationUnlessTheStyleSaysNone() throws Exception {
        String o6 = turned(6);
        int[] px = render("<img src='" + o6 + "' style='display:block'>");
        assertEquals(20 * 20, count(px, RED, 0, 0, W, H), "20×40 の上半分");
        assertEquals(RED, px[5 * W + 10]);
        assertEquals(BLUE, px[35 * W + 10]);
        assertEquals(WHITE, px[5 * W + 25], "幅は 20");
        int[] stored = render("<img src='" + o6 + "' style='display:block;image-orientation:none'>");
        assertEquals(RED, stored[5 * W + 5]);
        assertEquals(BLUE, stored[5 * W + 30]);
        assertEquals(WHITE, stored[25 * W + 5], "高さは 20");
    }

    /** {@code image-orientation} は継承される: 親の値を変えると子の画像の大きさと向きが変わる（写しを作り直さない継承でも）。 */
    @Test
    void anInheritedChangeTurnsTheChildImage() throws Exception {
        String o6 = turned(6);
        String html = "<style>html,body{margin:0;background:#fff}</style><div id='p'><img src='" + o6 + "' style='display:block'></div>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertEquals(BLUE, cpu.pixmap().pixels()[35 * W + 10], "最初は向きに直す（20×40 の下半分が青）");
            view.document().getElementById("p").setAttribute("style", "image-orientation:none");
            view.frame(1016, cpu, true);
            int[] px = cpu.pixmap().pixels();
            assertEquals(BLUE, px[5 * W + 30], "保存の向き（40×20）");
            assertEquals(WHITE, px[35 * W + 10]);
        } finally {
            view.close();
        }
    }

    /** 背景の画像も向きに直し、{@code background-size: auto} の大きさも直した大きさ（20×40）。{@code none} なら保存のまま。 */
    @Test
    void backgroundImagesFollowTheFileOrientation() throws Exception {
        String o6 = turned(6);
        int[] px = render("<div style='width:100px;height:60px;background:url(" + o6 + ") no-repeat'></div>");
        assertEquals(20 * 20, count(px, RED, 0, 0, W, H));
        assertEquals(20 * 20, count(px, BLUE, 0, 0, W, H));
        assertEquals(BLUE, px[30 * W + 10]);
        assertEquals(WHITE, px[45 * W + 10], "高さは 40");
        int[] stored = render("<div style='width:100px;height:60px;background:url(" + o6 + ") no-repeat;image-orientation:none'></div>");
        assertEquals(BLUE, stored[5 * W + 30]);
        assertEquals(WHITE, stored[25 * W + 5]);
    }

    /**
     * 別の出所の画像（網から取る {@code http(s):}）は {@code image-orientation: none} でもファイルの向きに直す（CSS Images 3 §5.4。保存の向きは
     * 読めないはずの中身の情報）。{@code <img>} の大きさ・背景・枠の画像・{@code <svg>} の {@code <image>} が同じ規則で、同じ出所は {@code none} が効く。
     */
    @Test
    void noneIsIgnoredForImagesFromAnotherOrigin() throws Exception {
        String remote = "https://example.com/o6.png", own = "o6.png";
        for (String src : new String[]{remote, own}) {
            boolean turned = src.equals(remote);
            int[] img = render("<img src='" + src + "' style='display:block;image-orientation:none'>");
            assertUpright(img, turned, src + " の img");
            int[] bg = render("<div style='width:100px;height:60px;background:url(" + src + ") no-repeat;image-orientation:none'></div>");
            assertUpright(bg, turned, src + " の背景");
            int[] svg = render("<svg width='100' height='60' style='display:block;image-orientation:none'><image href='" + src + "'/></svg>");
            assertUpright(svg, turned, src + " の <image>");
        }
    }

    /** 40×20 の画像（左が赤）を、{@code turned} なら 20×40（上が赤）に、でなければ保存の向きのまま描いたか。 */
    private static void assertUpright(int[] px, boolean turned, String what) {
        assertEquals(RED, px[5 * W + 5], what);
        assertEquals(turned ? WHITE : BLUE, px[5 * W + 30], what);
        assertEquals(turned ? BLUE : WHITE, px[35 * W + 5], what);
    }

    /** 向き {@code orientation} の 40×20 の PNG（保存の画素は左半分が赤・右半分が青）の {@code data:} の URI。 */
    private static String turned(int orientation) throws Exception {
        byte[] png = withExif(PngEncoder.encode(40, 20, halves()), orientation, true);
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(png);
    }

    private static int[] halves() {
        int[] argb = new int[40 * 20];
        for (int y = 0; y < 20; y++) for (int x = 0; x < 40; x++) argb[y * 40 + x] = x < 20 ? RED : BLUE;
        return argb;
    }

    private int[] render(String body) {
        String html = "<style>html,body{margin:0;background:#fff}</style>" + body;
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.images(NAMED);
            cpu.images(NAMED);
            view.frame(1000, cpu, true);
            view.frame(1016, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }

    private static int count(int[] px, int argb, int x0, int y0, int x1, int y1) {
        int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (px[y * W + x] == argb) n++;
        return n;
    }

    private static int[] low(Pixmap p) {
        int[] out = new int[p.width() * p.height()];
        for (int i = 0; i < out.length; i++) out[i] = p.pixels()[i] & 0xFF;
        return out;
    }

    /** 向き {@code o} の 1 項目だけの IFD0 を持つ TIFF の頭。 */
    private static byte[] tiff(int o, boolean littleEndian) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (littleEndian) {
            b.writeBytes(new byte[]{'I', 'I', 42, 0, 8, 0, 0, 0, 1, 0, 0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) o, 0, 0, 0, 0, 0, 0, 0});
        } else {
            b.writeBytes(new byte[]{'M', 'M', 0, 42, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) o, 0, 0, 0, 0, 0, 0});
        }
        return b.toByteArray();
    }

    /** SOI と APP1 の {@code Exif} だけの JPEG の頭（画素は無い）。 */
    private static byte[] jpegHead(byte[] tiff) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int len = 2 + 6 + tiff.length;
        b.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, (byte) (len >> 8), (byte) len, 'E', 'x', 'i', 'f', 0, 0});
        b.writeBytes(tiff);
        b.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        return b.toByteArray();
    }

    /** {@code png} に向き {@code o} の {@code eXIf} を IHDR の直後（{@code early}）か IEND の直前に入れる。 */
    private static byte[] withExif(byte[] png, int o, boolean early) {
        byte[] data = tiff(o, false);
        ByteArrayOutputStream chunk = new ByteArrayOutputStream();
        chunk.writeBytes(new byte[]{0, 0, 0, (byte) data.length, 'e', 'X', 'I', 'f'});
        chunk.writeBytes(data);
        CRC32 crc = new CRC32();
        crc.update(new byte[]{'e', 'X', 'I', 'f'});
        crc.update(data);
        long c = crc.getValue();
        chunk.writeBytes(new byte[]{(byte) (c >> 24), (byte) (c >> 16), (byte) (c >> 8), (byte) c});
        int at = early ? 8 + 25 : png.length - 12; // IHDR（長さ 4・型 4・中身 13・CRC 4）の後ろ / IEND の前
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(png, 0, at);
        out.writeBytes(chunk.toByteArray());
        out.write(png, at, png.length - at);
        return out.toByteArray();
    }
}
