package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 数画素の画像を画面いっぱいに拡げても、画素の境と縁は実機の Chrome 159 と同じ所にある（標本の歩みの丸めを、画素の数だけ積もらせない。BX-397）。 */
class StretchedImageTest {
    private static final int RED = 0xFFFF0000, GREEN = 0xFF008000, BLUE = 0xFF0000FF;

    /** 幅 1000 の画面の行 {@code y} を、色の変わる所で切った並び（{@code 色@始まり}）。 */
    private static String row(String style, int y, int... pixels) {
        try (View v = BulixEngine.html("<!DOCTYPE html><style>body{margin:0;background:white}img{display:block;height:40px;" + style + "}</style><img src=host:a>")
                .size(1000, 60).images(src -> SurfaceImage.of(pixels.length, 1, pixels)).manualTime().build()) {
            v.frame(0, true);
            int[] argb = v.pixels();
            StringBuilder out = new StringBuilder();
            for (int x = 0; x < 1000; x++) {
                int c = argb[y * 1000 + x];
                if (x == 0 || c != argb[y * 1000 + x - 1]) out.append(String.format("%06x@%d ", c & 0xFFFFFF, x));
            }
            return out.toString().trim();
        }
    }

    @Test
    void aSinglePixelFillsTheWholeBox() {
        assertEquals("008000@0 ffffff@784", row("width:784px", 20, GREEN));
        assertEquals("008000@0 ffffff@997", row("width:997px", 20, GREEN));
        assertEquals("008000@0 ffffff@997", row("width:997px;transform:skewY(1deg)", 25, GREEN), "斜めの姿勢");
    }

    @Test
    void theBordersOfThreePixelsStayAtThirds() {
        assertEquals("ff0000@0 008000@333 0000ff@666 ffffff@999", row("width:999px;image-rendering:pixelated", 20, RED, GREEN, BLUE));
        assertEquals("ff0000@0 008000@332 0000ff@665 ffffff@997", row("width:997px;image-rendering:pixelated", 20, RED, GREEN, BLUE));
        assertEquals("ff0000@0 008000@333 0000ff@667", row("width:1000px;image-rendering:pixelated", 20, RED, GREEN, BLUE));
        assertEquals("ff0000@0 008000@333 0000ff@666 ffffff@999", row("width:999px;image-rendering:pixelated;transform:skewY(1deg)", 25, RED, GREEN, BLUE), "斜めの姿勢");
    }

    /** 敷き詰めも、右の端まで同じ歩みで進む。 */
    @Test
    void repeatedTilesKeepTheirPlaces() {
        assertEquals("ff0000@0 0000ff@250 ff0000@500 0000ff@750", row("width:1000px;object-position:1000px;background:url(host:a) 0 0/500px 40px;image-rendering:pixelated", 20, RED, BLUE));
    }
}
