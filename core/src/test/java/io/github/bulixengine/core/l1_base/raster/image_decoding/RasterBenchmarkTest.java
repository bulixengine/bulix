package io.github.bulixengine.core.l1_base.raster.image_decoding;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l2_document.svg.SvgImage;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-023 のソフトウェア描画の実測（{@code ./gradlew :core:test --tests "*RasterBenchmarkTest" -Dbenchmark.enforce=true}）。厳密な閾値は benchmark.enforce=true のときだけ判定する
 * （通常の {@code test} は値を出すだけ。GC や他テストの負荷で実時間が揺れるため）。
 *
 * 予算は「1 フレーム（16.7ms）に何回入るか」から逆算した広めの上限: ラスタライズは寸法が変わったときと初回だけで、
 * 同じ内容・寸法は {@link RasterImageStore} から引くだけ（署名の計算とハッシュ引き）にしたい。
 */
class RasterBenchmarkTest {

    private static final boolean ENFORCE = Boolean.getBoolean("benchmark.enforce");

    private static String icon() {
        StringBuilder sb = new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 100'>"
                + "<defs><linearGradient id='g' x1='0' y1='0' x2='1' y2='1'><stop offset='0' stop-color='#f80'/>"
                + "<stop offset='1' stop-color='#08f'/></linearGradient></defs>"
                + "<rect width='100' height='100' rx='16' fill='url(#g)'/>");
        for (int i = 0; i < 20; i++) {
            sb.append("<circle cx='").append(10 + i * 4).append("' cy='").append(20 + (i % 5) * 12)
                    .append("' r='6' fill='white' fill-opacity='.6' stroke='#123' stroke-width='1.5'/>");
        }
        sb.append("<path d='M10 90 C 30 50, 70 130, 90 70 S 60 20, 20 40' fill='none' stroke='#fff' stroke-width='4' stroke-linecap='round'/>");
        return sb.append("</svg>").toString();
    }

    private static double medianMs(int runs, Runnable r) {
        for (int i = 0; i < 3; i++) r.run();
        double[] t = new double[runs];
        for (int i = 0; i < runs; i++) {
            long s = System.nanoTime();
            r.run();
            t[i] = (System.nanoTime() - s) / 1e6;
        }
        Arrays.sort(t);
        return t[runs / 2];
    }

    @Test
    void svgRasterizeCostAndCachedLookupCost() {
        SvgImage img = SvgImage.parse(icon());
        double r64 = medianMs(15, () -> img.rasterize(64, 64, 0xFF000000, null, null));
        double r256 = medianMs(15, () -> img.rasterize(256, 256, 0xFF000000, null, null));
        var first = io.github.bulixengine.core.l2_document.svg.SvgSnapshot.copyOf(img.root(), null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, null);
        // 同じ内容の写しを引き直す費用（署名を計算して前回の写しを返す。箱の組み立てがコンパイルのたびに払う）
        double sig = medianMs(200, () -> io.github.bulixengine.core.l2_document.svg.SvgSnapshot.copyOf(img.root(), null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), null, first));
        double parse = medianMs(30, () -> SvgImage.parse(icon()));
        System.out.printf("%n[BX-023 benchmark] svg 22 shapes+gradient: raster 64px %.2f ms, 256px %.2f ms, signature %.3f ms, parse %.2f ms%n",
                r64, r256, sig, parse);
        if (ENFORCE) {
            assertTrue(r64 < 20, "64px のラスタライズが遅い: " + r64);
            assertTrue(r256 < 60, "256px のラスタライズが遅い: " + r256);
            assertTrue(sig < 0.2, "署名の計算が遅い（キャッシュ引きのたびに払う）: " + sig);
        }
    }

    @Test
    void canvasPrimitiveCosts() {
        CanvasRenderingContext2D c = new CanvasRenderingContext2D(300, 150);
        double rects = medianMs(15, () -> {
            for (int i = 0; i < 500; i++) {
                c.fillStyle("#" + String.format("%06x", i * 977 & 0xFFFFFF));
                c.fillRect(i % 280, (i * 7) % 130, 20, 20);
            }
        });
        double strokes = medianMs(15, () -> {
            c.beginPath();
            c.moveTo(0, 0);
            for (int i = 0; i < 200; i++) c.lineTo(i * 1.5, (i * 37) % 150);
            c.lineWidth(2);
            c.stroke();
        });
        double arcs = medianMs(15, () -> {
            for (int i = 0; i < 50; i++) {
                c.beginPath();
                c.arc(30 + i * 4, 75, 25, 0, Math.PI * 2, false);
                c.fill();
            }
        });
        double imageData = medianMs(15, () -> c.putImageData(c.getImageData(0, 0, 300, 150), 0, 0));
        System.out.printf("[BX-023 benchmark] canvas 300x150: 500 fillRect %.2f ms, 200-segment stroke %.2f ms, 50 arcs (r25) %.2f ms, get+putImageData %.2f ms%n",
                rects, strokes, arcs, imageData);
        if (ENFORCE) {
            assertTrue(rects < 20, "fillRect 500 回: " + rects);
            assertTrue(strokes < 15, "200 区間の線: " + strokes);
            assertTrue(arcs < 10, "円 50 個: " + arcs);
            assertTrue(imageData < 10, "ImageData の往復: " + imageData);
        }
    }

    @Test
    void displayListWithInlineSvgsReusesTheRasterAcrossBuilds() {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 40; i++) html.append("<svg width='48' height='48' viewBox='0 0 100 100'>").append(icon(), icon().indexOf("<defs>"), icon().length()).append("<span>x</span>");
        Document doc = DocumentLoader.parseDocument("<html><head><style>body{margin:0}</style></head><body>" + html + "</body></html>", "", 800, 600);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 800, 600, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        RasterImageStore.clear();
        double first = medianMs(1, () -> TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 800, 600, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState())));
        double warm = medianMs(15, () -> TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 800, 600, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState())));
        System.out.printf("[BX-023 benchmark] display list with 40 inline svgs: cold %.2f ms, warm (raster cached) %.2f ms, rasters stored %d%n",
                first, warm, RasterImageStore.size());
        assertTrue(RasterImageStore.size() >= 1);
        if (ENFORCE) {
            assertTrue(warm < 10, "ラスタライズ済みの SVG 40 個の表示リスト: " + warm);
        }
    }
}
