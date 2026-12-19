package io.github.bulixengine.api;

import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewFont;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.text.font.SystemFonts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** フォントと画像の差し込み設定（View.Builder の font / systemFonts / images / webImages）。 */
class SurfaceResourcesTest {

    private static int red(int argb) { return (argb >> 16) & 0xFF; }
    private static int green(int argb) { return (argb >> 8) & 0xFF; }
    private static int blue(int argb) { return argb & 0xFF; }

    private static int[] render(View.Builder b) {
        try (View s = b.build()) {
            s.frame(0, true);
            return s.pixels().clone();
        }
    }

    /** OS の書体ファイル 1 つ（ファイルから読めるもの）。無ければテストを飛ばす。 */
    private static SystemFonts.Face systemFaceWithFile() {
        for (SystemFonts.Face f : SystemFonts.system().faces()) {
            if (f.path() != null && Files.isRegularFile(f.path()) && f.weight() == 400 && !f.italic()
                    && f.faceIndex() == 0 && !f.familyNames().isEmpty()) {
                return f;
            }
        }
        assumeTrue(false, "OS の書体ファイルが見つからない環境");
        return null;
    }

    private static String textPage(String family) {
        return "<html><body style=\"margin:0;background:#fff\"><p style=\"margin:4px;font:24px '" + family + "';color:#000\">Hamburgefonstiv</p></body></html>";
    }

    // ---- 画像 ----

    private static String imgPage(String src) {
        return "<html><body style=\"margin:0\"><img id=\"p\" src=\"" + src + "\" style=\"display:block;width:20px;height:20px\"></body></html>";
    }

    private static SurfaceImage solid(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return SurfaceImage.of(w, h, px);
    }

    @Test
    void customImageSourceSuppliesPixels() {
        AtomicInteger asked = new AtomicInteger();
        List<String> srcs = new ArrayList<>();
        try (View s = BulixEngine.html(imgPage("mem:red")).size(40, 40).clearColor(0xFFFFFFFF)
                .images(src -> {
                    asked.incrementAndGet();
                    srcs.add(src);
                    return "mem:red".equals(src) ? solid(4, 4, 0xFFFF0000) : null;
                }).build()) {
            s.frame(0, true);
            int px = s.pixels()[10 * s.pixelWidth() + 10];
            assertEquals(255, red(px));
            assertEquals(0, green(px));
            assertEquals(0, blue(px));
            assertEquals(255, green(s.pixels()[30 * s.pixelWidth() + 30]), "画像の外は背景の白");
        }
        assertTrue(asked.get() > 0);
        assertTrue(srcs.contains("mem:red"), srcs.toString());
    }

    @Test
    void sourceImagesAreStraightAlphaAndGetPremultiplied() {
        int[] px = render(BulixEngine.html(imgPage("mem:half")).size(40, 40).clearColor(0xFFFFFFFF)
                .images(src -> solid(2, 2, 0x80FF0000)));
        int p = px[10 * 40 + 10];
        assertEquals(255, red(p));
        assertTrue(green(p) > 100 && green(p) < 160, "半透明の赤は白の上でピンク: g=" + green(p));
    }

