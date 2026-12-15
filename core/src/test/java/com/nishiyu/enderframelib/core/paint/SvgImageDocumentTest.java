package com.nishiyu.enderframelib.core.paint;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * M9-3B ②: 画像としての SVG の文書（{@code mask-image}・{@code background-image} の {@code url(*.svg)}・{@code <img src="*.svg">}・
 * {@code <video poster>}）は、箱の組み立てがビューの画像の読み方（{@code ImageProvider#svg}。ファイル・クラスパス・取得した {@code http(s)}）から
 * 1 度だけ引いて箱へ写し、寸法と描画が同じ文書を読む。以前は寸法が {@code data:} の SVG だけを、描画が文脈の差し込み口（MOD の資源）だけを
 * 引き、単体のビューと WPT の道具ではファイルの SVG のマスクが掛からず（要素がそのまま見えた）、背景の SVG は描かれなかった。
 */
class SvgImageDocumentTest {
    private static final int W = 200, H = 120, WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, BLUE = 0xFF0000FF, GREEN = 0xFF008000;
    private static final String SQUARE = "<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><rect width='50' height='50' fill='blue'/></svg>";

    @TempDir
    Path dir;

    /** ファイルの SVG のマスクは要素を SVG の形に切る（左上の 50×50 だけが残る）。以前はマスクが掛からず 100×100 が全て見えた。 */
    @Test
    void aFileSvgMaskCutsTheElementToItsShape() throws Exception {
        write("m.svg", SQUARE);
        int[] px = render("<div style='width:100px;height:100px;background:red;mask-image:url(m.svg);mask-repeat:no-repeat'></div>");
        assertEquals(50 * 50, count(px, RED, 0, 0, 100, 100), "マスクの形だけが残る");
        assertEquals(RED, px[10 * W + 10]);
        assertEquals(WHITE, px[75 * W + 75], "マスクの外は描かない");
    }

    /** ファイルの SVG の背景は文書の固有の大きさで描く（以前は何も描かなかった）。 */
    @Test
    void aFileSvgBackgroundIsDrawnAtItsNaturalSize() throws Exception {
        write("b.svg", SQUARE);
        int[] px = render("<div style='width:100px;height:100px;background:url(b.svg) no-repeat 10px 20px'></div>");
        assertEquals(50 * 50, count(px, BLUE, 0, 0, 100, 100));
        assertEquals(BLUE, px[20 * W + 10]);
        assertEquals(WHITE, px[19 * W + 10]);
    }

    /** {@code <img src="*.svg">} の固有の大きさも同じ文書から（以前は {@code data:} だけで、ファイルの SVG は 300×150 の既定だった）。 */
    @Test
    void aFileSvgImageTakesTheDocumentSize() throws Exception {
        write("b.svg", SQUARE);
        int[] px = render("<img src='b.svg' style='display:block'>");
        assertEquals(50 * 50, count(px, BLUE, 0, 0, W, H));
        assertEquals(BLUE, px[49 * W + 49]);
        assertEquals(WHITE, px[50 * W + 50]);
    }

    /**
     * 動画の無い {@code <video>} はポスターの画像を描き、固有の大きさもポスターから（HTML §4.8.9.15）。以前は {@code poster} を読まなかった
     * （WPT の object-fit-*-svg-*p）。
     */
    @Test
    void aVideoWithoutASourceShowsItsPoster() throws Exception {
        write("b.svg", SQUARE);
        int[] px = render("<video poster='b.svg' style='display:block'></video>");
        assertEquals(50 * 50, count(px, BLUE, 0, 0, W, H));
    }

    /**
     * 置換の中身は内容の箱（padding の内側）に置き、背景は枠の箱いっぱいに塗る。以前は中身の項目に背景色を載せて枠の内側に置いたので、
     * padding の上まで画像が伸び、{@code background-image} は描かれなかった（WPT の object-fit-*-png・replaced-element-013）。
     */
    @Test
    void aReplacedImageSitsInItsContentBoxOverItsBackground() throws Exception {
        write("b.svg", SQUARE);
        int[] px = render("<img src='b.svg' style='display:block;width:50px;height:50px;padding:10px;border:5px solid red;background:green'>");
        assertEquals(RED, px[2 * W + 2], "枠");
        assertEquals(GREEN, px[5 * W + 5], "padding は背景");
        assertEquals(GREEN, px[14 * W + 14]);
        assertEquals(BLUE, px[15 * W + 15], "中身は内容の箱の左上から");
        assertEquals(50 * 50, count(px, BLUE, 0, 0, W, H));
        int[] layered = render("<img src='b.svg' style='display:block;width:50px;height:50px;padding:10px;background:url(b.svg) no-repeat'>");
        assertEquals(BLUE, layered[2 * W + 2], "img の background-image も描く");
    }

    /** 幅か高さが 0 の {@code viewBox} は SVG を描かない（SVG 1.1 §7.7。WPT の background-size/vector/zero-*-ratio）。 */
    @Test
    void aZeroSizedViewBoxDrawsNothing() throws Exception {
        write("z.svg", "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 8 0' preserveAspectRatio='none'>"
                + "<rect width='100%' height='100%' fill='blue'/></svg>");
        int[] px = render("<div style='width:100px;height:100px;background:url(z.svg) no-repeat;background-size:40px 40px'></div>");
        assertEquals(0, count(px, BLUE, 0, 0, W, H));
    }

    private void write(String name, String svg) throws Exception {
        Files.writeString(dir.resolve(name), svg, StandardCharsets.UTF_8);
    }

    private int[] render(String body) {
        String html = "<style>html,body{margin:0;background:#fff}</style>" + body;
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        view.images(ImageProvider.standard(dir));
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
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
}
