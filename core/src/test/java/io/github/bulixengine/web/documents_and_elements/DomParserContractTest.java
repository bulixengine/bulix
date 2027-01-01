package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.DOMParser;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Window;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * {@link DOMParser}（DOM Parsing and Serialization の {@code DOMParser#parseFromString}。BX-365E）: 文書を作るだけで、どのビューにも
 * 結ばず、スクリプトを動かさない。拡張の独自要素の展開は解析した文書とその後の {@code innerHTML} に効き、表はその文書が持つ（プロセスに
 * 1 つの差し込み口は無い）。
 */
class DomParserContractTest {

    /** {@code <x-box>} を {@code <div class=box>} へ展開する拡張。 */
    private static final Extension BOX = ctx -> ctx.elements().define("x-box")
            .expand((attrs, inner) -> "<div class='box'>" + inner + "</div>").register();

    @Test
    void parsesAnInertDocumentSeparateFromTheView() {
        try (View v = BulixEngine.html("<p id=live>v</p>").size(40, 40).build()) {
            v.frame(0, true);
            Window w = v.window();
            Document parsed = w.newDOMParser().parseFromString("<html><body><p id=p>x</p><script>throw 1</script></body></html>", "text/html");
            assertNotSame(w.getDocument(), parsed);
            assertEquals("x", parsed.getElementById("p").getTextContent());
            assertNull(parsed.getElementById("live"), "ビューの文書とは別の木");
            assertNull(w.getDocument().getElementById("p"), "ビューの文書は変わらない");
            assertNotNull(parsed.querySelector("script"), "script は木に残るが動かない");
        }
    }

    @Test
    void scriptsInTheParsedDocumentDoNotRun() {
        AtomicInteger ran = new AtomicInteger();
        try (View v = BulixEngine.html("<p>v</p>").size(40, 40).scripts((window, script) -> ran.incrementAndGet()).build()) {
            v.frame(0, true);
            int before = ran.get();
            v.window().newDOMParser().parseFromString("<script>x()</script>", "text/html");
            assertEquals(before, ran.get(), "DOMParser の文書のスクリプトは動かない（HTML の仕様。scripting は無効）");
        }
    }

    @Test
    void unsupportedTypesAreRejected() {
        DOMParser parser = BulixEngine.builder().workerThreads(1).build().newDOMParser();
        for (String xml : new String[] {"text/xml", "application/xml", "application/xhtml+xml", "image/svg+xml"}) {
            DOMException e = assertThrows(DOMException.class, () -> parser.parseFromString("<a/>", xml), xml);
            assertEquals("NotSupportedError", e.getName(), xml);
        }
        assertThrows(IllegalArgumentException.class, () -> parser.parseFromString("<a/>", "text/plain"), "型は列挙の値だけ");
    }

    @Test
    void theViewsExtensionsExpandInTheParsedDocumentAndItsLaterInnerHtml() {
        try (View v = BulixEngine.html("<p>v</p>").size(40, 40).extension(BOX).build()) {
            v.frame(0, true);
            Document parsed = v.window().newDOMParser().parseFromString("<body><x-box id=a>1</x-box><div id=host></div></body>", "text/html");
            assertNull(parsed.querySelector("x-box"));
            assertEquals("1", parsed.querySelector(".box").getTextContent());
            parsed.getElementById("host").setInnerHTML("<x-box>2</x-box>");
            assertNull(parsed.querySelector("x-box"), "後の innerHTML でも同じ表で展開する（文書が覚える）");
            assertEquals(2, parsed.querySelectorAll(".box").getLength());
        }
    }

    @Test
    void theEnginesDefaultExtensionsExpandWithoutAView() {
        try (BulixEngine engine = BulixEngine.builder().workerThreads(1).extension(() -> BOX).build()) {
            Document parsed = engine.newDOMParser().parseFromString("<x-box>1</x-box>", "text/html");
            assertNotNull(parsed.querySelector(".box"), "エンジンの既定の拡張の展開");
        }
        Document plain = BulixEngine.builder().workerThreads(1).build().newDOMParser().parseFromString("<x-box>1</x-box>", "text/html");
        assertNotNull(plain.querySelector("x-box"), "拡張の無い解析器は展開しない（表はプロセスで共有しない）");
        plain.querySelector("x-box").setInnerHTML("<x-box></x-box>");
        assertNull(plain.querySelector(".box"));
    }

    @Test
    void nodesOfAParsedDocumentAreAdoptedWhenInsertedIntoTheView() {
        try (View v = BulixEngine.html("<body><div id=target></div></body>").size(40, 40).build()) {
            v.frame(0, true);
            Document doc = v.window().getDocument();
            Document parsed = v.window().newDOMParser().parseFromString("<body><b id=b>t</b></body>", "text/html");
            doc.getElementById("target").appendChild(parsed.getElementById("b")); // DOM の insert は節を受け手の文書へ adopt する
            assertEquals("t", doc.getElementById("b").getTextContent());
            assertSame(doc, doc.getElementById("b").getOwnerDocument());
            assertNull(parsed.getElementById("b"), "元の文書からは外れる");
        }
    }
}
