package io.github.bulixengine.core.l2_document.dom;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * 状態の値を写す 3 つの入口（{@link ReactiveDomBinder}）が、乱数の文書・値・木の操作で食い違わないこと:
 *
 * <ul>
 *   <li>変わった名前だけを写した文書は、同じマークアップを読み直して今の値を写した文書と同じ。</li>
 *   <li>木を操作した後に台帳から探して写した文書は、全てを写し直しても変わらない。</li>
 * </ul>
 */
class BindingPropertyTest {
    private static final String[] KEYS = {"a", "b", "c", "n", "on", "off"};
    private static final String[] LISTS = {"rows", "items"};

    /** 1 つの乱数の場面。 */
    private static final class Scene {
        final Random r;
        final Map<String, String> values = new HashMap<>();
        final Map<String, List<Map<String, String>>> lists = new HashMap<>();
        final BoundValues bound = new BoundValues(values, lists);
        int ids;

        Scene(long seed) { r = new Random(seed); }

        String pick(String... of) { return of[r.nextInt(of.length)]; }

        String value(String key) {
            return switch (key) {
                case "n" -> String.valueOf(r.nextInt(5));
                case "on", "off" -> pick("true", "false", "0", "");
                default -> pick("x", "y y", "gui.k", "7", "");
            };
        }

        List<Map<String, String>> rows() {
            List<Map<String, String>> out = new ArrayList<>();
            boolean keyed = r.nextInt(4) > 0;
            for (int i = r.nextInt(5); i > 0; i--) {
                Map<String, String> item = new HashMap<>(Map.of("t", pick("p", "q", "s"), "on", pick("true", "false")));
                if (keyed) item.put("id", String.valueOf(r.nextInt(8))); // 同じ鍵もある
                out.add(item);
            }
            return out;
        }

        String condition() { return pick("on", "!off", "n > 2", "n == 1", "a == 'x'"); }

