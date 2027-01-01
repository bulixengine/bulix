package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * コンテナクエリのコンテナは要素の算出値で決まる（BX-399B・不具合 41）: 規則に {@code container-type} の宣言が無く、{@code style} 属性か
 * {@code var()} だけがコンテナを作る頁でも、{@code cqw}・{@code cqh}・{@code @container} はそのコンテナを基準にする。
 */
class ContainerInStyleAttributeTest {
    private static final String UNITS = "body{margin:0}.in{width:50cqw;height:50cqh;background:red}",
            QUERY = UNITS + "@container (min-width:150px){.in{background:lime}}";

    @Test
    void aContainerDeclaredOnlyInTheStyleAttributeIsTheBasis() {
        for (String type : new String[]{"container-type:size", "container:x/size", "--t:size;container-type:var(--t)"}) {
            String body = "<div id=c style='" + type + ";width:200px;height:80px'><div class=in id=i></div></div>";
            assertEquals("100x40 ffff0000", box(UNITS, body, null), type);
            assertEquals("100x40 ff00ff00", box(QUERY, body, null), type);
        }
    }

    @Test
    void aContainerThatAppearsLaterIsTheBasis() {
        String plain = "width:200px;height:80px", container = "container-type:size;" + plain;
        for (String css : new String[]{UNITS, QUERY}) {
            String on = css.equals(QUERY) ? "ff00ff00" : "ffff0000";
            assertEquals("100x40 " + on, box(css, "<div id=c style='" + plain + "'><div class=in id=i></div></div>", container), css);
            assertEquals("200x150 ffff0000", box(css, "<div id=c style='" + container + "'><div class=in id=i></div></div>", plain), css);
            assertEquals("50x40 ffff0000", box(css, "<div id=c style='" + container + "'><div class=in id=i></div></div>",
                    "container-type:size;width:100px;height:80px"), css);
        }
    }

    /** {@code #i} の大きさと左上の色（{@code change} なら 2 フレーム目の前に {@code #c} の {@code style} をそれに替える）。 */
    private static String box(String css, String body, String change) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(400, 300, 1f);
             StandaloneHost host = new StandaloneHost("<html><head><style>" + css + "</style></head><body>" + body + "</body></html>", 400, 300, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            if (change != null) {
                ((HtmlElement) ((HtmlDocument) host.root().nodeDocument()).getElementById("c")).setAttribute("style", change);
                host.frame(1016, sw, true);
            }
            int first = sw.pixmap().get(0, 0), w = 0, h = 0;
            while (w < 400 && sw.pixmap().get(w, 0) == first) w++;
            while (h < 300 && sw.pixmap().get(0, h) == first) h++;
            return w + "x" + h + " " + Integer.toHexString(first);
        }
    }
}
