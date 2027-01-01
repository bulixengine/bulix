package io.github.bulixengine.demo.nohtml;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.api.ui.css.CssCheck;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * デモ {@link NoHtmlSiteApp} の Java で書いたスタイルシート（{@link NoHtmlSiteStyles}。55 のクラスとテーマ）を診断に掛けると、
 * 同名の別定義・同じ詳細度の競合・未定義と未使用のカスタムプロパティ・捨てた宣言・生の値・{@code !important} が 1 つも無い（BX-364B）。
 */
class NoHtmlSiteStylesTest {

    @Test
    void theDemoStylesheetHasNoFindings() {
        try (StandaloneHost host = new StandaloneHost("<html><body></body></html>", 1100, 760, FontResolver.FALLBACK)) {
            host.clock(new Clock.Manual());
            NoHtmlSiteApp.wire(host);
            host.frame(0, new SoftwareRenderBackend(1100, 760), true);
            var doc = host.document();
            assertTrue(doc.getAdoptedStyleSheets().size() > 20, "クラスの規則が採用されている");
            assertEquals(java.util.List.of(), CssCheck.run(doc, NoHtmlSiteStyles.ALL));
        }
    }
}
