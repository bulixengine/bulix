package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorEngine;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 子の並びが各子の位置（{@link HtmlNode#siblingIndex}）を<b>正確に</b>保つこと（BX-198）。
 *
 * <p>{@link HtmlNode#indexInParent} は位置が古くても並びを走査して正しい答えを返すので、照合の結果だけを見る試験では
 * 位置の付け直し忘れが見えない（O(1) が黙って O(n) に戻る）。ここでは欄そのものを、全ての変更の経路の後で確かめる。</p>
 */
class ChildListIndexTest {

    private static HtmlElement el(String tag) {
        return HtmlElement.create(tag);
    }

    private static void assertExact(HtmlNode parent, List<HtmlNode> removed) {
        int elements = 0;
        for (HtmlNode c : parent.children()) if (c.countsAsSiblingElement()) elements++;
        for (int i = 0, e = 0; i < parent.children().size(); i++) {
            HtmlNode c = parent.children().get(i);
            assertEquals(i, c.siblingIndex, "子 " + i + " の位置");
            // 数える要素の中の位置（BX-265。:nth-child・:nth-last-child が O(1) で読む）。数えない節（文字・template）は -1
            boolean counted = c.countsAsSiblingElement();
            assertEquals(counted ? e : -1, c.siblingElementPosition(false), "子 " + i + " の要素の位置");
            assertEquals(counted ? elements - 1 - e : -1, c.siblingElementPosition(true), "子 " + i + " の末尾からの要素の位置");
            if (counted) e++;
        }
        for (HtmlNode r : removed) {
            if (!parent.children().contains(r)) assertEquals(-1, r.siblingIndex, "外れた子の位置は -1");
        }
    }

    @Test
    void everyMutationPathKeepsTheIndexExact() {
        HtmlElement p = HtmlElement.create("div");
        List<HtmlNode> gone = new ArrayList<>();
        for (int i = 0; i < 5; i++) p.appendChild(HtmlElement.create("i"));
        assertExact(p, gone);

        p.insertBefore(HtmlElement.create("b"), p.children().get(0));                 // 先頭へ挿入
        assertExact(p, gone);
        NodeBuild.insertChild(p, 3, el("u"));                                           // 途中へ構築の口で
        assertExact(p, gone);
        NodeBuild.insertChildren(p, 2, List.of(el("s"), el("s")));                      // 途中へまとめて
        assertExact(p, gone);
        NodeBuild.appendChildren(p, List.of(el("q")));                                  // 末尾へ 1 個
        assertExact(p, gone);
        NodeBuild.appendChild(p, el("q"));                                              // 末尾へ
        assertExact(p, gone);
        gone.add(p.children().get(4));
        p.removeChild(p.children().get(4));                                         // 途中を外す
        assertExact(p, gone);
        gone.add(p.children().get(0));
        NodeBuild.removeChild(p, p.children().get(0));                                    // 節で外す
        assertExact(p, gone);
        gone.add(NodeBuild.removeChild(p, 2));                                          // 位置で外して置き換える
        NodeBuild.insertChild(p, 2, el("em"));
        assertExact(p, gone);
        for (HtmlNode n : List.copyOf(p.children())) if (n.tag.equals("s")) NodeBuild.removeChild(p, n); // 条件で外す
        assertExact(p, gone);
        HtmlNode moved = p.children().get(0);
        p.appendChild(moved);                                                     // 同じ親の中で末尾へ移す
        assertExact(p, gone);
        HtmlNode last = p.children().get(p.children().size() - 1);
        NodeBuild.unlink(last);                                                       // 親の並びから外し、親を消す
        gone.add(last);
        assertNull(last.parent);
        assertExact(p, gone);
        gone.addAll(p.children());
        NodeBuild.clearChildren(p);
        assertExact(p, gone);
        NodeBuild.appendChild(p, el("i"));                                              // 空にした後に足す（要素の数も 0 から）
        NodeBuild.appendChild(p, el("i"));                                              // 数え直さない末尾の口でも
        assertExact(p, gone);
        p.appendChild(HtmlElement.create("i"));
        assertExact(p, gone);
    }

    @Test
    void randomMutationsKeepTheIndexExact() {
        HtmlElement p = HtmlElement.create("ul");
        List<HtmlNode> gone = new ArrayList<>();
        Random random = new Random(3);
        for (int step = 0; step < 2000; step++) {
            gone.clear(); // この手で外れた子だけを確かめる
            int n = p.children().size();
            switch (random.nextInt(7)) {
                case 0 -> p.insertBefore(HtmlElement.create("li"), n == 0 ? null : p.children().get(random.nextInt(n)));
                case 6 -> p.insertBefore(random.nextBoolean() ? new HtmlText("t") : HtmlElement.create("template"),
                        n == 0 ? null : p.children().get(random.nextInt(n))); // 数えない節（要素の位置を進めない）
                case 1 -> p.appendChild(HtmlElement.create("li"));
                case 2 -> { if (n > 0) { HtmlNode r = p.children().get(random.nextInt(n)); gone.add(r); p.removeChild(r); } }
                case 3 -> { if (n > 1) p.insertBefore(p.children().get(random.nextInt(n)), p.children().get(random.nextInt(n))); }
                case 4 -> NodeBuild.insertChild(p, random.nextInt(n + 1), el("li"));
                default -> {
                    if (n > 0) {
                        int at = random.nextInt(n);
                        gone.add(NodeBuild.removeChild(p, at));
                        NodeBuild.insertChild(p, at, el("li"));
                    }
                }
            }
            assertExact(p, gone);
        }
    }

    /**
     * 要素の位置は読むときに数え直す（BX-265。変更は古い所を下げるだけ）。読まずに何手も重ねた後でも、前からでも後ろからでも、
     * どの子から読み始めても正しい（1 手ごとに読む上の試験では、数え直しの始まりと要素の数の付け直しの漏れが見えない）。
     */
    @Test
    void positionsReadAfterManyUnreadMutationsAreExact() {
        HtmlElement p = HtmlElement.create("ul");
        Random random = new Random(11);
        for (int round = 0; round < 600; round++) {
            for (int k = 0, moves = 1 + random.nextInt(6); k < moves; k++) {
                int n = p.children().size();
                switch (random.nextInt(6)) {
                    case 0 -> p.insertBefore(HtmlElement.create("li"), n == 0 ? null : p.children().get(random.nextInt(n)));
                    case 1 -> NodeBuild.appendChild(p, random.nextInt(4) == 0 ? new HtmlText("t") : el("li"));
                    case 2, 3 -> { if (n > 0) p.removeChild(p.children().get(random.nextBoolean() ? n - 1 : random.nextInt(n))); }
                    case 4 -> NodeBuild.insertChild(p, random.nextInt(n + 1), random.nextBoolean() ? el("template") : el("li"));
                    default -> { if (n > 1) p.insertBefore(p.children().get(random.nextInt(n)), p.children().get(random.nextInt(n))); }
                }
            }
            int n = p.children().size();
            if (n == 0) continue;
            HtmlNode first = p.children().get(random.nextInt(n)); // 最初に読む子と向き（数え直しが途中で止まる場合を含める）
            boolean fromEnd = random.nextBoolean();
            int want = -1;
            if (first.countsAsSiblingElement()) {
                int before = 0, all = 0;
                for (HtmlNode c : p.children()) {
                    if (c == first) before = all;
                    if (c.countsAsSiblingElement()) all++;
                }
                want = fromEnd ? all - 1 - before : before;
            }
            assertEquals(want, first.siblingElementPosition(fromEnd), "round " + round + " の最初の読み");
            assertExact(p, List.of());
        }
    }

    /**
     * 子を新しい親へ結んで足してから古い並びを空にする順（パーサの adoption agency が furthest block の子を新しい書式要素へ
     * 移す手順）でも、移った子は新しい親の子のままでいる。以前は古い並びの {@code clear} が移った子の位置を -1 にし、
     * 子の並びに載っていない印（仮想の節）を付け、id 索引から外して番号を手放していた（id で引けず、{@code :has()} が落ちる）。
     */
    @Test
    void childrenMovedBeforeTheOldListIsClearedStayAttached() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<b><p><span id=\"z\" class=\"k\">1</span>2</b>3");
        HtmlNode z = doc.getElementById("z");
        assertNotNull(z, "移った節も id で引ける");
        assertEquals("b", z.parent.tag, "furthest block の子は新しい書式要素の子になる");
        assertEquals("p", z.parent.parent.tag);
        assertTrue(z.indexInParent() >= 0, "移った節は仮想の節にならない");
        assertTrue(z.hasNodeId(), "番号を持ったまま");
        assertEquals(0, z.siblingIndex);
        assertEquals(1, z.parent.children().get(1).siblingIndex);
        assertEquals(List.of(z.parent.parent), SelectorEngine.querySelectorAll(doc, SelectorEngine.parse("p:has(.k)"), null), "祖先の子孫 Bloom に入る");

        // 構築の口で同じ順（新しい親へまとめて足してから古い並びを空にする）
        HtmlDocument d2 = (HtmlDocument) HtmlParser.parseDocument("<div id=\"a\"><i id=\"x\"></i><i id=\"y\"></i></div><div id=\"b\"><u></u></div>");
        HtmlNode a = d2.getElementById("a"), b = d2.getElementById("b");
        List<HtmlNode> moving = new ArrayList<>(a.children());
        NodeBuild.appendChildren(b, moving);
        NodeBuild.clearChildren(a);
        assertTrue(a.children().isEmpty());
        assertExact(b, List.of());
        for (HtmlNode c : moving) {
            assertSame(c, d2.getElementById(c.getId()), "移った節も id で引ける");
            assertTrue(c.indexInParent() >= 0);
            assertTrue(c.hasNodeId());
        }
        assertEquals(2, SelectorEngine.querySelectorAll(d2, SelectorEngine.parse("#b > u ~ i"), null).size());
    }

    /** 並びを替えても、残る子は外れない（番号が同じまま）。消えた子だけが外れ、増えた子だけが加わる。 */
    @Test
    void arrangingKeepsTheSurvivorsAttached() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id=p></div>");
        HtmlNode p = doc.getElementById("p");
        Random r = new Random(7);
        List<HtmlNode> gone = new ArrayList<>();
        for (int round = 0; round < 200; round++) {
            List<HtmlNode> before = new ArrayList<>(p.children()), next = new ArrayList<>();
            for (HtmlNode c : before) if (r.nextInt(3) > 0) next.add(c);
            for (int i = r.nextInt(4); i > 0; i--) next.add(el(r.nextBoolean() ? "i" : "template"));
            java.util.Collections.shuffle(next, r);
            java.util.Map<HtmlNode, Integer> numbers = new java.util.IdentityHashMap<>();
            for (HtmlNode c : before) numbers.put(c, c.nodeId());
            p.arrangeChildren(next);
            assertEquals(next, new ArrayList<>(p.children()));
            for (HtmlNode c : before) if (!next.contains(c)) gone.add(c);
            assertExact(p, gone);
            for (HtmlNode c : next) {
                assertSame(p, c.parent);
                assertSame(doc, c.getOwnerDocument());
                if (numbers.containsKey(c)) assertEquals(numbers.get(c), c.nodeId(), "残った子の番号");
            }
            for (HtmlNode c : gone) assertTrue(c.parent == null && !c.isConnected());
        }
    }

    /** 前後の要素の兄弟（{@code previousElementSibling} / {@code nextElementSibling}）は子の並びの位置から引き、文字の節を飛ばす。 */
    @Test
    void elementSiblingsFollowTheChildIndex() {
        HtmlElement p = HtmlElement.create("div");
        Random random = new Random(7);
        for (int step = 0; step < 800; step++) {
            int n = p.children().size();
            switch (random.nextInt(5)) {
                case 0 -> p.insertBefore(HtmlElement.create("i"), n == 0 ? null : p.children().get(random.nextInt(n)));
                case 1 -> p.insertBefore(new HtmlText("t"), n == 0 ? null : p.children().get(random.nextInt(n)));
                case 2 -> { if (n > 0) p.removeChild(p.children().get(random.nextInt(n))); }
                case 3 -> { if (n > 1) p.insertBefore(p.children().get(random.nextInt(n)), p.children().get(random.nextInt(n))); }
                default -> NodeBuild.insertChild(p, random.nextInt(n + 1), el("b"));
            }
            for (int i = 0; i < p.children().size(); i++) {
                if (!(p.children().get(i) instanceof HtmlElement e)) continue;
                Element prev = null, next = null;
                for (int k = i - 1; k >= 0 && prev == null; k--) if (p.children().get(k) instanceof HtmlElement el) prev = el;
                for (int k = i + 1; k < p.children().size() && next == null; k++) if (p.children().get(k) instanceof HtmlElement el) next = el;
                assertSame(prev, e.getPreviousElementSibling(), "step " + step + " / " + i);
                assertSame(next, e.getNextElementSibling(), "step " + step + " / " + i);
            }
        }
        HtmlElement detached = HtmlElement.create("i");
        assertNull(detached.getPreviousElementSibling());
        assertNull(detached.getNextElementSibling());
    }

    /**
     * 外へ渡す子の並び（{@link HtmlNode#children()}）は読み取り専用で、{@code List} の変える操作は全て
     * {@code UnsupportedOperationException} になり、並びも位置も変えない（BX-221 ①。変更の入口は DOM の木の操作と構築の口だけ）。
     */
    @Test
    void childrenViewRejectsEveryListMutation() {
        HtmlElement p = HtmlElement.create("ol");
        for (int i = 0; i < 4; i++) p.appendChild(HtmlElement.create("li"));
        List<HtmlNode> kids = p.children();
        List<HtmlNode> before = new ArrayList<>(kids);
        HtmlNode extra = HtmlElement.create("li");
        List<Runnable> mutations = List.of(
                () -> kids.add(extra),
                () -> kids.add(0, extra),
                () -> kids.addAll(List.of(extra)),
                () -> kids.addAll(1, List.of(extra, HtmlElement.create("li"))),
                () -> kids.set(0, extra),
                () -> kids.remove(0),
                () -> kids.remove(before.get(1)),
                () -> kids.removeIf(n -> true),
                () -> kids.removeAll(List.of(before.get(0))),
                () -> kids.retainAll(List.of()),
                () -> kids.clear(),
                () -> kids.subList(1, 3).clear(),
                () -> kids.replaceAll(n -> extra),
                () -> kids.sort((x, y) -> 0),
                () -> { var it = kids.iterator(); it.next(); it.remove(); },
                () -> { var it = kids.listIterator(); it.next(); it.set(extra); });
        for (int i = 0; i < mutations.size(); i++) {
            assertThrows(UnsupportedOperationException.class, mutations.get(i)::run, "変える操作 " + i);
            assertEquals(before, kids, "操作 " + i + " の後も並びは変わらない");
            assertExact(p, List.of());
            for (HtmlNode k : before) assertSame(p, k.parent());
        }
        assertNull(extra.parent(), "足そうとした節は結ばれない");
        assertThrows(UnsupportedOperationException.class, () -> NodeBuild.appendChild(new HtmlText("t"), extra), "文字の節は子を持てない");
    }
}
