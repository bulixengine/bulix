package io.github.bulixengine.core.l2_document.dom.html_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

/**
 * {@code innerHTML} / {@code outerHTML} の直列化（HTML §13.3）: 文字と属性の値を文字参照にして、読み直すと同じ木になる。
 * 生の文字の要素（style ほか）の中はそのまま、注釈は {@code <!--…-->}。
 */
class InnerHtmlSerializationTest {
    private static final String PAGE = "<html><head><style>a > b { color: red }</style></head><body><div id=\"host\"></div></body></html>";

    @Test
    void textAndAttributeValuesAreEscaped() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 100, 100)) {
            Document doc = view.document();
            Element d = doc.createElement("div");
            d.setInnerHTML("<b>a&amp;b</b>");
            assertEquals("<b>a&amp;b</b>", d.getInnerHTML(), "読んだ &amp; を & に戻したまま書き出さない");
            d.setTextContent("x < y && z >  w");
            assertEquals("x &lt; y &amp;&amp; z &gt; &nbsp;w", d.getInnerHTML());
            d.setTextContent("");
            d.setAttribute("title", "say \"hi\" & <go>");
            assertEquals("<div title=\"say &quot;hi&quot; &amp; &lt;go&gt;\"></div>", d.getOuterHTML());
        }
    }

    @Test
    void userTextCannotInjectElements() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 100, 100)) {
            Document doc = view.document();
            Element host = doc.getElementById("host");
            Element p = doc.createElement("p");
            p.setTextContent("<img src=x>");
            host.appendChild(p);
            Element copy = doc.createElement("div");
            copy.setInnerHTML(host.getInnerHTML()); // 書き出して読み直す
            assertEquals(0, copy.querySelectorAll("img").getLength(), "文字が要素になって入り込まない");
            assertEquals("<img src=x>", copy.querySelector("p").getTextContent());
        }
    }

    @Test
    void rawTextElementsAndCommentsAreWrittenAsIs() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 100, 100)) {
            Document doc = view.document();
            assertEquals("<style>a > b { color: red }</style>", doc.querySelector("style").getOuterHTML());
            Element d = doc.createElement("div");
            d.appendChild(doc.createComment(" note "));
            d.appendChild(doc.createTextNode("t"));
            assertEquals("<!-- note -->t", d.getInnerHTML());
        }
    }
}
