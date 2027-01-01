package io.github.bulixengine.chrome_comparison.styles_and_resources;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code querySelector}・{@code matches}・{@code closest} の {@code :scope}（と最上位の {@code &}）が、実機の Chrome と同じ（不具合 34）。表は
 * {@code chrome_comparison/selector/scope.html} を Chrome 159 で開いて取った。要素から問えばその要素、文書から問えば {@code html}、断片から問えば何にも当たらない。
 */
class ScopeChromeParityTest {
    private static final Path DIR = Path.of("core/src/test/resources/chrome_comparison/selector");

    @Test
    void everyQueryMatchesChrome() throws IOException {
        String page = Files.readString(DIR.resolve("scope.html"));
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(page.substring(0, page.indexOf("<script>")) + "</body></html>");
        HtmlElement root = doc.getElementById("S");
        HtmlNode detached = root.cloneNode(true), copy = root.cloneNode(true), fragment = (HtmlNode) doc.createDocumentFragment();
        for (HtmlNode n : List.copyOf(copy.children())) fragment.appendChild(n);
        Map<String, HtmlNode> scopes = new LinkedHashMap<>();
        scopes.put("document", doc);
        scopes.put("H", doc.getElementById("H"));
        for (String id : List.of("S", "a", "c")) scopes.put(id, doc.getElementById(id));
        scopes.put("detached S", detached);
        scopes.put("detached a", detached.querySelector("#a"));
        scopes.put("fragment", fragment);
        scopes.put("fragment a", fragment.querySelector("#a"));

        List<String> bad = new ArrayList<>(), rows = Files.readAllLines(DIR.resolve("scope.txt"));
        for (String row : rows) {
            String[] f = row.split("\\|", -1);
            HtmlNode n = scopes.get(f[1]);
            List<Node> found = new ArrayList<>();
            for (Node e : n.querySelectorAll(f[0])) found.add(e);
            String now = f[0] + "|" + f[1] + "|" + found.stream().map(ScopeChromeParityTest::id).filter(s -> !s.isEmpty()).collect(Collectors.joining(" "))
                    + (n instanceof Element e ? "|" + e.matches(f[0]) + "|" + (e.closest(f[0]) == null ? "null" : id(e.closest(f[0]))) : "||");
            if (!now.equals(row)) bad.add(row + "\n    今 " + now);
            Node first = n.querySelector(f[0]);
            if (first != (found.isEmpty() ? null : found.getFirst())) bad.add(row + "\n    1 つ目が違う");
        }
        assertTrue(rows.size() > 280, "表が短い: " + rows.size());
        assertEquals("", String.join("\n", bad), bad.size() + " / " + rows.size() + " 行が Chrome と違う");
    }

    private static String id(Node n) {
        String id = ((Element) n).getAttribute("id");
        return id == null ? "" : id;
    }

    /** 規則の中の {@code :scope} は、{@code @scope} の外では文書の根のまま。 */
    @Test
    void scopeInARuleIsTheDocumentElement() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<html><body><p id=p></p></body></html>");
        Selector rule = SelectorParser.parseList(":scope > body > p").getFirst();
        assertTrue(SelectorMatcher.matches(rule, doc.getElementById("p")));
    }
}
