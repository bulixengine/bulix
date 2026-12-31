package io.github.bulixengine.core.l5_host.document_loading;

import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * カスケードの利用者の層（user origin）の順（CSS Cascade 5 §6.2・計画書 BX-340）: 通常の宣言は UA ＜ 利用者 ＜ 作者、
 * {@code !important} では順が逆になり 作者 ＜ 利用者 ＜ UA。層の順は詳細度より先に決まる。ホストの要素の既定のスタイル
 * （拡張の {@code ExtensionStyles#addUserSheet}・文脈の語彙の利用者の層）はこの層に置く。
 */
class UserOriginCascadeTest {
    private static final String HTML = """
            <div id="a">a</div><div id="b" class="k">b</div><div id="c">c</div><b id="w">w</b><b id="v">v</b>
            """;
    private static final String USER = """
            #a { color: #111111 }
            .k { color: #222222 !important }
            #c { color: #333333 !important }
            #w { font-weight: 300 }
            """;
    private static final String AUTHOR = """
            div { color: #aaaaaa }
            #b { color: #bbbbbb }
            #c { color: #cccccc !important }
            """;

    private static String computed(String user, String author, String id, String property) {
        Document doc = DocumentLoader.parseDocument("<style>" + author + "</style>" + HTML, "", 320, 200);
        doc.sheet = SheetLoader.build(user, doc.sheets, CssParser.MediaEnvironment.of(320, 200));
        InteractionState state = new InteractionState();
        FrameRender.document(doc, 320, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, state);
        return state.computedStyleOf(doc.root.getElementById(id)).get(property);
    }

    @Test
    @DisplayName("通常の宣言は作者が利用者に勝つ（利用者の ID の詳細度より、作者の要素の型が強い）")
    void authorBeatsUserForNormalDeclarations() {
        assertEquals("#aaaaaa", computed(USER, AUTHOR, "a", "color"));
    }

    @Test
    @DisplayName("利用者の !important は作者の通常の宣言にも、作者の !important にも勝つ")
    void userImportantBeatsAuthor() {
        assertEquals("#222222", computed(USER, AUTHOR, "b", "color"), "作者の通常の宣言（ID の詳細度）に勝つ");
        assertEquals("#333333", computed(USER, AUTHOR, "c", "color"), "!important では順が逆になる");
    }

    @Test
    @DisplayName("利用者の通常の宣言は UA の宣言に勝ち、利用者の層が無ければ UA の値に戻る")
    void userBeatsUserAgent() {
        assertEquals("300", computed(USER, AUTHOR, "w", "font-weight"), "ua.css の b { font-weight: bold } に勝つ");
        assertEquals("700", computed(USER, AUTHOR, "v", "font-weight"), "利用者の宣言の無い要素は UA の値");
        assertEquals("#cccccc", computed("", AUTHOR, "c", "color"), "利用者の層が無ければ作者の !important");
    }

    @Test
    @DisplayName("文脈の語彙のホストの要素の既定のスタイルは利用者の層に入り、UA の層（ua.css）には無い")
    void hostElementStylesAreInTheUserOrigin() {
        io.github.bulixengine.core.l3_layout.McTestHostElements.run(UserOriginCascadeTest::hostStylesInUserOrigin);
        assertTrue(SheetLoader.userCss().isBlank(), "global には入れていない（クラスパスにあるだけでは効かない。BX-363A）");
    }

    private static void hostStylesInUserOrigin() {
        String host = SheetLoader.userCss();
        assertFalse(host.isBlank(), "試験のホスト（McTestHostElements）が既定のスタイルを宣言している");
        assertFalse(SheetLoader.userAgentCss().contains(".mc-slot"), "UA の層にホストの名前を置かない");
        StyleSheet sheet = SheetLoader.build(host, List.of(), CssParser.MediaEnvironment.of(320, 200));
        boolean found = false;
        for (var rule : sheet.rules()) {
            if (rule.selector.equals(".mc-slot")) {
                assertEquals(CascadeOrigin.USER, rule.specificity.origin());
                found = true;
            }
        }
        assertTrue(found, "ホストの規則が文書のシートに入る");
    }
}
