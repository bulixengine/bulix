package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * カウンタと引用符の深さは、宣言をどこに書いても（規則・{@code style} 属性・{@code var()}）同じに数える（BX-399B・不具合 49）。最初から開いた頁と、
 * 後から宣言を足した頁の両方で見る。
 */
class CounterDeclarationPlaceTest {
    /** 名前 | 規則だけで書いた頁の css・本文 | 別の書き方の css・本文（{@code @} は後から足す {@code style} の値の印）。 */
    private static final String[][] SAMPLES = {
            {"var in a rule", "i{counter-increment:x 4}u::before{content:counter(x)}", "<i>a</i><u>b</u>",
                    "i{counter-increment:x 4}p{--c:counter(x)}u::before{content:var(--c)}", "<i>a</i><u>b</u>", ""},
            {"var in style", "i{counter-increment:x 4}u::before{content:counter(x)}", "<i>a</i><u>b</u>",
                    "i{counter-increment:var(--n)}u::before{content:var(--c)}", "<i style='--n:x 4'>a</i><u id=t style='@'>b</u>", "--c:counter(x)"},
            {"quotes", "u::before{content:open-quote open-quote}", "<i>a</i><u>b</u>",
                    "u::before{content:var(--c)}", "<i>a</i><u id=t style='@'>b</u>", "--c:open-quote open-quote"},
            {"quotes across", "u::before{content:open-quote}", "<u>a</u><u>b</u>",
                    "u::before{content:var(--c)}", "<u style='--c:open-quote'>a</u><u id=t style='@'>b</u>", "--c:open-quote"},
            {"all in style", "i{counter-increment:x 4}u::before{content:counters(x,'.')}", "<i>a</i><u>b</u>",
                    "u::before{content:var(--c)}", "<i style='counter-increment:x 4'>a</i><u id=t style='@'>b</u>", "--c:counters(x,\".\")"},
            {"marker", ".l::marker{content:counter(x)}ul{counter-reset:x 4}", "<ul><li class=l>b</ul>",
                    "li::marker{content:var(--c, 'z')}", "<ul style='counter-reset:x 4'><li id=t style='@'>b</ul>", "--c:counter(x)"},
            {"pseudo list-item", "u::before{content:'c';display:list-item;list-style:inside decimal}", "<ol><li><u>a</u><u>b</u></ol>",
                    "u::before{content:'c';display:var(--d);list-style:inside decimal}", "<ol><li><u style='--d:list-item'>a</u><u id=t style='@'>b</u></ol>", "--d:list-item"},
            {"list-item reset", ".l{counter-reset:list-item 6}", "<ol class=l><li>a<li>b</ol>", "", "<ol id=t style='@'><li>a<li>b</ol>", "counter-reset:list-item 6"},
            {"list-item set", ".l{counter-set:list-item 6}", "<ol><li>a<li class=l>b<li>c</ol>", "", "<ol><li>a<li id=t style='@'>b<li>c</ol>", "counter-set:list-item 6"},
            {"list-item increment", ".l{counter-increment:list-item 5}", "<ol><li>a<li class=l>b<li>c</ol>", "", "<ol><li>a<li id=t style='@'>b<li>c</ol>", "counter-increment:list-item 5"},
            {"display list-item", "b{display:list-item;list-style:inside decimal}", "<div><b>a</b><b>b</b></div>",
                    "b{list-style:inside decimal}", "<div><b style='display:list-item'>a</b><b id=t style='@'>b</b></div>", "display:list-item"}};

    @Test
    void countersDoNotDependOnWhereTheyAreDeclared() {
        List<String> failed = new ArrayList<>();
        for (String[] s : SAMPLES) {
            int[] expected = pixels(s[1], s[2], null);
            if (!Arrays.equals(expected, pixels(s[3], s[4].replace("@", s[5]), null))) failed.add(s[0] + ": 最初から");
            if (!s[5].isEmpty() && !Arrays.equals(expected, pixels(s[3], s[4].replace("@", ""), s[5]))) failed.add(s[0] + ": 後から");
        }
        assertEquals("", String.join("\n", failed));
    }

    private static int[] pixels(String css, String body, String change) {
        String page = "<html><head><style>body{margin:0;font:14px sans-serif}p{margin:0}" + css + "</style></head><body><p>" + body + "</body></html>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 100, 1f); StandaloneHost host = new StandaloneHost(page, 200, 100, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            if (change != null) {
                ((HtmlElement) ((HtmlDocument) host.root().nodeDocument()).getElementById("t")).setAttribute("style", change);
                host.frame(1016, sw, true);
            }
            int[] out = new int[200 * 100];
            for (int i = 0; i < out.length; i++) out[i] = sw.pixmap().get(i % 200, i / 200);
            return out;
        }
    }
}
