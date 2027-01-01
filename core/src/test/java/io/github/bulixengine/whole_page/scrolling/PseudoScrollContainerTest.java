package io.github.bulixengine.whole_page.scrolling;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * スクロールコンテナの疑似要素（{@code ::before { overflow: auto }}。BX-399B・不具合 39）: 箱に DOM の節が無いので、スクロール量を持たず、中身を
 * 1 つの節にまとめる対象にもならない。同じ見た目の要素の頁と同じ絵になる。
 */
class PseudoScrollContainerTest {
    private static final int W = 200, H = 160;

    @Test
    void aScrollablePseudoElementPaintsLikeAnElement() {
        List<String> failed = new ArrayList<>();
        for (String pseudo : new String[]{"before", "after"}) {
            for (String overflow : new String[]{"auto", "scroll", "hidden", "clip"}) {
                for (String direction : new String[]{"ltr", "rtl"}) {
                    for (String text : new String[]{"ab", "ab cd ef gh ij kl mn op qr st uv"}) {
                        for (String size : new String[]{"width:60px;height:40px", "width:59.7px;height:40.3px", "height:40px", "width:60px"}) {
                            String box = "display:block;background:#caa;color:#024;overflow:" + overflow + ";" + size;
                            String id = String.join(" ", pseudo, overflow, direction, text.length() > 2 ? "あふれる" : "収まる", size);
                            String css = "body{margin:0;font:20px/25px sans-serif;direction:" + direction + "}.p{width:90px}";
                            try {
                                int[] want = pixels(css + ".b{" + box + "}", "<div class=p><div class=b>" + text + "</div></div>");
                                int[] got = pixels(css + ".p::" + pseudo + "{content:'" + text + "';" + box + "}", "<div class=p></div>");
                                if (!java.util.Arrays.equals(want, got)) failed.add(id + ": 絵が違う");
                            } catch (RuntimeException | AssertionError e) {
                                failed.add(id + ": " + e);
                            }
                        }
                    }
                }
            }
        }
        assertEquals("", String.join("\n", failed));
    }

    private static int[] pixels(String css, String body) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f);
             StandaloneHost host = new StandaloneHost("<html><head><style>" + css + "</style></head><body>" + body + "</body></html>", W, H, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            host.frame(1016, sw, true);
            int[] out = new int[W * H];
            for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) out[y * W + x] = sw.pixmap().get(x, y);
            return out;
        }
    }
}
