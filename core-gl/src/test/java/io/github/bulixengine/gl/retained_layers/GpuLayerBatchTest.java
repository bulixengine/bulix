package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ⑦: 重ならない兄弟の不透明度の層を 1 枚にまとめて描いても（{@code GpuLayerBatch}）、1 枚ずつ重ねたときと同じ絵になること。
 * 基準は同じ GL の描画器で層の効果を画面全体に掛けるもの（{@link GpuRenderBackend#boundedLayers} を切ると、まとめない）。兄弟が重なる・
 * 外接矩形が前の兄弟を囲む・兄弟の中に層がある・混ぜる子孫・CPU が描く図形・間に親の項目がある・層の中でまとめる・上限を越える数を含む。部分の描き直しも
 * 全面の描画と比べる。GL を使えない環境ではスキップする。
 */
class GpuLayerBatchTest {
    private static final String BODY0 = "<html><body style='margin:0;background:#2a3b4c;font:12px sans-serif'>";
    private static final String CARD = ".c{position:absolute;width:40px;height:28px;background:#4a8;opacity:.75;border-radius:5px;color:#fff}"
            + ".c i{position:absolute;left:4px;top:4px;width:14px;height:8px;background:#fd4}";

    private static GpuRenderBackend probe;
    private static String unavailable;

    @BeforeAll
    static void probe() {
        try {
            probe = GpuBackends.gl(16, 16);
        } catch (Throwable t) {
            unavailable = t.toString();
        }
    }

    @AfterAll
    static void cleanup() {
        if (probe != null) probe.close();
    }

    private static Pixmap render(String body, int w, int h, float dpr, boolean bounded) {
        try (GpuRenderBackend g = GpuBackends.gl(w, h, dpr).boundedLayers(bounded)) {
            SoftwareRendering.renderHtml(BODY0 + body + "</body></html>", w, h, 10_000L, g);
            return g.pixmap().copy();
        }
    }

    private static String card(int x, int y, String extra, String inner) {
        return "<div class=c style='left:" + x + "px;top:" + y + "px;" + extra + "'><i></i>" + inner + "</div>";
    }

    private static Map<String, String> scenes() {
        Map<String, String> s = new LinkedHashMap<>();
        StringBuilder grid = new StringBuilder("<style>" + CARD + "</style>");
        for (int i = 0; i < 24; i++) grid.append(card(6 + (i % 6) * 50, 6 + (i / 6) * 34, "", "<b style='position:absolute;left:4px;top:13px'>" + i + "</b>"));
        s.put("離れたカード", grid.toString());

        StringBuilder row = new StringBuilder("<style>" + CARD + "</style>");
        for (int i = 0; i < 10; i++) row.append(card(6 + i * 28, 20 + (i % 3) * 9, "opacity:" + (0.4 + 0.05 * i), ""));
        s.put("重なる兄弟", row.toString());

        s.put("前の兄弟を囲む", "<style>" + CARD + "</style>" + card(130, 70, "", "")
                + "<div style='position:absolute;left:60px;top:60px;width:180px;height:50px;opacity:.6'>"
                + "<p style='position:absolute;margin:0;left:0;top:0;width:30px;height:50px;background:#e44'></p>"
                + "<p style='position:absolute;margin:0;left:150px;top:0;width:30px;height:50px;background:#44e'></p></div>");

        StringBuilder nested = new StringBuilder("<style>" + CARD + ".n{position:absolute;left:20px;top:10px;width:16px;height:14px;opacity:.5}"
                + ".n s{display:block;width:16px;height:7px;background:#f0f}</style>");
        for (int i = 0; i < 8; i++) nested.append(card(6 + i * 38, 30, "", "<div class=n><s></s><s style='background:#0ff'></s></div>"));
        s.put("兄弟の中の層", nested.toString());

        StringBuilder blend = new StringBuilder("<style>" + CARD + ".m{position:absolute;left:10px;top:6px;width:24px;height:16px;background:#f80;mix-blend-mode:multiply}</style>");
        for (int i = 0; i < 6; i++) blend.append(card(6 + i * 48, 40, "", "<div class=m></div>"));
        s.put("混ぜる子孫", blend.toString());

        // 兄弟の中の層・混ぜる子孫が前の兄弟の上へはみ出す（入れ子の層は描いた後に範囲を足し、混ぜる層は描く先の画素を読む）
        StringBuilder over = new StringBuilder("<style>" + CARD + ".o{position:absolute;left:-30px;top:6px;width:40px;height:14px;opacity:.6}"
                + ".o s{display:block;width:40px;height:7px;background:#f0f}"
                + ".x{position:absolute;left:-26px;top:4px;width:34px;height:18px;background:#f80;mix-blend-mode:difference}</style>");
        for (int i = 0; i < 5; i++) over.append(card(10 + i * 50, 30, "", "<div class=o><s></s><s style='background:#0ff'></s></div>"));
        for (int i = 0; i < 5; i++) over.append(card(10 + i * 50, 110, "", "<div class=x></div>"));
        s.put("前の兄弟へはみ出す層", over.toString());

        // GPU が断って CPU が描く図形（せん断）が兄弟の中にある（CPU の画素を兄弟の層へ重ねる）
        StringBuilder skew = new StringBuilder("<style>" + CARD + ".k{position:absolute;left:18px;top:12px;width:16px;height:10px;background:#c0f;transform:skewX(25deg)}</style>");
        for (int i = 0; i < 8; i++) skew.append(card(6 + i * 38, 60, "", "<div class=k></div>"));
        s.put("CPU が描く図形", skew.toString());

        StringBuilder between = new StringBuilder("<style>" + CARD + "</style>");
        for (int i = 0; i < 6; i++) {
            between.append(card(6 + i * 50, 20, "", ""));
            between.append("<div style='position:absolute;left:").append(20 + i * 50).append("px;top:30px;width:30px;height:30px;background:#c33'></div>");
        }
        s.put("間に親の項目", between.toString());

        StringBuilder inLayer = new StringBuilder("<style>" + CARD + "</style><div style='position:absolute;left:10px;top:10px;width:300px;height:180px;opacity:.7;background:#123'>");
        for (int i = 0; i < 12; i++) inLayer.append(card(4 + (i % 4) * 70, 4 + (i / 4) * 50, "", ""));
        s.put("層の中の兄弟", inLayer.append("</div>").toString());

        StringBuilder many = new StringBuilder("<style>.d{position:absolute;width:14px;height:10px;background:#9cf;opacity:.6;border-radius:3px}"
                + ".d i{display:block;width:6px;height:4px;background:#036}</style>");
        for (int i = 0; i < 150; i++) {
            many.append("<div class=d style='left:").append(2 + (i % 15) * 21).append("px;top:").append(2 + (i / 15) * 19)
                    .append("px;opacity:").append(0.3 + (i % 7) * 0.1).append("'><i></i></div>");
        }
        s.put("上限を越える数", many.toString());

        StringBuilder shadow = new StringBuilder("<style>" + CARD + ".c{box-shadow:0 3px 6px rgba(0,0,0,.6)}</style>");
        for (int i = 0; i < 10; i++) shadow.append(card(10 + (i % 5) * 60, 20 + (i / 5) * 70, "", "<b style='position:absolute;left:3px;top:12px'>Ab</b>"));
        s.put("影と文字", shadow.toString());
        return s;
    }

    private static int maxDiff(Pixmap a, Pixmap b, int[] where) {
        int max = 0;
        for (int y = 0; y < a.height(); y++) {
            for (int x = 0; x < a.width(); x++) {
                int p = a.get(x, y), q = b.get(x, y);
                for (int sh = 0; sh <= 24; sh += 8) {
                    int d = Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF));
                    if (d > max) {
                        max = d;
                        where[0] = x;
                        where[1] = y;
                    }
                }
            }
        }
        return max;
    }

    @Test
    void batchedSiblingLayersMatchLayersCompositedOneByOne() {
        Assumptions.assumeTrue(probe != null, "OpenGL を使えない: " + unavailable);
        for (Map.Entry<String, String> sc : scenes().entrySet()) {
            for (float dpr : new float[]{1f, 2f}) {
                Pixmap one = render(sc.getValue(), 320, 200, dpr, false);
                Pixmap batched = render(sc.getValue(), 320, 200, dpr, true);
                int[] at = new int[2];
                int d = maxDiff(one, batched, at);
                assertTrue(d <= 2, "まとめた層で絵が変わった（" + sc.getKey() + "、dpr " + dpr + "）: 最大差 " + d + "、位置 " + at[0] + "," + at[1]
                        + " 1 枚ずつ=" + Integer.toHexString(one.get(at[0], at[1])) + " まとめた=" + Integer.toHexString(batched.get(at[0], at[1])));
            }
        }
    }

    @Test
    void theScenesReallyDrawTheirLayers() {
        Assumptions.assumeTrue(probe != null, "OpenGL を使えない: " + unavailable);
        Pixmap blank = render("", 320, 200, 1f, true);
        for (Map.Entry<String, String> sc : scenes().entrySet()) {
            int[] at = new int[2];
            assertTrue(maxDiff(blank, render(sc.getValue(), 320, 200, 1f, true), at) > 40, "場面「" + sc.getKey() + "」が背景から変わっていない");
        }
    }

    /** 動く部品が重なる兄弟と離れた兄弟の上を通る: 描き直す範囲の中でまとめても、全面の描画と同じ。 */
    @Test
    void partialRepaintOverBatchedSiblingsMatchesAFullRepaint() {
        Assumptions.assumeTrue(probe != null, "OpenGL を使えない: " + unavailable);
        StringBuilder b = new StringBuilder("<style>" + CARD + "@keyframes mv{from{transform:translate(0,0)}to{transform:translate(220px,30px)}}"
                + ".mv{position:absolute;left:10px;top:50px;width:20px;height:16px;background:#fff;animation:mv 600ms linear infinite alternate}</style>");
        for (int i = 0; i < 9; i++) b.append(card(6 + i * 34, 40 + (i % 2) * 14, "", ""));
        for (int i = 0; i < 5; i++) b.append(card(20 + i * 60, 100, "", ""));
        PartialRepaintCheck.check(BODY0 + b + "<div class=mv></div></body></html>", 320, 160, 1.5f, 14, 37, GpuBackends::gl);
    }
}
