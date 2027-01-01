package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 行の高さ 0 の行の字形は、行の箱（高さ 0）からはみ出して描く（CSS 2.2 §10.8.1: 行の高さは字形を切らない）。以前は文字の層が高さ 0 だと
 * 「自分を描かない」層になり（{@code SceneLayerProps} の大きさのある箱の判定）、字形ごと描かなかった（WPT CSS2/linebox の line-height-002
 * ほか 0 の単位違い 29 本・line-height-bleed-001・-002。BX-345 ⑥）。
 */
class ZeroLineHeightTextTest {
    private static final int W = 200, H = 120;

    private static String html(String lineHeight, String background) {
        return "<html><body style='margin:0;background:#fff'><div style='height:60px'></div>"
                + "<div id=t style='font-size:20px;width:30px;color:#000;line-height:" + lineHeight + ";background:" + background + "'>XX XX</div>"
                + "</body></html>";
    }

    /** 帯 {@code [y0, y1)} の暗い画素の数。 */
    private static int dark(Pixmap p, int y0, int y1) {
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = 0; x < W; x++) {
                int c = p.get(x, y);
                if (((c >> 16) & 0xFF) < 128 && ((c >> 8) & 0xFF) < 128 && (c & 0xFF) < 128) n++;
            }
        }
        return n;
    }

    @Test
    void glyphsOfZeroHeightLinesArePaintedAroundTheLine() {
        Pixmap p = SoftwareRendering.renderHtml(html("0", "transparent"), W, H, 1f, 1_000L).pixmap();
        // 2 行とも高さ 0 で y = 60 に重なる: 字形は y = 60 の上下へはみ出す
        assertTrue(dark(p, 45, 75) > 20, "行の高さ 0 の字形を描く");
        assertEquals(0, dark(p, 0, 40), "字形の外は塗らない");
    }

    @Test
    void theTextLayerReachesTheGlyphsSoCullingKeepsThem() {
        TestBoxes.Box div = TestBoxes.find(TestBoxes.layout(html("0", "transparent"), W, H), "t");
        TestBoxes.Box text = div.paintChildren().get(0);
        assertEquals(0f, text.h(), "文字の層は高さ 0");
        assertTrue(text.layer.hasNode(), "高さ 0 の文字の層も自分を描く");
        assertTrue(text.layer.boundsMinY <= -10f && text.layer.boundsMaxY >= 10f,
                "包含矩形は字形の上下（字の高さ）を含む: " + text.layer.boundsMinY + ".." + text.layer.boundsMaxY);
    }

    @Test
    void aZeroHeightBlockStillPaintsNoBackground() {
        // 箱の背景は大きさ 0 なら描かない（文字の層だけが高さ 0 でも描く）
        Pixmap p = SoftwareRendering.renderHtml("<html><body style='margin:0;background:#fff'><div style='height:60px'></div>"
                + "<div style='width:30px;height:0;background:#000'></div></body></html>", W, H, 1f, 1_000L).pixmap();
        assertEquals(0, dark(p, 0, H));
    }
}
