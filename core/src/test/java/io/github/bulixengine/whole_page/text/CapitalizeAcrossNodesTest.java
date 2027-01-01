package io.github.bulixengine.whole_page.text;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@code text-transform: capitalize} の語の頭は、前の節の文字で決まる（BX-399B・不具合 47）: {@code capitalize} をどこに書いても（規則・{@code style}
 * 属性・{@code var()}）、前の文字が変われば後ろの字も最初から組んだ頁と同じになる。
 */
class CapitalizeAcrossNodesTest {
    @Test
    void theLetterFollowsTheTextBeforeIt() {
        for (String[] c : new String[][]{{".c{text-transform:capitalize}", ""}, {"", "text-transform:capitalize"}, {".c{text-transform:var(--t)}", "--t:capitalize"},
                {".c{text-transform:var(--t)}p{--t:capitalize}", ""}}) {
            for (String[] text : new String[][]{{"foo", "foo "}, {"foo ", "foo"}}) {
                int[] after = pixels(c, text[1], null);
                assertFalse(java.util.Arrays.equals(pixels(c, text[0], null), after), "見本の変化が見えない");
                assertArrayEquals(after, pixels(c, text[0], text[1]), c[0] + " / " + c[1] + " " + text[0] + "→" + text[1]);
            }
        }
    }

    private static int[] pixels(String[] css, String text, String change) {
        String page = "<html><head><style>" + css[0] + "</style></head><body><p><span id=a>" + text + "</span><span class=c style='" + css[1] + "'>bar</span></p></body></html>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 60, 1f); StandaloneHost host = new StandaloneHost(page, 200, 60, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            if (change != null) {
                ((HtmlElement) ((HtmlDocument) host.root().nodeDocument()).getElementById("a")).setTextContent(change);
                host.frame(1016, sw, true);
            }
            int[] out = new int[200 * 60];
            for (int i = 0; i < out.length; i++) out[i] = sw.pixmap().get(i % 200, i / 200);
            return out;
        }
    }
}
