package io.github.bulixengine.web.canvas;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CanvasGradient;
import io.github.bulixengine.web.CanvasRenderingContext2D;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLCanvasElement;
import io.github.bulixengine.web.TextMetrics;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 標準の {@code <canvas>} と 2D の描く文脈の契約（BX-366B。公開 API だけで書く。{@code WebContractTestsUsePublicApiTest} の番人の対象）:
 * ホスト無しで描いた画素がフレームに出る、描くまでフレームを作らない、大きさの属性で中身と状態が初めに戻る、色の直列化とグラデーション、
 * 文字はビューの書体で測る（同じ書体の {@code <span>} と同じ幅）、DPR、2 つのビューの分離。以前の {@code <canvas>} はホスト
 * （MOD の {@code Canvas2DContext}）が画像の口に画素を渡さない限り何も描かず、公開の Web API も無かった。
 */
class CanvasContractTest {

    private static final int W = 100, H = 40;
    private static final int WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, BLUE = 0xFF0000FF;

    private static String page(String body) {
        return "<html><body style='margin:0;background:#fff'>" + body + "</body></html>";
    }

    private static View view(String body) {
        return BulixEngine.html(page(body)).size(W, H).clearColor(WHITE).build();
    }

    private static <T> T on(View v, Function<Document, T> task) {
        AtomicReference<T> out = new AtomicReference<>();
        v.post(w -> out.set(task.apply(w.getDocument()))).join();
        return out.get();
    }

    private static HTMLCanvasElement canvas(Document d) {
        return (HTMLCanvasElement) d.getElementById("c");
    }

