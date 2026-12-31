package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import org.junit.jupiter.api.Test;

/**
 * BX-209F: 描くフレームは項目ごとの写し・字の色の表を作らず、使い回す置き場を使う。置き場を使い回しても絵が変わらないこと。
 * <ul>
 *   <li>走査器が待たせる項目（部品が 1 つの不透明度のグループ）は走査器の置き場へ写す。待たせた後に組み立ての読み口が描かない項目（不透明度 0）で
 *       書き換わっても、待たせた項目は自分の中身で描く</li>
 *   <li>字の色の表（被覆率 → 色）は文字の描画器の置き場から引く。溜めた画素命令が参照する表は、命令を実行するまで書き換えない（溜めずにその場で
 *       実行する経路と同じ画素。置き場の上限より多くの色が 1 つのフレームに並んでも）</li>
 * </ul>
 */
class DrawScratchReuseTest {
    private static final int W = 320, H = 240;

    @Test
    void pendingItemKeepsItsContentWhenItemsThatAreNotDrawnFollow() {
        String head = "<style>body{margin:0;background:#fff}.b{width:60px;height:40px}</style>"
                + "<div style='opacity:.5'><div class=b style='background:#e00'></div></div>";
        String tail = "<div class=b style='background:#0a0'></div>";
        // 不透明度 0 の箱の部品は組み立ての読み口に組まれるが描かれない（待たせた赤の項目を、その中身で描いてはならない）
        int[] withHidden = pixels(head + "<div style='opacity:0'><div class=b style='background:#00e'></div></div>" + tail);
        int[] withSpacer = pixels(head + "<div style='opacity:0'><div class=b></div></div>" + tail);
        assertArrayEquals(withSpacer, withHidden, "待たせた項目の画素が、後に組んだ描かない項目で変わった");
        int red = withHidden[20 * W + 30];
        assertTrue(((red >>> 16) & 0xFF) > 200 && (red & 0xFF) < 160 && ((red >>> 8) & 0xFF) < 160, "前提: 半透明の赤を描いた: "
                + Integer.toHexString(red));
    }

    @Test
    void glyphColorTablesAreNotOverwrittenBeforeTheirOpsRun() {
        StringBuilder sb = new StringBuilder("<style>body{margin:0;background:#fff;font:12px sans-serif}span{display:inline}</style><p>");
        // 置き場の上限（64）より多い色を交互に並べる（同じ色が溜めた命令の間に戻る分と、置き場の外に作る分の両方を通す）
        for (int i = 0; i < TextRaster.MAX_LUTS + 40; i++) {
            int c = (i * 0x3a5f1) & 0xFFFFFF;
            sb.append("<span style='color:#").append(String.format("%06x", c)).append("'>Ag").append(i % 7).append("</span>");
            if (i % 3 == 0) sb.append("<span style='color:#c02'>x</span>");
        }
        String html = sb.append("</p>").toString();
        int[] immediate = pixels(html, SceneRasterizer.Switches.DEFAULT.withStrips(false));
        int[] strips = pixels(html, SceneRasterizer.Switches.DEFAULT);
        assertArrayEquals(immediate, strips, "溜めた字の命令が参照する色の表が、実行する前に書き換わった");
        int inked = 0;
        for (int p : strips) if (p != 0xFFFFFFFF) inked++;
        assertTrue(inked > 500, "前提: 文字を描いた: " + inked);
    }

    private static int[] pixels(String html) {
        return pixels(html, SceneRasterizer.Switches.DEFAULT);
    }

    private static int[] pixels(String html, SceneRasterizer.Switches switches) {
        SoftwareRenderBackend b = SoftwareRendering.renderHtml(html, W, H, 0L, new SoftwareRenderBackend(W, H, 1f, switches));
        try {
            return b.pixmap().pixels().clone();
        } finally {
            b.close();
        }
    }
}
