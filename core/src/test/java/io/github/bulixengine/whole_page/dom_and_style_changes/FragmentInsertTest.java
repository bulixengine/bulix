package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.selection.Range;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-239（§1.9 決定 AD）: {@code DocumentFragment} の挿入は 1 組の変更である（DOM Standard §4.2.3 insert）。
 *
 * <p>以前は断片の子を 1 つずつ {@code insertBefore} し、子ごとに親の {@code STYLE} と {@code CHILDREN} を台帳へ交互に積んだ
 * （続く同じ記録だけを畳む台帳では畳めない）ので、1 万個の子で上限 {@link ChangeLedger#MIN_CAPACITY} をあふれ、全体の作り直しへ退いた。
 * {@code MutationRecord} も子の数だけ作り、子ごとに断片の先頭を外して並びを詰め直していた。</p>
 */
public class FragmentInsertTest {
    private static final MutationObserverInit CHILD_LIST = MutationObserverInit.builder().childList(true).build();

    private static String doc(String rule, int rows) {
        StringBuilder sb = new StringBuilder("<style>.row{padding:2px;margin-top:2px;border-bottom:1px solid #ccc} " + rule
                + "</style><div id=pre>pre</div><div id=sib class=sib>");
        for (int i = 0; i < rows; i++) sb.append("<div class=row id=g").append(i).append(">Item ").append(i).append("</div>");
        return sb.append("</div><div id=post>post</div>").toString();
    }

    private static HtmlElement row(String id) {
        HtmlElement e = HtmlElement.create("div");
        e.setAttribute("class", "row");
        e.setAttribute("id", id);
        HtmlElement span = HtmlElement.create("span");
        span.setAttribute("class", "leaf " + id);
        span.updateTextContent("new " + id);
        e.appendChild(span);
        return e;
    }

    private static HtmlNode fragment(HtmlDocument doc, String prefix, int count) {
        HtmlNode frag = (HtmlNode) doc.createDocumentFragment();
        for (int i = 0; i < count; i++) frag.appendChild(row(prefix + i));
        return frag;
    }

    private static void assertPositionsExact(HtmlNode parent) {
        for (int i = 0; i < parent.children().size(); i++) assertEquals(i, parent.children().get(i).indexInParent(), "子 " + i + " の位置");
    }

    /** 1 万個の子の断片を挿入しても、台帳は数件で、子の数に比例しない（兄弟の規則があっても挿入した子は記録しない）。 */
    @Test
    void tenThousandChildFragmentIsOneChangeInTheLedger() {
        try (StandaloneHost v = new StandaloneHost(doc(".sib > .row + .row { margin-top: 9px }", 3), 420, 520, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            HtmlElement sib = (HtmlElement) v.root().getNodeById("sib");
            HtmlDocument document = (HtmlDocument) sib.getOwnerDocument();
            ChangeLedger ledger = document.interactionState().changeLedger();
            HtmlNode frag = fragment(document, "n", 10_000);
            HtmlNode first = sib.children().get(0), second = sib.children().get(1);
            assertEquals(0, ledger.pendingCount(), "切り離された断片を組む間は台帳に積まない");

            sib.insertBefore(frag, second);

            assertTrue(ledger.pendingCount() <= 8, "台帳の記録は子の数に比例しない: " + ledger.pendingCount() + " " + Arrays.toString(ledger.pendingKinds()));
            assertTrue(ledger.pendingHas(sib, ChangeKind.CHILDREN), "親の子の並びの変更は 1 件");
            assertEquals(10_003, sib.children().size());
            assertEquals(0, frag.children().size(), "断片は空になる");
            assertSame(first, sib.children().get(0));
            assertSame(second, sib.children().get(10_001));
            assertPositionsExact(sib);
            HtmlNode mid = sib.children().get(5_001);
            assertSame(sib, mid.parent());
            assertSame(mid, document.getElementById("n5000"), "id の索引に載る");
            assertSame(mid.children().get(0), document.querySelector(".sib .n5000"), "祖先の子孫の Bloom へ広がる");
            assertTrue(mid.hasNodeId(), "文書の番号の空間で番号を持つ");

            v.ui().flushInvalidation();
            assertFalse(ledger.frozenOverflow(), "凍結した世代もあふれていない");
        }
    }

    /** 挿入先の観測者には 1 つの記録（足した子の全部と前後の兄弟）、断片の観測者には外した子の全部の 1 つの記録が届く。 */
    @Test
    void oneMutationRecordForTheParentAndOneForTheFragment() {
        HtmlDocument document = new HtmlDocument();
        HtmlElement parent = (HtmlElement) document.createElement("div");
        document.appendChild(parent);
        HtmlNode a = (HtmlNode) parent.appendChild(document.createElement("a"));
        HtmlNode b = (HtmlNode) parent.appendChild(document.createElement("b"));
        HtmlNode frag = fragment(document, "m", 50);
        List<HtmlNode> moved = List.copyOf(frag.children());

        MutationObserver onParent = document.getDefaultView().newMutationObserver((r, o) -> {});
        onParent.observe(parent, CHILD_LIST);
        MutationObserver onFragment = document.getDefaultView().newMutationObserver((r, o) -> {});
        onFragment.observe(frag, CHILD_LIST);

        parent.insertBefore(frag, b);

        List<MutationRecord> records = onParent.takeRecords();
        assertEquals(1, records.size(), "挿入先の記録は 1 つ");
        MutationRecord r = records.get(0);
        assertSame(parent, r.getTarget());
        assertEquals(50, r.getAddedNodes().getLength());
        for (int i = 0; i < 50; i++) assertSame(moved.get(i), r.getAddedNodes().item(i));
        assertEquals(0, r.getRemovedNodes().getLength());
        assertSame(a, r.getPreviousSibling());
        assertSame(b, r.getNextSibling());

        List<MutationRecord> fromFragment = onFragment.takeRecords();
        assertEquals(1, fromFragment.size(), "断片から外した記録は 1 つ");
        assertEquals(50, fromFragment.get(0).getRemovedNodes().getLength());
        assertNull(fromFragment.get(0).getPreviousSibling());
        assertNull(fromFragment.get(0).getNextSibling());

        parent.appendChild(document.createDocumentFragment());
        assertTrue(onParent.takeRecords().isEmpty(), "空の断片の挿入は何も変えない");
    }

    /** 生きた範囲: 挿入位置の後ろの境界は子の数だけずれ、断片の中の境界は断片の先頭へ寄る（DOM §4.2.3・§5.5）。 */
    @Test
    void liveRangesShiftByTheWholeCount() {
        HtmlDocument document = new HtmlDocument();
        HtmlElement parent = (HtmlElement) document.createElement("div");
        document.appendChild(parent);
        parent.appendChild(document.createElement("a"));
        HtmlNode b = (HtmlNode) parent.appendChild(document.createElement("b"));
        HtmlNode frag = fragment(document, "r", 3);

        Range after = document.createRange();
        after.setStart(parent, 2);
        after.setEnd(parent, 2);
        Range before = document.createRange();
        before.setStart(parent, 1);
        before.setEnd(parent, 1);
        Range inside = document.createRange();
        inside.setStart(frag.children().get(1), 0);
        inside.setEnd(frag.children().get(2), 1);

        parent.insertBefore(frag, b);

        assertEquals(5, after.getStartOffset(), "挿入位置より後ろの境界は 3 つずれる");
        assertEquals(5, after.getEndOffset());
        assertEquals(1, before.getStartOffset(), "挿入位置と同じ境界は動かない");
        assertSame(frag, inside.getStartContainer(), "外された子の中の境界は断片へ寄る");
        assertEquals(0, inside.getStartOffset());
        assertEquals(0, inside.getEndOffset());
    }

    /** 兄弟・位置の規則で、断片の挿入（先頭・途中・末尾、1 個と複数）の後の増分のフレームが、最初から作ったものと一致する。 */
    @Test
    void incrementalFrameMatchesTheOracleForSiblingAndPositionalRules() {
        String[] rules = {
                "",
                ".sib > .row + .row { margin-top: 9px }",
                ".sib > .row ~ .row { padding-left: 7px }",
                ".sib > .row:nth-child(2n) { background: #eef }",
                ".sib > .row:last-child { border-bottom: 3px solid red }",
                ".sib > .row:first-child + .row span { color: red }",
        };
        for (String rule : rules) {
            for (int pos : new int[]{0, 2, -1}) {
                for (int count : new int[]{1, 4}) {
                    try (StandaloneHost v = new StandaloneHost(doc(rule, 5), 420, 520, FontResolver.FALLBACK)) {
                        v.ui().flushInvalidation();
                        HtmlNode sib = v.root().getNodeById("sib");
                        HtmlDocument document = (HtmlDocument) sib.getOwnerDocument();
                        HtmlNode ref = pos < 0 ? null : sib.children().get(pos);
                        sib.insertBefore(fragment(document, "f", count), ref);
                        v.ui().flushInvalidation();
                        String what = rule + " / #" + pos + " x" + count;
                        assertNull(FrameOracle.firstDifference(v), what);
                        assertPositionsExact(sib);
                        // 続けて 2 回目（算出スタイルの記憶が効く状態）
                        sib.insertBefore(fragment(document, "s", count), sib.children().get(1));
                        v.ui().flushInvalidation();
                        assertNull(FrameOracle.firstDifference(v), what + " / 2 回目");
                    }
                }
            }
        }
    }

    /** 文書の中の木から別の位置へ、子を持つ断片を介して移しても、番号と id の索引を保つ。 */
    @Test
    void fragmentBuiltFromConnectedNodesKeepsIndexes() {
        try (StandaloneHost v = new StandaloneHost(doc("", 6), 420, 520, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            HtmlNode sib = v.root().getNodeById("sib");
            HtmlDocument document = (HtmlDocument) sib.getOwnerDocument();
            HtmlNode frag = (HtmlNode) document.createDocumentFragment();
            HtmlNode g1 = sib.children().get(1), g4 = sib.children().get(4);
            frag.appendChild(g4);
            frag.appendChild(g1);
            assertNull(document.getElementById("g4"), "断片へ移した子は文書の索引から外れる");
            HtmlNode post = v.root().getNodeById("post");
            post.parent().insertBefore(frag, post);
            assertSame(g4, document.getElementById("g4"));
            assertSame(g1, document.getElementById("g1"));
            assertSame(g1, post.getPreviousSibling());
            assertSame(g4, g1.getPreviousSibling());
            assertTrue(g4.hasNodeId() && g1.hasNodeId());
            assertPositionsExact(post.parent());
            assertPositionsExact(sib);
            v.ui().flushInvalidation();
            assertNull(FrameOracle.firstDifference(v));
        }
    }
}