    private static CanvasRenderingContext2D ctx(Document d) {
        return canvas(d).getContext("2d");
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    @Test
    void theContextIsOnePerElementAndOnly2d() {
        try (View v = view("<canvas id='c'></canvas>")) {
            on(v, d -> {
                HTMLCanvasElement c = canvas(d);
                assertTrue(d.createElement("canvas") instanceof HTMLCanvasElement, "createElement も同じ型");
                CanvasRenderingContext2D a = c.getContext("2d");
                assertSame(a, c.getContext("2d"), "何度呼んでも同じ文脈");
                assertSame(c, a.getCanvas());
                assertNull(c.getContext("webgl"), "持たない種類は null");
                assertEquals(300, c.getWidth(), "既定の幅");
                assertEquals(150, c.getHeight(), "既定の高さ");
                c.setWidth(64);
                c.setHeight(-3);
                assertEquals("64", c.getAttribute("width"), "width は属性を映す");
                assertEquals(0, c.getHeight(), "負の値は 0");
                c.setAttribute("width", "abc");
                assertEquals(300, c.getWidth(), "読めない属性は既定");
                return null;
            });
        }
    }

    @Test
    void drawingAppearsInTheNextFrameWithoutAHostAndOnlyThen() {
        try (View v = view("<canvas id='c' width='40' height='20' style='display:block'></canvas>")) {
            v.frame(0, true);
            assertEquals(WHITE, pixel(v, 5, 5), "描く前の canvas は透明");
            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFillStyle("red");
                c.fillRect(0, 0, 20, 20);
                return null;
            });
            assertEquals(0, v.untilNextFrameMs(), "描いたら次のフレームを頼む");
            assertTrue(v.frame(16, false), "描いた後のフレームは作る");
            assertEquals(RED, pixel(v, 5, 5));
            assertEquals(WHITE, pixel(v, 30, 5), "描いていない所は透明のまま");
            assertFalse(v.frame(32, false), "描かなければ次のフレームは作らない");

            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFillStyle("blue");
                c.fillRect(20, 0, 20, 20);
                c.clearRect(0, 0, 10, 20);
                return null;
            });
            assertTrue(v.frame(48, false));
            assertEquals(BLUE, pixel(v, 30, 5), "差分の描き足しも出る");
            assertEquals(WHITE, pixel(v, 5, 5), "clearRect は透明に戻す");
            assertEquals(RED, pixel(v, 15, 5));
        }
    }

    @Test
    void sizeAttributesResetTheBitmapAndTheState() {
        try (View v = view("<canvas id='c' width='40' height='20' style='display:block'></canvas>")) {
            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFillStyle("red");
                c.setLineWidth(4);
                c.translate(5, 0);
                c.fillRect(0, 0, 40, 20);
                return null;
            });
            v.frame(0, true);
            assertEquals(RED, pixel(v, 10, 5));
            on(v, d -> {
                canvas(d).setWidth(40); // 同じ値でも初めに戻る（HTML §4.12.5）
                CanvasRenderingContext2D c = ctx(d);
                assertEquals("#000000", c.getFillStyle(), "様式も初めに戻る");
                assertEquals(1.0, c.getLineWidth());
                c.fillRect(0, 0, 1, 1); // 変換も初めに戻る: 左上の 1 画素
                return null;
            });
            v.frame(16, true);
            assertEquals(WHITE, pixel(v, 10, 5), "中身は消える");
            assertEquals(0xFF000000, pixel(v, 0, 0));
            on(v, d -> {
                ctx(d).fillRect(0, 0, 40, 20);
                canvas(d).setAttribute("height", "10"); // 属性を直に書いても大きさが変われば作り直す
                return null;
            });
            v.frame(32, true);
            assertEquals(WHITE, pixel(v, 10, 5), "属性で大きさが変われば中身は消える");
        }
    }

    @Test
    void stylesSerializeAndGradientsPaint() {
        try (View v = view("<canvas id='c' width='100' height='10' style='display:block'></canvas>")) {
            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFillStyle("red");
                assertEquals("#ff0000", c.getFillStyle());
                c.setFillStyle("rgba(0, 0, 255, 0.5)");
                assertEquals("rgba(0, 0, 255, 0.5)", c.getFillStyle());
                c.setFillStyle("not a color");
                assertEquals("rgba(0, 0, 255, 0.5)", c.getFillStyle(), "読めない色は無視");
                c.setStrokeStyle("#0f0");
                assertEquals("#00ff00", c.getStrokeStyle());
                assertEquals("rgba(0, 0, 0, 0)", c.getShadowColor(), "影の既定は透明");
                c.setShadowColor("lime");
                assertEquals("#00ff00", c.getShadowColor());
                c.setShadowColor("transparent");

                CanvasGradient g = c.createLinearGradient(0, 0, 100, 0);
                g.addColorStop(0, "red");
                g.addColorStop(1, "blue");
                assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> g.addColorStop(1.5, "red")).getName());
                assertEquals("SyntaxError", assertThrows(DOMException.class, () -> g.addColorStop(0.5, "nope")).getName());
                c.setFillStyle(g);
                assertSame(g, c.getFillStyle(), "グラデーションは同じものを返す");
                c.fillRect(0, 0, 100, 10);
                c.setStrokeStyle(c.createRadialGradient(0, 0, 1, 0, 0, 5));
                assertTrue(c.getStrokeStyle() instanceof CanvasGradient);
                assertTrue(c.createConicGradient(0, 50, 5) instanceof CanvasGradient);
                assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> c.createRadialGradient(0, 0, -1, 0, 0, 1)).getName());
                return null;
            });
            v.frame(0, true);
            int left = pixel(v, 2, 5), right = pixel(v, 97, 5);
            assertTrue(((left >> 16) & 0xFF) > 200 && (left & 0xFF) < 40, "左は赤: " + Integer.toHexString(left));
            assertTrue((right & 0xFF) > 200 && ((right >> 16) & 0xFF) < 40, "右は青: " + Integer.toHexString(right));
        }
    }

    @Test
    void textIsMeasuredWithTheViewFontsLikeTheLayout() {
        try (View v = view("<span id='s' style='font:20px sans-serif;white-space:nowrap'>Hello canvas</span>"
                + "<canvas id='c' width='100' height='30' style='display:block'></canvas>")) {
            v.frame(0, true);
            double layout = on(v, d -> d.getElementById("s").getBoundingClientRect().getWidth());
            TextMetrics m = on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFont("20px sans-serif");
                assertEquals("20px sans-serif", c.getFont());
                c.setFont("not a font");
                assertEquals("20px sans-serif", c.getFont(), "読めない書体は無視");
                c.setTextBaseline("top");
                assertEquals("top", c.getTextBaseline());
                c.setTextAlign("left");
                assertEquals("left", c.getTextAlign());
                c.setDirection("ltr");
                assertEquals("ltr", c.getDirection());
                c.fillText("Hello canvas", 0, 0);
                c.fillText("Hello canvas", 0, 0, 10);
                c.strokeText("H", 0, 0);
                c.strokeText("H", 0, 0, 5);
                return c.measureText("Hello canvas");
            });
            assertEquals(layout, m.getWidth(), 1.0, "レイアウトと同じ書体の送り幅");
            assertTrue(m.getFontBoundingBoxAscent() + m.getFontBoundingBoxDescent() > 0);
            assertTrue(m.getActualBoundingBoxRight() > m.getActualBoundingBoxLeft());
            assertTrue(m.getActualBoundingBoxAscent() + m.getActualBoundingBoxDescent() > 0);
            v.frame(16, true);
            boolean inked = false;
            for (int x = 0; x < 60 && !inked; x++) for (int y = 18; y < 40; y++) if (pixel(v, x, y) != WHITE) inked = true;
            assertTrue(inked, "fillText が画素を描く");
        }
    }

    @Test
    void pathsTransformsAndStateFollowTheStandard() {
        try (View v = view("<canvas id='c' width='100' height='40' style='display:block'></canvas>")) {
            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.save();
                c.setGlobalAlpha(0.5);
                c.setGlobalAlpha(7); // 範囲の外は無視
                assertEquals(0.5, c.getGlobalAlpha());
                c.setGlobalCompositeOperation("multiply");
                assertEquals("multiply", c.getGlobalCompositeOperation());
                c.setImageSmoothingEnabled(false);
                assertFalse(c.isImageSmoothingEnabled());
                c.setLineCap("round");
                c.setLineCap("bogus");
                assertEquals("round", c.getLineCap());
                c.setLineJoin("bevel");
                assertEquals("bevel", c.getLineJoin());
                c.setMiterLimit(3);
                assertEquals(3.0, c.getMiterLimit());
                c.setLineDash(List.of(1.0, 2.0, 3.0));
                assertEquals(List.of(1.0, 2.0, 3.0, 1.0, 2.0, 3.0), c.getLineDash(), "奇数個は 2 回繰り返す");
                c.setLineDashOffset(2);
                assertEquals(2.0, c.getLineDashOffset());
                c.setShadowBlur(3);
                c.setShadowBlur(-1);
                assertEquals(3.0, c.getShadowBlur());
                c.setShadowOffsetX(1);
                c.setShadowOffsetY(2);
                assertEquals(1.0, c.getShadowOffsetX());
                assertEquals(2.0, c.getShadowOffsetY());
                c.restore();
                assertEquals(1.0, c.getGlobalAlpha(), "restore で戻る");
                assertEquals(List.of(), c.getLineDash());

                c.beginPath();
                c.rect(10, 10, 10, 10);
                assertTrue(c.isPointInPath(15, 15));
                assertFalse(c.isPointInPath(5, 5, "evenodd"));
                c.setLineWidth(4);
                assertTrue(c.isPointInStroke(10, 15));
                assertThrows(IllegalArgumentException.class, () -> c.fill("sideways"), "塗りの規則の外は型の誤り");
                assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> c.arc(0, 0, -1, 0, 1)).getName());
                assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> c.arcTo(0, 0, 1, 1, -1)).getName());
                assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> c.ellipse(0, 0, -1, 1, 0, 0, 1)).getName());
                assertThrows(IllegalArgumentException.class, () -> c.roundRect(0, 0, 5, 5, -1));

                // 変換して塗る: 左の帯（40〜60）に赤
                c.setFillStyle("red");
                c.setTransform(1, 0, 0, 1, 40, 0);
                c.fillRect(0, 0, 20, 40);
                c.resetTransform();
                c.translate(0, 0);
                c.scale(1, 1);
                c.rotate(0);
                c.transform(1, 0, 0, 1, 0, 0);
                // パスの命令をひと通り（塗ると 70〜90 に青）
                c.setFillStyle("blue");
                c.beginPath();
                c.moveTo(70, 0);
                c.lineTo(90, 0);
                c.quadraticCurveTo(90, 20, 90, 40);
                c.bezierCurveTo(85, 40, 75, 40, 70, 40);
                c.closePath();
                c.fill();
                c.beginPath();
                c.arc(5, 5, 2, 0, Math.PI * 2);
                c.arc(5, 5, 1, 0, Math.PI, true);
                c.ellipse(5, 5, 2, 1, 0, 0, Math.PI);
                c.ellipse(5, 5, 2, 1, 0, 0, Math.PI, true);
                c.arcTo(5, 5, 6, 6, 1);
                c.roundRect(0, 30, 5, 5);
                c.roundRect(0, 30, 5, 5, 1);
                c.stroke();
                c.strokeRect(0, 0, 1, 1);
                c.fill("evenodd");
                // 切り抜き: 左上 30 x 40 だけ緑で塗れる
                c.save();
                c.beginPath();
                c.rect(0, 0, 30, 40);
                c.clip();
                c.clip("nonzero");
                c.setFillStyle("lime");
                c.fillRect(25, 0, 10, 40);
                c.restore();
                c.reset();
                assertEquals("#000000", c.getFillStyle(), "reset は状態を戻す");
                c.setFillStyle("red");
                c.fillRect(40, 0, 20, 40);
                c.setFillStyle("blue");
                c.fillRect(70, 0, 20, 40);
                c.setFillStyle("lime");
                c.save();
                c.beginPath();
                c.rect(0, 0, 30, 40);
                c.clip();
                c.fillRect(25, 0, 10, 40);
                c.restore();
                return null;
            });
            v.frame(0, true);
            assertEquals(RED, pixel(v, 50, 20));
            assertEquals(BLUE, pixel(v, 80, 20));
            assertEquals(0xFF00FF00, pixel(v, 27, 20), "切り抜きの中");
            assertEquals(WHITE, pixel(v, 32, 20), "切り抜きの外は塗らない");
        }
    }

    @Test
    void theBitmapFillsTheBoxAtTheDevicePixelRatio() {
        try (View v = BulixEngine.html(page("<canvas id='c' width='10' height='10' style='display:block;width:20px;height:20px'></canvas>"))
                .size(W, H).devicePixelRatio(2f).clearColor(WHITE).build()) {
            on(v, d -> {
                CanvasRenderingContext2D c = ctx(d);
                c.setFillStyle("red");
                c.fillRect(0, 0, 10, 10);
                return null;
            });
            v.frame(0, true);
            assertEquals(2 * W, v.pixelWidth());
            assertEquals(RED, pixel(v, 2, 2));
            assertEquals(RED, pixel(v, 38, 38), "10 画素の絵を CSS の 20px（装置の 40 画素）へ伸ばす");
            assertEquals(WHITE, pixel(v, 42, 10));
        }
    }

    @Test
    void twoViewsKeepTheirOwnCanvases() {
        String body = "<canvas id='c' width='20' height='20' style='display:block'></canvas>";
        try (View a = view(body); View b = view(body)) {
            on(a, d -> {
                ctx(d).setFillStyle("red");
                ctx(d).fillRect(0, 0, 20, 20);
                return null;
            });
            on(b, d -> {
                ctx(d).setFillStyle("blue");
                ctx(d).fillRect(0, 0, 20, 20);
                return null;
            });
            a.frame(0, true);
            b.frame(0, true);
            assertEquals(RED, pixel(a, 5, 5));
            assertEquals(BLUE, pixel(b, 5, 5));
            a.load(page(body)); // 文書を替えれば新しい canvas（透明）
            a.frame(16, true);
            assertNotEquals(RED, pixel(a, 5, 5));
        }
    }
}
