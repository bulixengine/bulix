package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.whole_page.motion.MotionTestPage;
import io.github.bulixengine.whole_page.motion.MotionTestPage;
import org.junit.jupiter.api.Test;

/**
 * BX-323B の 5: 層の画像（CSS Images 4 §2）。密度を決めれば URL か勾配の 1 つになり、背景・マスクが同じ値を読む。
 *
 * <p>何が壊れていたか: 停止点が 1 つの勾配・{@code image(<color>)}・{@code image-set()} の中の勾配を描かず、{@code image-set()} の
 * 解像度の式と {@code type()} を読み飛ばし、書けない値（負の解像度・画像の無い候補）の宣言が前の宣言を消した。</p>
 */
class ImageValuesTest {
    private static final int GREEN = 0x008000, RED = 0xFF0000, WHITE = 0xFFFFFF;

    /** 40×20 の箱（下地は赤）の中央の画素。 */
    private static int center(String css) {
        try (MotionTestPage p = new MotionTestPage("#b{width:40px;height:20px;background-color:rgb(255,0,0);" + css + "}", "<div id='b'></div>", 1_000)) {
            return p.rgb(20, 10);
        }
    }

    @Test
    void aSingleStopPaintsASolidColor() {
        for (String g : new String[]{"linear-gradient(green)", "linear-gradient(to right, green 90%)", "radial-gradient(green)",
                "repeating-linear-gradient(green 10px)", "conic-gradient(green 10deg)", "linear-gradient(in oklch longer hue, green)",
                "linear-gradient(green 50% 50%)"}) {
            assertEquals(GREEN, center("background-image:" + g), g);
        }
    }

    @Test
    void imageColorIsASolidImage() {
        assertEquals(GREEN, center("background-image:image(green)"));
        assertEquals(GREEN, center("color:green;background-image:image(currentcolor)"));
        assertEquals(GREEN, center("background:image(transparent) green"));
        assertEquals(GREEN, center("background-image:image(green), image(blue)"), "先に書いた層が上");
        try (MotionTestPage p = new MotionTestPage("#b{width:40px;height:20px;background:image(green) 0 0/10px 10px no-repeat}", "<div id='b'></div>", 1_000)) {
            assertEquals(GREEN, p.rgb(5, 5));
            assertEquals(WHITE, p.rgb(15, 5), "background-size のタイル 1 枚だけ");
        }
    }

    @Test
    void imageSetPicksGradientsAndSkipsUnusableOptions() {
        assertEquals(GREEN, center("background-image:image-set(linear-gradient(green, green) 1x)"));
        assertEquals(GREEN, center("background-image:image-set(image(green) calc(0.5x * 2), image(blue) 2x)"));
        assertEquals(GREEN, center("background-image:image-set(image(blue) 1x type('image/unsupported'), image(green) 1x type('image/png'))"));
        assertEquals(RED, center("background-image:image(blue);background-image:image-set(image(green) 0x)"), "0 の解像度は描かない");
        assertEquals(RED, center("background-image:image(blue);background-image:image-set(image(green) 1x type('image/unsupported'))"),
                "候補が残らなければ描かない（宣言は有効）");
        assertEquals(GREEN, center("background-image:image(green);background-image:image-set(image(blue) -1x)"), "負の解像度は宣言ごと無効");
        assertEquals(GREEN, center("background-image:image(green);background-image:image-set(1x)"), "画像の無い候補は無効");
    }

    @Test
    void aMaskReadsTheSameImages() {
        assertEquals(WHITE, center("mask-image:image(transparent)"));
        assertEquals(RED, center("mask-image:image(black)"));
        assertEquals(RED, center("mask-image:image-set(linear-gradient(black) 1x)"));
        assertEquals(WHITE, center("mask-image:image-set(linear-gradient(transparent) 1x)"));
    }
}
