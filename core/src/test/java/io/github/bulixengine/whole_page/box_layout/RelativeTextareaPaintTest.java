package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 親相対の項目（MOD の面が描く {@code relativeElements()}）でも、textarea の文字が絶対座標の項目と同じに描かれる。
 *
 * <p>何が壊れていたか: textarea の文字を箱で切る矩形を、項目の座標（親相対）のまま根の姿勢で解いていたため、
 * 原点から離れた textarea では切る矩形がずれて文字が全部切り落とされていた（BX-172 で MOD をコアの描画だけにして見つかった）。
 */
class RelativeTextareaPaintTest {

    private static final String HTML = "<html><body style='margin:0;background:#000'><div style='margin:30px 40px;padding:12px'>"
            + "<textarea style='width:150px;height:44px;font-size:14px;color:#fff;background:#222;border:0'>line one\nline two</textarea>"
            + "</div></body></html>";

    @Test
    void textareaTextIsPaintedFromParentRelativeItems() {
        Assumptions.assumeTrue(SystemFonts.system().resolve(null) instanceof OutlineFontFace, "no system fonts");
        try (StandaloneHost v = new StandaloneHost(HTML, 300, 160, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(300, 160, 1f)) {
            v.frame(0, sw, true);
            List<TestItem> rel = TestItems.of(v.ui());
            assertTrue(rel.stream().anyMatch(i -> "line two".equals(i.text())), "textarea の 2 行目の項目がある");
            // 親相対の命令をシーンから描いた画素（BX-209B で列だけのフレームを消したので、絶対座標に直した列との比べは無くした）
            Pixmap painted = sw.pixmap();
            int lit = 0;
            for (int y = 0; y < 160; y++) {
                for (int x = 0; x < 300; x++) {
                    if (((painted.getStraight(x, y) >> 16) & 0xFF) > 150) lit++;
                }
            }
            assertTrue(lit > 50, "textarea の文字が描かれていない（明るい画素 " + lit + "）");
        }
    }
}
