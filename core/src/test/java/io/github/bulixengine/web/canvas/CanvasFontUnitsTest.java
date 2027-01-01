package io.github.bulixengine.web.canvas;

import io.github.bulixengine.core.l2_document.css.style_derivation.FontShorthand;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CanvasRenderingContext2D;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLCanvasElement;
import io.github.bulixengine.web.HTMLElement;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code CanvasRenderingContext2D.font} の単位（HTML §4.12.5.1.4）: CSS の {@code font} の一括指定として読み、大きさは px にする。相対の値
 * （{@code em}・{@code %}・{@code larger}・{@code bolder} ほか）は、代入した時の {@code <canvas>} 要素の算出値が基準。以前は canvas だけの単位の表で
 * 読み、{@code em}・{@code rem} を 16px に決め打ちし、{@code vw}・{@code cm}・{@code calc()} ほかの大きさは指定ごと無視した。
 */
class CanvasFontUnitsTest {

    private static final int W = 400, H = 200;

    /** 根の字は 10px、canvas の字は 20px・太さ 600・行の高さ 30px。親は幅 300px・高さ 100px の問い合わせコンテナ。 */
    private static final String PAGE = "<html style='font-size:10px;line-height:15px'><head><style>.box{container-type:size}</style></head><body style='margin:0;font-family:sans-serif'>"
            + "<div class='box' style='width:300px;height:100px'>"
            + "<canvas id='c' width='100' height='40' style='display:block;font-size:20px;font-weight:600;line-height:1.5'></canvas></div></body></html>";

    private static <T> T on(String html, Function<Document, T> task) {
        try (View v = BulixEngine.html(html).size(W, H).build()) {
            v.frame(16, true);
            AtomicReference<T> out = new AtomicReference<>();
            v.post(w -> out.set(task.apply(w.getDocument()))).join();
            return out.get();
        }
    }

    private static CanvasRenderingContext2D ctx(Document d) {
        return ((HTMLCanvasElement) d.getElementById("c")).getContext("2d");
    }

    private static void check(CanvasRenderingContext2D c, String expected, String font) {
        c.setFont("7px serif");
        c.setFont(font);
        assertEquals(expected, c.getFont(), font);
    }

    @Test
    void sizesResolveAgainstTheCanvasElement() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ctx(d);
            assertAll(
                    () -> check(c, "20px sans-serif", "20px sans-serif"),
                    () -> check(c, "40px sans-serif", "2em sans-serif"),
                    () -> check(c, "30px sans-serif", "150% sans-serif"),
                    () -> check(c, "24px sans-serif", "larger sans-serif"),
                    () -> check(c, "18px sans-serif", "large sans-serif"),
                    () -> check(c, "20px sans-serif", "2rem sans-serif"),
                    () -> check(c, "30px sans-serif", "1lh sans-serif"),
                    () -> check(c, "15px sans-serif", "1rlh sans-serif"),
                    () -> check(c, "20px sans-serif", "5vw sans-serif"),
                    () -> check(c, "20px sans-serif", "10vh sans-serif"),
                    () -> check(c, "30px sans-serif", "10cqw sans-serif"),
                    () -> check(c, "10px sans-serif", "10cqh sans-serif"),
                    () -> check(c, "16px sans-serif", "12pt sans-serif"),
                    () -> check(c, "96px sans-serif", "1in sans-serif"),
                    () -> check(c, "22px sans-serif", "calc(1em + 2px) sans-serif"));
            return null;
        });
    }

    /** 大きさの違う 2 つの指定が、同じ px なら同じ幅になる（読み出しだけでなく、測る・描く書体も px で解いた値）。 */
    @Test
    void measuringUsesTheResolvedSize() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ctx(d);
            c.setFont("40px sans-serif");
            double px = c.measureText("Hello").getWidth();
            c.setFont("2em sans-serif");
            assertEquals(px, c.measureText("Hello").getWidth(), 1e-6);
            c.setFont("10vw sans-serif");
            assertEquals(px, c.measureText("Hello").getWidth(), 1e-6);
            return null;
        });
    }

    /** {@code bolder}・{@code lighter} は canvas の太さから決まる（CSS Fonts 4 §2.2 の表）。以前はいつも 700・300 だった。 */
    @Test
    void relativeWeightsResolveAgainstTheCanvasElement() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ctx(d);
            assertAll(
                    () -> check(c, "900 20px sans-serif", "bolder 20px sans-serif"),
                    () -> check(c, "20px sans-serif", "lighter 20px sans-serif"),
                    () -> check(c, "italic 550 20px sans-serif", "italic 550 20px/2 sans-serif"));
            return null;
        });
    }

    /** 代入した時の値で決まる: 後から要素の字の大きさが変わっても、書体は変わらない。代入の前の未反映の変更は反映してから読む。 */
    @Test
    void theBasisIsTheElementWhenTheFontIsSet() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ctx(d);
            c.setFont("2em sans-serif");
            ((HTMLElement) d.getElementById("c")).getStyle().setProperty("font-size", "50px");
            assertEquals("40px sans-serif", c.getFont());
            c.setFont("2em sans-serif");
            assertEquals("100px sans-serif", c.getFont());
            return null;
        });
    }

    /** 文書に無い canvas の基準は {@code 10px sans-serif}（HTML §4.12.5.1.4）。 */
    @Test
    void aDetachedCanvasUsesTheDefaultFont() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ((HTMLCanvasElement) d.createElement("canvas")).getContext("2d");
            assertAll(
                    () -> check(c, "20px sans-serif", "2em sans-serif"),
                    () -> check(c, "700 20px sans-serif", "bolder 20px sans-serif"));
            return null;
        });
    }

    /** 根の要素の無い文書でも、{@code rem}・{@code rlh} は初期値で読む（BX-399B で NaN の代わりの値を無くしたので、初期値は {@code FontShorthand.Source} が渡す）。 */
    @Test
    void rootUnitsUseTheInitialValuesWithoutARoot() {
        FontShorthand.Source none = FontShorthand.Source.of(null, null, 0, 0, ContainerBox.NONE_SIZE, null);
        assertEquals(32, FontShorthand.parse("2rem serif", () -> none).sizePx(), 1e-3);
        assertEquals(2 * LengthUnits.normalLineHeight(16), FontShorthand.parse("2rlh serif", () -> none).sizePx(), 1e-3);
    }

    /** 読めない指定は無視して、前の書体を保つ。 */
    @Test
    void invalidFontsAreIgnored() {
        on(PAGE, d -> {
            CanvasRenderingContext2D c = ctx(d);
            for (String bad : new String[]{"", "garbage", "20 sans-serif", "20px", "-1px sans-serif", "inherit", "20deg sans-serif", "20qq sans-serif"}) {
                check(c, "7px serif", bad);
            }
            return null;
        });
    }
}
