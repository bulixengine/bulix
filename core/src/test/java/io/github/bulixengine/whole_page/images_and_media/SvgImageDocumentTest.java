package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * BX-323B ②: 画像としての SVG の文書（{@code mask-image}・{@code background-image} の {@code url(*.svg)}・{@code <img src="*.svg">}・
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

    /**
     * 寸法も {@code viewBox} も無い SVG は固有の大きさも比も無いので、{@code background-size: auto} の背景は配置領域の大きさで描く（CSS Images 3
     * §5.3 の既定の大きさ）。以前は 300×150 で描き、下半分の矩形（{@code y=50%}）が 25px しか見えなかった（WPT の mask-composite-1 の参照）。
     */
    @Test
    void aSvgWithoutDimensionsFillsThePositioningArea() throws Exception {
        write("h.svg", "<svg xmlns='http://www.w3.org/2000/svg'><rect y='50%' width='100%' height='50%' fill='blue'/></svg>");
        int[] px = render("<div style='width:100px;height:100px;background:url(h.svg) no-repeat'></div>");
        assertEquals(100 * 50, count(px, BLUE, 0, 0, W, H), "下半分");
        assertEquals(BLUE, px[50 * W + 99]);
        int[] sized = render("<div style='width:100px;height:100px;background:url(h.svg) no-repeat;background-size:40px auto'></div>");
        assertEquals(40 * 50, count(sized, BLUE, 0, 0, W, H), "比が無いので auto の高さは配置領域の高さ");
    }

    /** {@code viewBox} だけの SVG は比だけを持つ: {@code auto} は配置領域に収まる最大の大きさ（{@code contain}）。以前は {@code viewBox} の数（20×10）で描いた。 */
    @Test
    void aViewBoxOnlySvgIsContainedInThePositioningArea() throws Exception {
        write("r.svg", "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 20 10'><rect width='20' height='10' fill='blue'/></svg>");
        int[] px = render("<div style='width:100px;height:100px;background:url(r.svg) no-repeat'></div>");
        assertEquals(100 * 50, count(px, BLUE, 0, 0, W, H), "100×50");
        int[] sized = render("<div style='width:100px;height:100px;background:url(r.svg) no-repeat;background-size:auto 20px'></div>");
        assertEquals(40 * 20, count(sized, BLUE, 0, 0, W, H), "高さから比で幅");
    }

    /** 幅と高さが揃う SVG の比はその比（{@code viewBox} の比ではない。SVG 2 §8.2。WPT の background-size-vector-001）。 */
    @Test
    void theRatioOfASvgWithBothDimensionsIsTheirRatio() throws Exception {
        write("t.svg", "<svg xmlns='http://www.w3.org/2000/svg' width='8px' height='32px' viewBox='0 0 4 64' preserveAspectRatio='none'>"
                + "<rect width='4' height='64' fill='blue'/></svg>");
        int[] px = render("<div style='width:100px;height:100px;background:url(t.svg) no-repeat;background-size:16px auto'></div>");
        assertEquals(16 * 64, count(px, BLUE, 0, 0, W, H), "16×64（viewBox の比なら 16×256 で箱いっぱい）");
    }

    /**
     * {@code <img>} の {@code object-fit: none} は、固有の大きさの無い SVG を既定の物の大きさ（内容の箱）で補って置く: 比だけなら箱に収める
     * （CSS Images 3 §5.5）。以前は {@code viewBox} の数（20×10）で置いた（背景の側が正しくなって WPT の object-fit-none-svg-003 の偶然の一致が外れた）。
     */
    @Test
    void anImageOfAViewBoxOnlySvgIsContainedInItsBox() throws Exception {
        write("r.svg", "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 20 10'><rect width='20' height='10' fill='blue'/></svg>");
        int[] px = render("<img src='r.svg' style='display:block;width:100px;height:100px;object-fit:none'>");
        assertEquals(100 * 50, count(px, BLUE, 0, 0, W, H), "100×50");
        assertEquals(BLUE, px[25 * W + 50]);
    }

    /**
     * 端数の {@code object-position} の中身は、同じ位置の背景の画像と同じ画素に寄せて貼る（WPT の object-position-svg-001i・001p）。以前は
     * 項目の箱だけが整数に丸まり、中身は端数の位置（−0.7px）に貼ったので、画像の中の青と赤の境の行が 7:3 で混ざり、赤が 1 行下へずれた。
     */
    @Test
    void aFractionalObjectPositionIsSnappedLikeTheSameBackground() throws Exception {
        write("c.svg", "<svg xmlns='http://www.w3.org/2000/svg' width='16' height='8'><rect width='16' height='4' fill='blue'/>"
                + "<rect y='4' width='16' height='4' fill='red'/></svg>");
        int[] img = render("<img src='c.svg' style='display:block;margin:8px;width:20px;height:20px;object-fit:contain;"
                + "object-position:50% -7%;background:gray'>");
        int[] bg = render("<div style='margin:8px;width:20px;height:20px;background:gray url(c.svg) no-repeat;"
                + "background-size:contain;background-position:50% -7%'></div>");
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 40; x++) assertEquals(bg[y * W + x], img[y * W + x], "(" + x + "," + y + ")");
        }
        assertEquals(RED, img[12 * W + 12], "境の行は赤（7:3 の混色でない）");
        assertEquals(0xFF808080, img[17 * W + 12], "赤は 16 行まで");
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
