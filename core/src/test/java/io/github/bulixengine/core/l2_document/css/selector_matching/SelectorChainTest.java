package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** セレクタの結合子の照合の費用と、{@code #id} で始まる問い（BX-370）。 */
class SelectorChainTest {

    /** 子孫結合子の並びの照合は、祖先を 1 度だけ上る（以前は組み合わせを全て試し、深さの 4 乗で増えた）。 */
    @Test
    void failingDescendantChainsClimbTheAncestorsOnce() {
        for (int depth : new int[] {10, 40, 160}) {
            HtmlNode node = HtmlElement.create("div");
            for (int i = 0; i < depth; i++) {
                node.setAttribute("class", "a");
                HtmlNode child = HtmlElement.create("div");
                node.appendChild(child);
                node = child;
            }
            node.setAttribute("class", "a");
            int[] visits = {0};
            StateLookup hovered = n -> {
                visits[0]++;
                return new ElementState(ElementState.HOVER);
            };
            for (String s : new String[] {".x .a:hover .a:hover .a:hover .a:hover", ".x > .a:hover .a:hover .a:hover .a:hover", ".x:hover .a:hover > .a:hover .a:hover"}) {
                visits[0] = 0;
                assertFalse(SelectorMatcher.matches(SelectorParser.parseList(s).getFirst(), node, hovered));
                assertTrue(visits[0] <= 2 * depth + 5, s + " の深さ " + depth + ": " + visits[0]);
            }
        }
    }

    /** 兄弟の結合子の並びも、前の兄弟を 1 度だけたどる。 */
    @Test
    void failingSiblingChainsWalkTheSiblingsOnce() {
        HtmlNode parent = HtmlElement.create("div");
        for (int i = 0; i < 100; i++) {
            HtmlNode c = HtmlElement.create("p");
            c.setAttribute("class", "a");
            parent.appendChild(c);
        }
        int[] visits = {0};
        StateLookup hovered = n -> {
            visits[0]++;
            return new ElementState(ElementState.HOVER);
        };
        assertFalse(SelectorMatcher.matches(SelectorParser.parseList(".x ~ .a:hover ~ .a:hover ~ .a:hover ~ .a:hover").getFirst(), parent.children().getLast(), hovered));
        assertTrue(visits[0] <= 105, "" + visits[0]);
    }

    /** 結合子の左は要素だけに当たる（文書・断片の節は要素でない）。 */
    @Test
    void combinatorsDoNotMatchTheDocumentNode() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement html = HtmlElement.create("html");
        doc.appendChild(html);
        for (String s : new String[] {"* > html", "* html", ":not(.a) > html"}) assertEquals(List.of(), SelectorEngine.querySelectorAll(doc, SelectorEngine.parse(s), null), s);
    }

    private static final String[] NAMES = {"p", ".a", ".b", "#x", "#y", "*", ".a.b", "p.a", "#x.b", ":not(.a)", ":is(#x,.b)", "div:has(> .a)"};
    private static final String[] COMBINATORS = {" ", " ", " > ", " + ", " ~ "};

    /** 無作為の木とセレクタで、全ての組み合わせを試す素朴な照合と、索引の無い（木から切り離した）写しの問いの両方と一致する。 */
    @Test
    void randomSelectorsMatchTheNaiveWalk() {
        for (int seed = 0; seed < 300; seed++) {
            Random r = new Random(seed);
            HtmlDocument doc = new HtmlDocument();
            HtmlElement html = element(r, 0);
            html.removeAttribute("id");
            doc.appendChild(html);
            grow(html, r, 4);
            HtmlNode copy = html.cloneNode(true);
            List<HtmlNode> all = new ArrayList<>(), copies = new ArrayList<>();
            collect(html, all);
            collect(copy, copies);
            for (int k = 0; k < 20; k++) {
                StringBuilder s = new StringBuilder(NAMES[r.nextInt(NAMES.length)]);
                for (int i = r.nextInt(4); i > 0; i--) s.append(COMBINATORS[r.nextInt(COMBINATORS.length)]).append(NAMES[r.nextInt(NAMES.length)]);
                if (r.nextInt(8) == 0) s.append(", ").append(NAMES[r.nextInt(NAMES.length)]);
                String selector = s.toString(), what = "seed " + seed + " " + selector;
                List<Selector> parsed = SelectorEngine.parse(selector);
                int at = r.nextInt(all.size());
                HtmlNode scope = all.get(at);
                List<Integer> expected = new ArrayList<>();
                for (int i = 0; i < all.size(); i++) {
                    HtmlNode n = all.get(i);
                    if (n != scope && scope.contains(n) && parsed.stream().anyMatch(p -> naive(p, p.compounds().size() - 1, n))) expected.add(i);
                }
                List<HtmlNode> found = SelectorEngine.querySelectorAll(scope, parsed, null);
                assertEquals(expected, found.stream().map(all::indexOf).toList(), what);
                assertEquals(expected, SelectorEngine.querySelectorAll(copies.get(at), parsed, null).stream().map(copies::indexOf).toList(), what + "（切り離した写し）");
                HtmlNode first = SelectorEngine.querySelector(scope, parsed, null);
                assertEquals(expected.isEmpty() ? -1 : expected.getFirst(), first == null ? -1 : all.indexOf(first), what + " の 1 つ目");
            }
        }
    }

    private static boolean naive(Selector s, int index, HtmlNode n) {
        if (n == null || n.nodeType != NodeType.ELEMENT || !SelectorMatcher.matchesCompound(s.compounds().get(index), n)) return false;
        if (index == 0) return true;
        char c = s.combinators().charAt(index - 1);
        if (c == '>') return naive(s, index - 1, n.parent());
        if (c == '+') return n.indexInParent() > 0 && naive(s, index - 1, n.parent().children().get(n.indexInParent() - 1));
        if (c == '~') {
            for (int i = 0; i < n.indexInParent(); i++) if (naive(s, index - 1, n.parent().children().get(i))) return true;
            return false;
        }
        for (HtmlNode p = n.parent(); p != null; p = p.parent()) if (naive(s, index - 1, p)) return true;
        return false;
    }

    private static HtmlElement element(Random r, int depth) {
        HtmlElement e = HtmlElement.create(r.nextBoolean() ? "div" : "p");
        int c = r.nextInt(4);
        if (c > 0) e.setAttribute("class", c == 1 ? "a" : c == 2 ? "b" : "a b");
        int id = r.nextInt(8);
        if (id < 2) e.setAttribute("id", id == 0 ? "x" : "y");
        return e;
    }

    private static void grow(HtmlNode parent, Random r, int depth) {
        for (int i = r.nextInt(4); i > 0; i--) {
            HtmlElement e = element(r, depth);
            parent.appendChild(e);
            if (depth > 0) grow(e, r, depth - 1);
        }
    }

    private static void collect(HtmlNode n, List<HtmlNode> out) {
        out.add(n);
        for (HtmlNode c : n.children()) collect(c, out);
    }
}
