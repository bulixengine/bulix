package io.github.bulixengine.whole_page.style_values;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@code transform-origin} のキーワードの軸（CSS Transforms 1 §6）: 1 語の {@code top}・{@code bottom} は縦の位置で、横は {@code center}。
 * 2 語は縦のキーワードが先でも（{@code top left}）横・縦に読む。以前は 1 語目を常に横として読み、{@code top} の箱が中心から縮んでいた
 * （瞼の {@code scaleY} が上からでなく目の真ん中の帯になった）。100×100 の箱を (20, 20) に置き、塗られた範囲を画素で見る。
 */
class TransformOriginKeywordTest {
    private static final String[][] CASES = {
        {"top", "scaleY(.5)", "20,20,120,70"},
        {"bottom", "scaleY(.5)", "20,70,120,120"},
        {"left", "scaleX(.5)", "20,20,70,120"},
        {"right", "scaleX(.5)", "70,20,120,120"},
        {"top left", "scale(.5)", "20,20,70,70"},
        {"left top", "scale(.5)", "20,20,70,70"},
        {"bottom right", "scale(.5)", "70,70,120,120"},
        {"top center", "scale(.5)", "45,20,95,70"},
        {"center bottom", "scale(.5)", "45,70,95,120"},
        {"0 100%", "scale(.5)", "20,70,70,120"},
        {"100% 0 0", "scale(.5)", "70,20,120,70"},
        // BX-330 ④: 式・ビューポートの単位・絶対の長さ（以前の写しの単位の表は中心にした: 45,45,95,95）
        {"calc(100% - 20px) 0", "scale(.5)", "60,20,110,70"},
        {"50vw 0", "scale(.5)", "55,20,105,70"},
        {"0 0.5in", "scale(.5)", "20,44,70,94"},
    };

    @Test
    void keywordsSetTheirOwnAxis() {
        List<String> want = new ArrayList<>(), got = new ArrayList<>();
        for (String[] c : CASES) {
            want.add(c[0] + " → " + c[2]);
            got.add(c[0] + " → " + paintedBox(c[0], c[1]));
        }
        assertEquals(want, got);
    }

    /** 塗られた範囲 {@code x0,y0,x1,y1}。 */
    private static String paintedBox(String origin, String transform) {
        String html = "<html><head><style>body{margin:0;background:#fff}"
                + "#b{position:absolute;left:20px;top:20px;width:100px;height:100px;background:#000;transform:" + transform
                + ";transform-origin:" + origin + "}</style></head><body><div id=b></div></body></html>";
        try (StandaloneHost view = new StandaloneHost(html, 140, 140, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(140, 140, 1f)) {
            view.frame(0, cpu, true);
            int x0 = 140, y0 = 140, x1 = -1, y1 = -1;
            for (int y = 0; y < 140; y++) {
                for (int x = 0; x < 140; x++) {
                    if ((cpu.pixmap().get(x, y) & 0xFF) < 128) {
                        x0 = Math.min(x0, x);
                        y0 = Math.min(y0, y);
                        x1 = Math.max(x1, x + 1);
                        y1 = Math.max(y1, y + 1);
                    }
                }
            }
            return x0 + "," + y0 + "," + x1 + "," + y1;
        }
    }
}
