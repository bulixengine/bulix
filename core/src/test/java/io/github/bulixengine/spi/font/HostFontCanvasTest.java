package io.github.bulixengine.spi.font;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ErrorReport;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.canvas.CanvasRenderingContext2D;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ホストが描く書体の {@code canvas} の文字（{@link HostFont#rasterize}。BX-397）: 測る幅・置く所・色・変換・塗りの種類と、実装しない書体の知らせ。 */
class HostFontCanvasTest {

    /** 1 字 6 px・1em = 10 px・上 8 px 下 2 px の、箱を塗りの色で埋める書体。 */
    private static class Boxes implements HostFont {
        final List<HostTextRun> runs = new ArrayList<>();

        @Override public float unitsPerEm() { return 10f; }
        @Override public float ascent() { return 8f; }
        @Override public float descent() { return 2f; }
        @Override public float advance(String text, boolean bold) { return 6f * text.length(); }
        @Override public HostDrawing draw(HostTextRun run) { return null; }

        @Override
        public SurfaceImage rasterize(HostTextRun run) {
            runs.add(run);
            int[] px = new int[run.pixelWidth() * run.pixelHeight()];
            Arrays.fill(px, run.color());
            return SurfaceImage.of(run.pixelWidth(), run.pixelHeight(), px);
        }
    }

    private static View view(HostFont font, List<ErrorReport> errors) {
        return BulixEngine.html("<body style='margin:0'><canvas id=c width=200 height=100 style='display:block'></canvas>").size(200, 100).clearColor(0xFFFFFFFF).onError(errors::add)
                .extension(ctx -> ctx.resources().fonts(name -> name.equals("box") ? font : null)).build();
    }

    private static CanvasRenderingContext2D context(View v) {
        CanvasRenderingContext2D g = (CanvasRenderingContext2D) ((HTMLCanvasElement) v.window().getDocument().getElementById("c")).getContext("2d");
        g.setFont("20px Box");
        return g;
    }

    /** 塗った範囲 {@code x,y,幅,高さ} と、その真ん中の色。 */
    private static String inked(View v) {
        v.frame(v.now() + 16, true);
        int[] px = v.pixels();
        int l = 200, t = 100, r = -1, b = -1;
        for (int y = 0; y < 100; y++) {
            for (int x = 0; x < 200; x++) {
                if (px[y * 200 + x] == 0xFFFFFFFF) continue;
                l = Math.min(l, x);
                t = Math.min(t, y);
                r = Math.max(r, x);
                b = Math.max(b, y);
            }
        }
        if (r < 0) return "none";
        int c = px[(t + b) / 2 * 200 + (l + r) / 2];
        return l + "," + t + "," + (r - l + 1) + "," + (b - t + 1) + " " + (c >> 16 & 0xFF) + "," + (c >> 8 & 0xFF) + "," + (c & 0xFF);
    }

    @Test
    void textIsMeasuredPlacedAndColoured() {
        Boxes font = new Boxes();
        List<ErrorReport> errors = new ArrayList<>();
        try (View v = view(font, errors)) {
            CanvasRenderingContext2D g = context(v);
            assertEquals(36, g.measureText("abc").getWidth(), 0.01, "3 字 × 6 px × (20 / 10)");
            g.setFillStyle("#0080ff");
            g.fillText("abc", 10, 50);
            assertEquals("10,34,36,20 0,128,255", inked(v), "ベースライン 50 の上に 16 px、下に 4 px");
            HostTextRun run = font.runs.getLast();
            assertEquals("abc", run.text());
            assertEquals(20f, run.fontSize(), 0.01f);
            assertEquals(0xFF0080FF, run.color());
            assertEquals(List.of(), errors);
        }
    }

    @Test
    void alignmentTransformsAndGradientsApply() {
        try (View v = view(new Boxes(), new ArrayList<>())) {
            CanvasRenderingContext2D g = context(v);
            g.setFillStyle("#ff0000");
            g.setTextAlign("center");
            g.setTextBaseline("top");
            g.fillText("ab", 100, 10);
            assertEquals("88,10,24,20 255,0,0", inked(v));

            g.clearRect(0, 0, 200, 100);
            g.setTextAlign("left");
            g.setTextBaseline("alphabetic");
            g.save();
            g.scale(2, 2);
            g.fillText("ab", 10, 30);
            g.restore();
            assertEquals("20,28,48,40 255,0,0", inked(v), "倍率を掛けた大きさで描かせる");

            g.clearRect(0, 0, 200, 100);
            var fill = g.createLinearGradient(0, 0, 200, 0);
            fill.addColorStop(0, "#00ff00");
            fill.addColorStop(1, "#00ff00");
            g.setFillStyle(fill);
            g.fillText("ab", 10, 50);
            assertEquals("10,34,24,20 0,255,0", inked(v), "グラデーションは、字形の形だけを使って塗る");

            g.clearRect(0, 0, 200, 100);
            g.setFillStyle("#ff0000");
            g.beginPath();
            g.rect(0, 0, 20, 100);
            g.clip();
            g.fillText("ab", 10, 50);
            assertEquals("10,34,10,20 255,0,0", inked(v), "切り抜きが効く");
        }
    }

    /** {@link HostFont#rasterize} を実装しない書体: 測れるが描かず、書体ごとに 1 度だけ知らせる。面の外の文字は聞かない。 */
    @Test
    void aFontThatCannotRasterizeIsReportedOnce() {
        List<ErrorReport> errors = new ArrayList<>();
        HostFont plain = new HostFont() {
            @Override public float unitsPerEm() { return 10f; }
            @Override public float ascent() { return 8f; }
            @Override public float descent() { return 2f; }
            @Override public float advance(String text, boolean bold) { return 6f * text.length(); }
            @Override public HostDrawing draw(HostTextRun run) { return null; }
        };
        try (View v = view(plain, errors)) {
            CanvasRenderingContext2D g = context(v);
            g.fillText("abc", 10, 500);
            assertEquals(0, errors.size(), "面の外");
            for (int i = 0; i < 3; i++) g.fillText("abc", 10, 50);
            assertEquals("none", inked(v));
            assertEquals(1, errors.size());
            assertEquals(ErrorReport.Source.RENDERER, errors.getFirst().source());
            assertTrue(errors.getFirst().error() instanceof UnsupportedOperationException);
        }
    }
}
