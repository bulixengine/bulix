package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.Corners;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.GoldenFiles;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;

/**
 * DisplayListBuilder の出力（ディスプレイリスト）を型付きテキストとして固定するゴールデンテスト。
 *
 * <p>BX-021 の描画合成化（レイヤー・合成・transform）によって描画の意味が変わらないこと
 * （および意図した変更の差分）をテキスト差分として追跡可能にする。
 */
public class DisplayListGoldenTest {

    private static final int VIEWPORT_W = 800;
    private static final int VIEWPORT_H = 600;

    @Test
    public void testShowcaseDisplayListGolden() {
        String html = GoldenFiles.readFixture("showcase.html");
        String displayList = dumpDisplayList(html, VIEWPORT_W, VIEWPORT_H);
        assertFalse(displayList.isEmpty());
        GoldenFiles.assertMatches("display-list/showcase.txt", displayList);
    }

    @Test
    public void testDecorationsDisplayListGolden() {
        String html = """
                <html>
                <head>
                  <style>
                    body { margin: 10px; background-color: #1a1a24; color: #ffffff; }
                    .card {
                      width: 200px; height: 120px; margin: 10px;
                      background-color: rgba(255, 255, 255, 0.1);
                      border: 2px solid #89b4fa; border-radius: 8px;
                      box-shadow: 4px 4px 8px rgba(0, 0, 0, 0.5);
                    }
                    .gradient-box {
                      width: 150px; height: 40px; margin: 10px;
                      background: linear-gradient(to right, #f38ba8, #a6e3a1);
                      border-radius: 4px;
                    }
                    .clipped-scroll {
                      width: 160px; height: 80px; overflow: hidden;
                      border: 1px dashed #f9e2af; border-radius: 6px;
                    }
                  </style>
                </head>
                <body>
                  <div id="c1" class="card">Card content</div>
                  <div id="g1" class="gradient-box"></div>
                  <div id="s1" class="clipped-scroll">
                    <div id="inner" style="height: 150px;">Tall content</div>
                  </div>
                </body>
                </html>
                """;
        String displayList = dumpDisplayList(html, 320, 300);
        assertFalse(displayList.isEmpty());
        GoldenFiles.assertMatches("display-list/decorations.txt", displayList);
    }

    @Test
    public void testFlexAndGridDisplayListGolden() {
        String html = """
                <html>
                <head>
                  <style>
                    body { margin: 8px; }
                    .flex-container {
                      display: flex; gap: 8px; width: 240px; padding: 4px;
                      border: 1px solid #333;
                    }
                    .flex-item { flex: 1; height: 30px; background-color: #89dceb; }
                    .grid-container {
                      display: grid; grid-template-columns: 60px 1fr; gap: 4px;
                      width: 200px; margin-top: 10px;
                    }
                    .grid-cell { height: 25px; background-color: #fab387; }
                  </style>
                </head>
                <body>
                  <div id="flex" class="flex-container">
                    <div id="f1" class="flex-item">F1</div>
                    <div id="f2" class="flex-item">F2</div>
                  </div>
                  <div id="grid" class="grid-container">
                    <div id="g1" class="grid-cell">A</div>
                    <div id="g2" class="grid-cell">B</div>
                  </div>
                </body>
                </html>
                """;
        String displayList = dumpDisplayList(html, 320, 240);
        assertFalse(displayList.isEmpty());
        GoldenFiles.assertMatches("display-list/flex-grid.txt", displayList);
    }