        String markup(int depth) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1 + r.nextInt(3); i > 0; i--) sb.append(depth > 0 && r.nextInt(3) > 0 ? element(depth) : text());
            return sb.toString();
        }

        String text() { return pick("plain", "{{a}}", "v {{b}} w", "{{t}}/{{_index}}", "{{row.t}}", "{{never}}", "{{a}}{{c}}"); }

        String element(int depth) {
            if (r.nextInt(4) == 0) {
                String list = pick(LISTS), head = r.nextBoolean() ? "<ul data-list=" + list : "<ul data-for='row in " + list + "'";
                String row = "<li class='r {{t}}' id=i" + ids++ + ">" + markup(depth - 1) + "</li>";
                return head + ">" + (r.nextInt(3) > 0 ? "<template>" + row + "</template>" + pick("", "tail") : row) + "</ul>";
            }
            if (r.nextInt(5) == 0) return "<input data-model=" + pick(KEYS) + pick("", " type=checkbox", " value=w", " title='{{a}}'") + ">";
            StringBuilder at = new StringBuilder();
            if (r.nextInt(3) == 0) at.append(" class='c {{a}}'");
            if (r.nextInt(3) == 0) at.append(" title='").append(text()).append("'");
            if (r.nextInt(4) == 0) at.append(" style='width:{{n}}px;color:red'");
            if (r.nextInt(4) == 0) at.append(" data-bind='").append(pick("lang:b", "title:c", "style.height:n", "lang:b,style.color:a")).append("'");
            if (r.nextInt(5) == 0) at.append(" data-if='").append(condition()).append("'");
            if (r.nextInt(5) == 0) at.append(" data-show='").append(condition()).append("'");
            if (r.nextInt(5) == 0) at.append(" data-class='k1:").append(condition()).append(",k2:").append(condition()).append("'");
            return "<div" + at + ">" + (r.nextInt(8) == 0 ? "<template>" + markup(1) + "</template>" : "") + markup(depth - 1) + "</div>";
        }

        /** 値と一覧のいくつかを変え、変えた名前を返す。 */
        Set<String> change() {
            Set<String> changed = new HashSet<>();
            for (int i = 1 + r.nextInt(3); i > 0; i--) {
                String key = r.nextInt(3) == 0 ? pick(LISTS) : pick(KEYS);
                changed.add(key);
                if (Arrays.asList(LISTS).contains(key)) lists.put(key, rows());
                else values.put(key, value(key));
            }
            return changed;
        }
    }

    private static HtmlDocument parse(String html) {
        return (HtmlDocument) HtmlParser.parseDocument("<body>" + html + "</body>");
    }

    @Test
    void applyingOnlyTheChangedNamesEqualsStartingOver() {
        for (int seed = 0; seed < 400; seed++) {
            Scene s = new Scene(seed);
            String html = s.markup(4);
            HtmlDocument doc = parse(html);
            for (String key : KEYS) if (s.r.nextInt(3) > 0) s.values.put(key, s.value(key));
            if (s.r.nextBoolean()) s.lists.put("rows", s.rows());
            ReactiveDomBinder.applyAll(doc, s.bound);
            for (int step = 0; step < 6; step++) {
                Set<String> changed = s.change();
                ReactiveDomBinder.apply(doc, s.bound, changed);
                HtmlDocument fresh = parse(html);
                ReactiveDomBinder.applyAll(fresh, s.bound);
                assertEquals(shape(fresh), shape(doc), "seed " + seed + " step " + step + " " + changed + "\n" + html);
            }
        }
    }

    @Test
    void fillingWhatWasEditedLeavesNothingToApply() {
        for (int seed = 0; seed < 400; seed++) {
            Scene s = new Scene(10_000 + seed);
            HtmlDocument doc = parse(s.markup(4));
            for (String key : KEYS) s.values.put(key, s.value(key));
            for (String list : LISTS) s.lists.put(list, s.rows());
            ReactiveDomBinder.applyAll(doc, s.bound);
            for (int step = 0; step < 8; step++) {
                doc.interactionState().changeLedger().freeze();
                String edit = edit(s, doc);
                if (s.r.nextInt(3) == 0) ReactiveDomBinder.apply(doc, s.bound, s.change()); // 値の変化が先に来る
                ReactiveDomBinder.fill(doc, s.bound, doc.interactionState().changeLedger());
                String filled = shape(doc);
                ReactiveDomBinder.applyAgain(doc, s.bound);
                assertEquals(shape(doc), filled, "seed " + seed + " step " + step + " " + edit);
            }
        }
    }

    /** 木の操作を 1〜3 つ。 */
    private static String edit(Scene s, HtmlDocument doc) {
        StringBuilder log = new StringBuilder();
        for (int i = 1 + s.r.nextInt(3); i > 0; i--) {
            List<HtmlElement> all = new ArrayList<>();
            collect(doc.querySelector("body"), all);
            HtmlElement at = all.get(s.r.nextInt(all.size())), to = all.get(s.r.nextInt(all.size()));
            // スクリプトが変えた行の並び・一覧の中身・雛形の中身は、一覧の値が変わるまでそのまま（ここでは比べない）
            boolean body = at.tag.equals("body") || at.binding() != null && at.binding().row() != null;
            boolean list = at.hasAttribute("data-list") || at.hasAttribute("data-for") || at.isTemplateElement();
            switch (s.r.nextInt(6)) {
                case 0 -> { if (!body) at.remove(); log.append("remove "); }
                case 1 -> { if (!body && !at.contains(to)) to.appendChild(at); log.append("move "); }
                case 2 -> { if (!body) to.appendChild(at.cloneNode(true)); log.append("clone "); }
                case 3 -> { if (!list) at.setInnerHTML(s.markup(2)); log.append("html "); }
                case 4 -> { if (!at.hasAttribute("data-bind")) at.setAttribute("data-bind", s.pick("lang:a", "title:b", "style.width:n")); log.append("bind "); }
                default -> { if (!body) at.getParentElement().insertBefore(at, at.getParentElement().getFirstChild()); log.append("first "); }
            }
        }
        return log.toString();
    }

    private static void collect(HtmlNode n, List<HtmlElement> out) {
        if (n instanceof HtmlElement e) out.add(e);
        for (HtmlNode c : n.children()) collect(c, out);
    }

    /** 比べる形: 属性の順・class の語の順・宣言の順と、空の class・style の有無を見ない。 */
    private static String shape(HtmlNode n) {
        StringBuilder sb = new StringBuilder();
        shape(n, 0, sb);
        return sb.toString();
    }

    private static void shape(HtmlNode n, int depth, StringBuilder sb) {
        if (n.nodeType == NodeType.TEXT) {
            sb.append(" ".repeat(depth)).append('"').append(n.text()).append("\"\n");
            return;
        }
        sb.append(" ".repeat(depth)).append(n.tag);
        Map<String, String> attributes = new TreeMap<>();
        for (int i = 0; i < n.attributeCount(); i++) {
            String name = n.attributeName(i), value = n.getAttribute(name);
            if (name.equals("class")) value = new TreeSet<>(Arrays.asList(value.trim().split("\\s+"))).toString();
            if (name.equals("style")) {
                Set<String> declarations = new TreeSet<>();
                for (String d : value.split(";")) if (!d.isBlank()) declarations.add(d.trim().replaceAll("\\s*:\\s*", ":"));
                value = declarations.toString();
            }
            if (!value.equals("[]")) attributes.put(name, value);
        }
        sb.append(attributes).append('\n');
        for (HtmlNode c : n.children()) shape(c, depth + 1, sb);
    }
}
