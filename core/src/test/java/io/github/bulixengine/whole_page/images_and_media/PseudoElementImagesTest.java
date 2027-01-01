package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 疑似要素の背景の画像（BX-345 ㉓）: {@code ::first-line}・{@code ::first-letter}・{@code ::before} も、要素と同じく画像の固有の大きさで敷く
 * （WPT css-pseudo の background-image-first-line・background-image-first-letter・linear-gradient-currentcolor-first-line）。以前は
 * {@code ::first-line} が色だけを塗り、他は大きさを写さず、{@code no-repeat} の画像が領域いっぱいに伸びた。生成した箱の画像は、文書の要素と
 * 同じく届いたときに組み直す。原子でないインラインの箱の {@code overflow} は中の原子を切らない（CSS2/visufx の overflow-applies-to-001）。
 */
class PseudoElementImagesTest {
    private static final int W = 200, H = 160, RED = 0xFFFF0000;
    private static final String IMAGE = "https://example.invalid/a.png";
    private static final String PAGE = "<style>html,body{margin:0;background:#fff} p,ul,li{margin:0;padding:0} p{font:20px/30px monospace;color:transparent}";

    /** {@code ready} になってから答える 10 x 10 の赤い画像。 */
    private static ImageProvider provider(boolean[] ready) {
        int[] px = new int[100];
        Arrays.fill(px, RED);
        Pixmap red = Pixmap.fromStraightArgb(10, 10, px);
        return new ImageProvider() {
            @Override
            public Image load(String src, int boxW, int boxH) {
                return ready[0] && src.equals(IMAGE) ? new Image(red, 10, 10, 1) : null;
            }

            @Override
            public int[] intrinsicSize(String src) {
                return ready[0] && src.equals(IMAGE) ? new int[]{10, 10} : null;
            }
        };
    }

    private static int[] render(String css, String body, boolean late) {
        boolean[] ready = {!late};
        try (StandaloneHost v = new StandaloneHost(PAGE + css + "</style>" + body, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            ImageProvider images = provider(ready);
            v.images(images); // 配置と描画が同じ読み方で引く
            cpu.images(images);
            v.frame(1000, cpu, true);
            if (late) {
                assertEquals(0, count(Arrays.copyOf(cpu.pixmap().pixels(), W * H)), "届く前は描かない");
                ready[0] = true;
                v.ui().imagesArrived();
                v.frame(1016, cpu, true);
            }
            return Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }
    }

    private static int count(int[] px) {
        int n = 0;
        for (int p : px) if (p == RED) n++;
        return n;
    }

    @Test
    void backgroundImagesOfPseudoElementsHaveTheirNaturalSize() {
        for (String which : new String[]{"first-line", "first-letter", "before", "after"}) {
            String css = "p::" + which + "{background:url(" + IMAGE + ") no-repeat}" + (which.startsWith("first") ? "" : "p::" + which + "{content:'xxx'}");
            assertEquals(100, count(render(css, "<p>hello</p>", false)), "::" + which);
            assertArrayEquals(render(css, "<p>hello</p>", false), render(css, "<p>hello</p>", true), "::" + which + " は届いた画像を敷き直す");
        }
    }

    @Test
    void generatedImagesTakeTheirPlaceWhenTheyArrive() {
        String[] css = {"p::before{content:url(" + IMAGE + ")}", "li{list-style-image:url(" + IMAGE + ")}", "li{list-style:inside url(" + IMAGE + ")}",
                "li::marker{content:url(" + IMAGE + ")}"};
        for (String c : css) {
            int[] now = render("ul{padding-left:40px}" + c, "<p>a</p><ul><li>b</ul>", false);
            assertEquals(100, count(now), c);
            assertArrayEquals(now, render("ul{padding-left:40px}" + c, "<p>a</p><ul><li>b</ul>", true), c);
        }
    }

    @Test
    void firstLineGradientsPaintOnlyTheFirstLine() {
        int[] px = render("p{width:60px} p::first-line{background-image:linear-gradient(red 0 0)}", "<p>aaa bbb</p>", false);
        assertEquals(RED, px[15 * W + 5]);
        assertFalse(px[45 * W + 5] == RED, "2 行目には塗らない");
    }

    @Test
    void theFirstLineBackgroundIsAboveChildBlocksAndFloats() {
        // 1 行目の箱は行の中身と同じ層: 浮動体の背景より上（CSS 2.2 付録 E。以前はブロックの背景と同じ層で、浮動体の下になった）
        int[] px = render("p::first-line{background:red} i{float:left;width:40px;height:30px;background:blue;margin-right:-40px}", "<p><i></i>hello</p>", false);
        assertEquals(RED, px[15 * W + 20]);
    }

    @Test
    void lightDarkAndImageSetChooseTheMarkerImage() {
        String li = "ul{padding-left:40px;color:red} li{color:transparent;list-style-image:%s} li::marker{color:red}";
        assertEquals(100, count(render(li.formatted("light-dark(url(" + IMAGE + "), none)"), "<ul><li>b</ul>", false)), "明るい配色の側");
        assertEquals(400, count(render(li.formatted("image-set(url(" + IMAGE + ") 0.5x)"), "<ul><li>b</ul>", false)), "解像度で割った大きさ");
        assertEquals(0, count(render(li.formatted("light-dark(none, none)"), "<ul><li>b</ul>", false)), "light-dark の none は透明な画像で、記号に戻らない");
        assertTrue(count(render(li.formatted("none"), "<ul><li>b</ul>", false)) > 0, "none は記号");
    }

    @Test
    void overflowDoesNotClipTheAtomsOfAnInlineBox() {
        String body = "<p><span><b></b></span></p>";
        for (String css : new String[]{"overflow:hidden", "overflow:scroll", "contain:paint"}) {
            int[] px = render("span{" + css + "} b{display:inline-block;width:20px;height:80px;background:red}", body, false);
            assertEquals(20 * 80, count(px), css);
        }
    }

    /** 端数の幅の箱に並べた画像は、同じ箱の背景色と同じ画素で終わる（css-pseudo/first-letter-background-image の右端の 1 列）。 */
    @Test
    void tiledImagesEndAtTheSamePixelAsTheBackgroundColor() {
        String box = "i{position:absolute;left:8.25px;top:4.4px;width:11.3px;height:20.3px;%s}";
        int[] color = render(box.formatted("background:red"), "<i></i>", false);
        assertArrayEquals(color, render(box.formatted("background:url(" + IMAGE + ")"), "<i></i>", false));
        assertArrayEquals(color, render(box.formatted("background:linear-gradient(red 0 0) 0 0/4px 4px"), "<i></i>", false));
        assertArrayEquals(render("p::first-letter{background:red}", "<p>A letter</p>", false),
                render("p::first-letter{background:url(" + IMAGE + ")}", "<p>A letter</p>", false));
    }
}
