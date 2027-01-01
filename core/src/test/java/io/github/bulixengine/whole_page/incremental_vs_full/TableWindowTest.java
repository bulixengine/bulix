package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表の行の帯をスクロールの窓の外では組まない（BX-354）: 行グループ・行の背景（セルの中だけに塗る {@code TablePartBackground}）、
 * {@code rowspan}、枠線を重ねる表が、窓の外も全部組む面（表に恒等の {@code translate} を置いて窓を外した面。描く絵は同じ）と画素で一致する。
 */
class TableWindowTest {
    private static final int W = 360, H = 480, ROWS = 1500;

    private static String html(boolean full, boolean collapse) {
        StringBuilder sb = new StringBuilder(ROWS * 80);
        sb.append("<style>body{margin:8px;font-size:13px} table{border-spacing:2px").append(collapse ? ";border-collapse:collapse" : "").append("}")
                .append(" tbody{background:#dfe} tr.b{background:#fdd} td{padding:2px 4px;border:1px solid #888} td.w{border:3px solid #36c}")
                .append(full ? " #t{translate:0px 0px}" : "").append("</style>")
                .append("<div id=scroller style='height:400px;overflow-y:auto'><table id=t><thead><tr><td>h</td><td>h2</td></tr></thead><tbody id=tb>\n");
        for (int i = 0; i < ROWS; i++) {
            sb.append("<tr").append(i % 3 == 0 ? " class=b" : "").append("><td").append(i % 50 == 7 ? " rowspan=3" : "").append(i % 7 == 0 ? " class=w" : "")
                    .append(">row ").append(i).append("</td>");
            if (i % 50 != 8 && i % 50 != 9) sb.append("<td>").append(i % 11).append("</td>");
            sb.append("</tr>\n");
        }
        return sb.append("</tbody></table></div>").toString();
    }

    private static StandaloneHost open(boolean full, boolean collapse) {
        StandaloneHost v = new StandaloneHost(html(full, collapse), W, H, FontResolver.FALLBACK);
        v.clock(new io.github.bulixengine.core.l1_base.primitives.Clock.Manual());
        return v;
    }

    private static int[] fresh(StandaloneHost v, long now) {
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(now, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    private static String diff(int[] want, int[] got) {
        int n = 0, first = -1;
        for (int i = 0; i < want.length; i++) if (want[i] != got[i] && n++ == 0) first = i;
        return n == 0 ? "" : n + " 画素が違う（最初は " + first % W + "," + first / W + "）";
    }

    private static int unbuilt(StandaloneHost v) {
        SceneLayer l = v.ui().scene().layerByNodeId(v.ui().findNode("tb").nodeId());
        int n = 0;
        for (SceneChunk c : l.children.chunks) if (c.isUnbuilt()) n++;
        return n;
    }

    @Test
    void scrolledTableFramesPaintTheSamePixelsAsTheFullyBuiltTable() {
        float[] stops = {0, 150, 300, 900, 4000, 4120, 12000, 999999, 2500, 0};
        for (boolean collapse : new boolean[]{false, true}) {
            try (StandaloneHost v = open(false, collapse); StandaloneHost ref = open(true, collapse);
                 SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
                long now = 1000;
                v.frame(now, live, true);
                StringBuilder report = new StringBuilder();
                for (float y : stops) {
                    for (StandaloneHost h : new StandaloneHost[]{v, ref}) ((HtmlElement) h.ui().findNode("scroller")).setScrollTop(y);
                    now += 16;
                    v.frame(now, live, false);
                    int[] want = fresh(ref, now);
                    String d = diff(want, live.pixmap().pixels());
                    if (!d.isEmpty()) report.append("\n  scrollTop=").append(y).append(": ").append(d);
                    String full = diff(want, fresh(v, now));
                    if (!full.isEmpty()) report.append("\n  scrollTop=").append(y).append("（全面）: ").append(full);
                    if (!collapse) assertTrue(unbuilt(v) > 0, "窓が効いている: scrollTop=" + y);
                }
                // 窓の外の行の変更（文字・行の背景）と窓の中の文字の変更
                for (StandaloneHost h : new StandaloneHost[]{v, ref}) {
                    ((HtmlElement) h.ui().findNode("tb")).children().stream().filter(n -> n instanceof HtmlElement).skip(1200).findFirst()
                            .ifPresent(n -> ((HtmlElement) n).setAttribute("style", "background:#00f"));
                }
                now += 16;
                v.frame(now, live, false);
                String d = diff(fresh(ref, now), live.pixmap().pixels());
                if (!d.isEmpty()) report.append("\n  窓の外の行の背景: ").append(d);
                assertEquals("", report.toString(), collapse ? "border-collapse" : "separate");
            }
        }
    }
}
