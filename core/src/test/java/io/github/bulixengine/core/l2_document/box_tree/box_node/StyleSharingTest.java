package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-289（計画書 §2.3 の L2）: 1 回の箱の木の組み立ての間、照合の結果（{@code MatchedRules}）・親・{@code hidden}・容器が同じ要素は
 * 算出スタイルを共有する。共有した値は、共有せずに要素ごとに解いた値（組み立ての外で {@link StyleSource#element} を呼ぶ独立の面）と
 * 全ての要素で等しい。要素に依る入力（入力欄・{@code revert}・数値バインディングの直接の書き込み）は共有しない。
 */
class StyleSharingTest {
    private static final String CSS = """
            <style>
              body { font-size: 15px; }
              li { padding: .3em .5em; border-bottom: 1px solid #ccc; line-height: 1.4em; }
              li.r0 { color: #c00; font-size: 1.1em; }
              li.r1 { color: #0a0; font-weight: bold; }
              li:nth-child(3n) { background: #eee; }
              li b { margin-left: .5em; }
              .card { container-type: inline-size; width: 300px; }
              .card p { width: 50cqw; }
              @container (min-width: 200px) { .card p { color: blue; } }
              input { border-color: revert; }
              .rv { color: revert; }
            </style>
            """;

    private static String doc() {
        StringBuilder sb = new StringBuilder("<html><head>").append(CSS).append("</head><body><ul id=\"list\">");
        for (int i = 0; i < 120; i++) {
            sb.append("<li class=\"r").append(i % 3).append('"');
            if (i % 17 == 0) sb.append(" hidden");
            if (i % 11 == 0) sb.append(" style=\"padding-left: 2em\"");
            sb.append(">item ").append(i).append(" <b>x</b> <span class=\"rv\">r</span></li>");
        }
        sb.append("</ul>");
        for (int i = 0; i < 4; i++) sb.append("<div class=\"card\"><p>a</p><p>b</p><input value=\"v\"><input value=\"w\"></div>");
        sb.append("<div style=\"font-size: 20px\"><p>big</p><p>big</p></div><div><p>small</p></div></body></html>");
        return sb.toString();
    }

    @Test
    void sharedStylesEqualStylesResolvedPerElement() {
        SpikeView v = new SpikeView(doc(), 800, 600);
        v.frame();
        Map<HtmlNode, Style> built = boxStyles(v.boxRoot());
        Map<HtmlNode, Style> alone = resolvedAlone(v);
        int compared = 0;
        for (Map.Entry<HtmlNode, Style> e : built.entrySet()) {
            Style expected = alone.get(e.getKey());
            if (expected == null) continue;
            assertEquals(expected, e.getValue(), () -> "共有した算出スタイルが要素ごとに解いた値と違う: " + describe(e.getKey()));
            compared++;
        }
        assertTrue(compared > 300, "比べた要素 " + compared);
    }

    @Test
    void elementsWithTheSameMatchShareOneStyleAndElementDependentInputsDoNot() {
        SpikeView v = new SpikeView(doc(), 800, 600);
        v.frame();
        Map<HtmlNode, Style> built = boxStyles(v.boxRoot());
        HtmlNode list = v.byId("list");
        // li:nth-child(3n) の掛かり方・style 属性・hidden が同じ li は同じ実体（r1 で 3n でない 1 番目と 7 番目。i は 0 始まり）
        HtmlNode li1 = list.children().get(1), li7 = list.children().get(7), li4 = list.children().get(4);
        assertSame(built.get(li1), built.get(li7));
        assertSame(built.get(li1), built.get(li4), "r1 で 3n でない li（index 1・4・7）");
        Set<Style> distinctLi = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> combos = new java.util.HashSet<>();
        for (int i = 0; i < list.children().size(); i++) {
            HtmlNode li = list.children().get(i);
            if (built.get(li) == null) continue;
            distinctLi.add(built.get(li));
            combos.add(li.getAttribute("class") + "/" + ((i + 1) % 3 == 0) + "/" + li.hasAttribute("hidden") + "/" + li.getAttribute("style"));
        }
        assertEquals(combos.size(), distinctLi.size(), "li の算出スタイルの実体の数は照合の結果の組の数");
        // 容器の問い合わせの単位（cqw）は容器ごとに解く: 別の容器の下の p は値が等しくても実体は別
        List<HtmlNode> cardPs = new ArrayList<>();
        List<HtmlNode> divs = new ArrayList<>();
        collect(v.doc.root, "div", divs);
        for (HtmlNode c : divs) if ("card".equals(c.getAttribute("class"))) cardPs.add(firstElement(c, "p"));
        assertNotSame(built.get(cardPs.get(0)), built.get(cardPs.get(1)));
        assertEquals(built.get(cardPs.get(0)), built.get(cardPs.get(1)));
        // 子の b も親の実体が同じなら同じ実体
        assertSame(built.get(firstElement(li1, "b")), built.get(firstElement(li7, "b")));
        // revert を書いた規則が掛かる要素・入力欄は要素ごとに解く（値は等しいが実体は別）
        HtmlNode rv1 = firstElement(li1, "span"), rv7 = firstElement(li7, "span");
        assertNotSame(built.get(rv1), built.get(rv7));
        assertEquals(built.get(rv1), built.get(rv7));
        List<HtmlNode> inputs = new ArrayList<>();
        collect(v.doc.root, "input", inputs);
        assertNotSame(built.get(inputs.get(0)), built.get(inputs.get(1)));
    }

    @Test
    void incrementalFramesAfterClassChangesMatchAFreshBuild() {
        SpikeView v = new SpikeView(doc(), 800, 600);
        v.frame();
        HtmlNode list = v.byId("list");
        for (int step = 0; step < 6; step++) {
            for (int i = step; i < list.children().size(); i += 5) {
                HtmlNode li = list.children().get(i);
                li.setAttribute("class", "r" + ((i + step + 1) % 3));
            }
            if (step == 3) list.children().get(2).setAttribute("style", "font-size: 30px");
            LayoutFragment f = v.frame();
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f), "step " + step);
            Map<HtmlNode, Style> built = boxStyles(v.boxRoot());
            Map<HtmlNode, Style> alone = resolvedAlone(v);
            for (Map.Entry<HtmlNode, Style> e : built.entrySet()) {
                Style expected = alone.get(e.getKey());
                if (expected != null) assertEquals(expected, e.getValue(), "step " + step + ": " + describe(e.getKey()));
            }
        }
    }

    /** 箱の木の要素の節ごとの算出スタイル（軸を入れ替える前）。 */
    private static Map<HtmlNode, Style> boxStyles(BoxNode root) {
        Map<HtmlNode, Style> out = new IdentityHashMap<>();
        walk(root, out);
        return out;
    }

    private static void walk(BoxNode b, Map<HtmlNode, Style> out) {
        if (b == null) return;
        if (b.node != null && b.node.nodeType == NodeType.ELEMENT && !b.node.isPseudoNode() && b.pseudo == BoxNode.Pseudo.NONE) out.putIfAbsent(b.node, b.style);
        if (b.children != null) for (int i = 0; i < b.children.size(); i++) walk(b.children.get(i), out);
    }

    /** 組み立ての外で（共有せずに）要素ごとに解いた算出スタイル。親は同じ面で解いた親の値。 */
    private static Map<HtmlNode, Style> resolvedAlone(SpikeView v) {
        StyleSource alone = new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK);
        Map<HtmlNode, Style> out = new IdentityHashMap<>();
        resolve(alone, v.doc.root, Style.DEFAULT, out);
        return out;
    }

    private static void resolve(StyleSource s, HtmlNode n, Style parent, Map<HtmlNode, Style> out) {
        for (HtmlNode c : n.children()) {
            if (c.nodeType != NodeType.ELEMENT || c.isPseudoNode()) continue;
            if ("card".equals(c.getAttribute("class"))) continue; // 容器の問い合わせは組み立ての中でだけ解ける（容器の列は組み立てが積む）
            Style st = s.resolve(c, parent, null, null, true).style();
            out.put(c, st);
            resolve(s, c, st, out);
        }
    }

    private static HtmlNode firstElement(HtmlNode n, String tag) {
        List<HtmlNode> out = new ArrayList<>();
        collect(n, tag, out);
        return out.get(0);
    }

    private static void collect(HtmlNode n, String tag, List<HtmlNode> out) {
        for (HtmlNode c : n.children()) {
            if (c.nodeType == NodeType.ELEMENT && tag.equalsIgnoreCase(c.tag)) out.add(c);
            collect(c, tag, out);
        }
    }

    private static String describe(HtmlNode n) {
        return n.tag + " in " + n.parent().tag + "." + n.parent().getAttribute("class") + " class=" + n.getAttribute("class") + " style=" + n.getAttribute("style") + " hidden=" + n.hasAttribute("hidden");
    }
}