    /** 緑の 4×4 の PNG の data: URL。 */
    private static String greenPng() {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) img.setRGB(x, y, 0xFF00FF00);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try {
            javax.imageio.ImageIO.write(img, "png", out);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @Test
    void nullFromTheSourceFallsBackToTheDefaultResolution() {
        String png = greenPng();
        List<String> asked = new ArrayList<>();
        int[] px = render(BulixEngine.html(imgPage(png)).size(40, 40).clearColor(0xFFFFFFFF)
                .images(src -> { asked.add(src); return null; }));
        assertTrue(asked.contains(png), "差し込みに画像の URL で問い合わせる: " + asked);
        int p = px[10 * 40 + 10];
        assertEquals(255, green(p));
        assertEquals(0, red(p), "既定の解決で data: の画像が描かれる");
    }

    /**
     * エンジンが描く SVG（{@code <img>} の SVG）は描いた画素を項目の中身で渡すので、差し込みに問い合わせない（M9-3B ②）。以前は項目の文字に
     * 内部の鍵 {@code raster:…} を書き、差し込みがその鍵を URL として受け取った（答えようのない問い合わせ）。
     */
    @Test
    void anEngineDrawnSvgIsNotAskedFromTheSourceUnderAnInternalKey() {
        String svg = "data:image/svg+xml;utf8,%3Csvg xmlns='http://www.w3.org/2000/svg' width='20' height='20'%3E%3Crect width='20' height='20' fill='%2300ff00'/%3E%3C/svg%3E";
        List<String> asked = new ArrayList<>();
        int[] px = render(BulixEngine.html(imgPage(svg)).size(40, 40).clearColor(0xFFFFFFFF)
                .images(src -> { asked.add(src); return null; }));
        assertTrue(asked.stream().noneMatch(a -> a.startsWith("raster:")), "内部の鍵を差し込みへ渡さない: " + asked);
        int p = px[10 * 40 + 10];
        assertEquals(255, green(p));
        assertEquals(0, red(p), "エンジンが描いた data: の SVG");
    }

    @Test
    void imageSourceAlsoServesCssBackgrounds() {
        String html = "<html><body style=\"margin:0\"><div style=\"width:20px;height:20px;background:url('mem:blue') no-repeat;background-size:100% 100%\"></div></body></html>";
        int[] px = render(BulixEngine.html(html).size(40, 40).clearColor(0xFFFFFFFF)
                .images(src -> "mem:blue".equals(src) ? solid(4, 4, 0xFF0000FF) : null));
        int p = px[10 * 40 + 10];
        assertEquals(255, blue(p));
        assertEquals(0, red(p));
    }

    @Test
    void surfaceImageValidatesItsArguments() {
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(0, 1, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(2, 2, new int[3]));
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(1, 1, null));
        assertThrows(IllegalArgumentException.class, () -> new SurfaceImage(1, 1, new int[1], 0f, 1f));
        SurfaceImage ok = new SurfaceImage(2, 2, new int[4], 10f, 10f);
        assertEquals(10f, ok.cssWidth());
        assertEquals(2, SurfaceImage.of(2, 2, new int[4]).cssWidth());
    }

    @Test
    void webImagesFlagBuildsAndClosesWithoutTheNetwork() {
        try (View s = BulixEngine.html("<html><body><p>x</p></body></html>").size(40, 40).webImages(true).build()) {
            assertTrue(s.frame(0, true));
            assertDoesNotThrow(() -> s.frame(16, false));
        }
        try (View s = BulixEngine.html("<html><body><p>x</p></body></html>").size(40, 40)
                .webImages(true).images(src -> null).build()) {
            assertTrue(s.frame(0, true));
        }
    }

    /** ローカルのファイルの画像は {@code localImages} で渡したディレクトリの下だけ読む。既定では読まない（M6g ⑥・決定 BO）。 */
    @Test
    void localImagesAreReadOnlyBelowTheGivenDirectory(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path root = Files.createDirectories(dir.resolve("root"));
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 4; i++) img.setRGB(i % 2, i / 2, 0xFFFF0000);
        javax.imageio.ImageIO.write(img, "png", root.resolve("a.png").toFile());
        javax.imageio.ImageIO.write(img, "png", dir.resolve("outside.png").toFile());
        String abs = root.resolve("a.png").toAbsolutePath().toString().replace('\\', '/');

        int on = render(BulixEngine.html(imgPage("a.png")).size(40, 40).clearColor(0xFFFFFFFF).localImages(root))[10 * 40 + 10];
        assertEquals(255, red(on));
        assertEquals(0, green(on), "相対パスは基準のディレクトリから引く");
        int absOn = render(BulixEngine.html(imgPage(abs)).size(40, 40).clearColor(0xFFFFFFFF).localImages(root))[10 * 40 + 10];
        assertEquals(0, green(absOn), "基準の下の絶対パスも読む");

        int off = render(BulixEngine.html(imgPage(abs)).size(40, 40).clearColor(0xFFFFFFFF))[10 * 40 + 10];
        assertEquals(255, green(off), "既定ではローカルのファイルを読まない（背景の白のまま）");
        int webOff = render(BulixEngine.html(imgPage(abs)).size(40, 40).clearColor(0xFFFFFFFF).webImages(true))[10 * 40 + 10];
        assertEquals(255, green(webOff), "HTTP を許してもローカルのファイルは読まない");
        int outside = render(BulixEngine.html(imgPage("../outside.png")).size(40, 40).clearColor(0xFFFFFFFF).localImages(root))[10 * 40 + 10];
        assertEquals(255, green(outside), "基準の外は読まない");