    public static String dumpDisplayList(String html, int viewportW, int viewportH) {
        Document doc = DocumentLoader.parseDocument(html, "", viewportW, viewportH);
        List<TestItem> elements = io.github.bulixengine.test_support.page_samples.TestItems.absolute(TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, viewportW, viewportH,
                FontResolver.FALLBACK)));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < elements.size(); i++) {
            TestItem e = elements.get(i);
            sb.append(String.format(Locale.ROOT, "%03d: [%s] %s rect=[%d,%d,%d,%d]",
                    i, e.id(), e.type(), e.x(), e.y(), e.width(), e.height()));
            if (e.color() != 0) sb.append(String.format(Locale.ROOT, " color=#%08X", e.color()));
            if (e.bgColor() != 0) sb.append(String.format(Locale.ROOT, " bg=#%08X", e.bgColor()));
            if (e.text() != null && !e.text().isEmpty()) {
                sb.append(" text=\"").append(escape(e.text())).append("\"");
            }
            if (e.radius() > 0) sb.append(" r=").append(e.radius());
            if (e.opacity() < 1.0f) sb.append(String.format(Locale.ROOT, " opacity=%.2f", e.opacity()));
            if (e.translateX() != 0 || e.translateY() != 0 || e.scaleX() != 1.0f || e.scaleY() != 1.0f || e.rotate() != 0) {
                sb.append(String.format(Locale.ROOT, " transform=[tx=%.1f,ty=%.1f,sx=%.2f,sy=%.2f,rot=%.1f]",
                        e.translateX(), e.translateY(), e.scaleX(), e.scaleY(), e.rotate()));
            }
            if (e.hasMeta()) {
                if (e.clipRect() != null) {
                    ClipRect c = e.clipRect();
                    sb.append(String.format(Locale.ROOT, " clip=[%.1f,%.1f,%.1f,%.1f]", c.minX(), c.minY(), c.maxX(), c.maxY()));
                }
                if (e.borderRadii() != null && e.borderRadii().hasRadius()) {
                    Corners cr = e.borderRadii();
                    sb.append(String.format(Locale.ROOT, " radii=[%d,%d,%d,%d]", cr.topLeft(), cr.topRight(), cr.bottomRight(), cr.bottomLeft()));
                    if (cr.isElliptical()) {
                        sb.append(String.format(Locale.ROOT, " radiiV=[%d,%d,%d,%d]", cr.topLeftV(), cr.topRightV(), cr.bottomRightV(), cr.bottomLeftV()));
                    }
                }
                if (e.shaderGradient() != null) {
                    var g = e.shaderGradient();
                    sb.append(String.format(Locale.ROOT, " shader=[kind=%d", g.kind()));
                    for (int c : g.colors()) sb.append(String.format(Locale.ROOT, ",#%08X", c));
                    sb.append(']');
                }
                if (e.roundedBorder() != null) {
                    RoundedBorderSpec rb = e.roundedBorder();
                    sb.append(String.format(Locale.ROOT, " roundedBorder=[w=%.1f,%.1f,%.1f,%.1f,c=#%08X,#%08X,#%08X,#%08X]",
                            rb.widthTop(), rb.widthRight(), rb.widthBottom(), rb.widthLeft(),
                            rb.colorTop(), rb.colorRight(), rb.colorBottom(), rb.colorLeft()));
                    if (rb.dashKind() != 0) sb.append(" dash=").append(rb.dashKind() == 1 ? "dashed" : "dotted");
                }
                var block = io.github.bulixengine.core.l4_paint.paint_item.TextProps.blockOf(e.textProps());
                if (block != io.github.bulixengine.core.l4_paint.paint_item.TextBlock.FLOW) sb.append(" block=").append(block);
                var f = e.figure();
                if (f != null) { // 部品の図形を項目の箱で解いた値（BX-323C ②）
                    sb.append(" figure=[");
                    for (int k = 0; k < f.size(); k++) {
                        if (k > 0) sb.append(';');
                        float w = e.width(), h = e.height();
                        sb.append(f.kind(k) == io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure.LINE ? "line" : "rect")
                                .append(String.format(Locale.ROOT, " %.1f,%.1f,%.1f,%.1f #%08X", f.len(k, 0, w, h), f.len(k, 1, w, h),
                                        f.len(k, 2, w, h), f.len(k, 3, w, h), f.color(k, e.color())));
                    }
                    sb.append(']');
                }
            }
            if (e.layer() != null) {
                LayerSpec layer = e.layer();
                sb.append(String.format(Locale.ROOT, " layer=[opacity=%.2f,filters=%d,blend=%s%s]", layer.opacity(),
                        layer.filters().size(), layer.blend().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-'), layer.isolate() ? ",isolate" : ""));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\"", "\\\"");
    }
}