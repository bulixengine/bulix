package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * ルート要素自身の {@code rem}・{@code rlh}（CSS Values 4 §6.1.1。BX-399B・不具合 46）: {@code font-size}（と {@code line-height} の {@code rlh}）だけが
 * 初期値を基準にし、ほかのプロパティはルート要素の算出値を基準にする。以前はどれも初期値の 16px で解き、{@code html} の余白が子の {@code rem} と違った。
 */
class RootUnitsOnTheRootTest {
    @Test
    void lengthsOnTheRootUseItsOwnFontSizeAndLineHeight() {
        assertEquals(60, left("font-size:20px;padding-left:3rem"), 0.02);
        assertEquals(96, left("font-size:2rem;padding-left:3rem"), 0.02, "font-size の rem は初期値の 16px");
        assertEquals(120, left("font-size:20px;line-height:2;padding-left:3rlh"), 0.02);
        assertEquals(120, left("font-size:20px;line-height:2rem;padding-left:3rlh"), 0.02, "line-height の rem は算出した字の大きさ");
        assertEquals(60, left("font-size:20px;--len:3rem;padding-left:var(--len)"), 0.02, "登録した変数");
    }

    /** 字の大きさが変わったフレームも、最初から作った面と同じ。 */
    @Test
    void theRootFollowsItsOwnChange() {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 300, 1f); StandaloneHost host = host("font-size:20px;padding-left:3rem")) {
            host.frame(1000, sw, true);
            host.document().getDocumentElement().setAttribute("style", "font-size:30px;padding-left:3rem");
            host.frame(1016, sw, true);
            assertEquals(90, host.document().getElementById("t").getBoundingClientRect().getLeft(), 0.02);
        }
    }

    private static double left(String root) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 300, 1f); StandaloneHost host = host(root)) {
            host.frame(1000, sw, true);
            return host.document().getElementById("t").getBoundingClientRect().getLeft();
        }
    }

    private static StandaloneHost host(String root) {
        StandaloneHost host = new StandaloneHost("<html style='" + root + "'><head><style>@property --len{syntax:'<length>';inherits:false;initial-value:0px}"
                + "body{margin:0}</style></head><body><div id=t>x</div></body></html>", 400, 300, FontResolver.FALLBACK);
        host.clock(new Clock.Manual());
        return host;
    }
}