        assertThrows(IllegalArgumentException.class, () -> BulixEngine.html("x").localImages(root.resolve("a.png")));
        assertThrows(NullPointerException.class, () -> BulixEngine.html("x").localImages(null));
    }

    @Test
    void imageSourceBuilderRejectsNull() {
        assertThrows(NullPointerException.class, () -> BulixEngine.html("x").images(null));
    }

    // ---- 書体 ----

    @Test
    void fontRecordValidatesItsArguments() {
        assertThrows(IllegalArgumentException.class, () -> ViewFont.of(" ", new byte[] {1}));
        assertThrows(IllegalArgumentException.class, () -> new ViewFont("A", null, null, 400, false));
        assertThrows(IllegalArgumentException.class, () -> new ViewFont("A", new byte[] {1}, Path.of("x"), 400, false));
        assertThrows(IllegalArgumentException.class, () -> new ViewFont("A", new byte[] {1}, null, 0, false));
        assertThrows(NullPointerException.class, () -> ViewFont.of("A", (byte[]) null));
        ViewFont bold = ViewFont.of("A", new byte[] {1}).withStyle(700, true);
        assertEquals(700, bold.weight());
        assertTrue(bold.italic());
    }

    @Test
    void unreadableFontsAreRejectedAtBuild() {
        assertThrows(IllegalArgumentException.class,
                () -> BulixEngine.html("<p>x</p>").size(40, 40).font("Broken", new byte[] {1, 2, 3, 4}).build());
        assertThrows(IllegalArgumentException.class,
                () -> BulixEngine.html("<p>x</p>").size(40, 40).font("Missing", Path.of("no/such/font.ttf")).build());
    }

    @Test
    void aFontFileBroughtInUnderANewNameRendersLikeTheSameFileUnderItsOwnName() {
        SystemFonts.Face face = systemFaceWithFile();
        String realName = face.familyNames().iterator().next();
        int[] viaOs = render(BulixEngine.html(textPage(realName)).size(300, 50).clearColor(0xFFFFFFFF));
        int[] viaBrought = render(BulixEngine.html(textPage("Brought Brand")).size(300, 50).clearColor(0xFFFFFFFF)
                .font("Brought Brand", face.path()));
        assertArrayEquals(viaOs, viaBrought, "持ち込んだ書体ファイルが、同じ書体を OS 名で引いた描画と一致する");
        boolean ink = false;
        for (int px : viaBrought) if (red(px) < 128) { ink = true; break; }
        assertTrue(ink, "文字が描かれている");
    }

    @Test
    void byteArrayAndFileFontsAgree() throws Exception {
        SystemFonts.Face face = systemFaceWithFile();
        assumeTrue(Files.size(face.path()) < 20 * 1024 * 1024);
        int[] viaFile = render(BulixEngine.html(textPage("Brand")).size(300, 50).clearColor(0xFFFFFFFF).font("Brand", face.path()));
        int[] viaBytes = render(BulixEngine.html(textPage("Brand")).size(300, 50).clearColor(0xFFFFFFFF)
                .font("Brand", Files.readAllBytes(face.path())));
        assertArrayEquals(viaFile, viaBytes);
    }

    @Test
    void broughtFontIsNotLeakedIntoTheProcessWideRegistry() {
        SystemFonts.Face face = systemFaceWithFile();
        int[] with = render(BulixEngine.html(textPage("Private Brand")).size(300, 50).clearColor(0xFFFFFFFF)
                .font("Private Brand", face.path()));
        int[] without = render(BulixEngine.html(textPage("Private Brand")).size(300, 50).clearColor(0xFFFFFFFF));
        assertFalse(Arrays.equals(with, without), "持ち込んだ面にだけ効く（別の面には漏れない）");
        assertFalse(SystemFonts.system().hasFamily("Private Brand"));
    }

    @Test
    void systemFontsCanBeTurnedOffForEnvironmentIndependentRendering() {
        SystemFonts.Face face = systemFaceWithFile();
        String realName = face.familyNames().iterator().next();
        int[] sys = render(BulixEngine.html(textPage(realName)).size(300, 50).clearColor(0xFFFFFFFF));
        int[] off = render(BulixEngine.html(textPage(realName)).size(300, 50).clearColor(0xFFFFFFFF).systemFonts(false));
        int[] offA = render(BulixEngine.html(textPage(realName)).size(300, 50).clearColor(0xFFFFFFFF).systemFonts(false));
        // OS の書体が内蔵の標準フォントと同じ見た目になる環境（Linux の DejaVu など）もあるので、違いの有無は断定しない。
        // 肝は「systemFonts(false) は環境に依らず同じ描画」と「持ち込んだ書体は OS の書体なしでも効く」
        assertArrayEquals(off, offA, "環境に依らず同じ描画");
        int[] offBrought = render(BulixEngine.html(textPage("Only Mine")).size(300, 50).clearColor(0xFFFFFFFF)
                .systemFonts(false).font("Only Mine", face.path()));
        // 持ち込んだ書体が内蔵の標準フォントと同じ見た目の環境もあるので「違う」とは断定せず、OS の書体を介した描画（同じ書体ファイル）と一致することを見る
        assertArrayEquals(sys, offBrought, "OS の書体なしでも、持ち込んだ書体ファイルが OS 名で引いた描画と同じに使われる");
    }
}
