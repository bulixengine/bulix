package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * 隣接・一般兄弟結合子〔{@code +}・{@code ~}〕を含む規則は、先行する兄弟の挿入・削除でも一致が変わる。以前は構造の変化の範囲
 * 〔{@code InvalidationSets#forStructureChange}〕に入っておらず、{@code .sib > .row + .row { margin-top: 9px }} で先頭の子を消しても、
 * 新しく先頭になった子が前の余白のまま残った（BX-157A L2 の調査で、差分でない基準の {@link FrameOracle} と比べて見つかった。以前から存在）。
 */
public class SiblingCombinatorInvalidationTest {
    private static String doc(String rule) {
        StringBuilder sb = new StringBuilder("<style>.row{padding:3px;margin-top:2px;margin-bottom:3px;border-bottom:1px solid #ccc} " + rule
                + "</style><div id=pre>pre</div><div id=sib class=sib>");
        for (int i = 0; i < 6; i++) sb.append("<div class=row id=g").append(i).append(">Item ").append(i).append("</div>");
        return sb.append("</div><div id=post>post</div>").toString();
    }

    private static HtmlElement row(String id) {
        HtmlElement e = HtmlElement.create("div");
        e.setAttribute("class", "row");
        e.setAttribute("id", id);
        e.updateTextContent("new " + id);
        return e;
    }

    /** 先に 1 度子の増減を反映した後でも〔要素ごとの算出スタイルの記憶が効く状態で〕、兄弟の規則の結果が古いままにならない。 */
    @Test
    void secondChildListChangeAfterAFlushStillRestylesSiblings() {
        for (String rule : new String[]{".sib > .row + .row { margin-top: 9px }", ".sib > .row:nth-child(2) { margin-top: 9px }"}) {
            try (StandaloneHost v = new StandaloneHost(doc(rule), 420, 520, FontResolver.FALLBACK)) {
                v.ui().flushInvalidation();
                HtmlNode sib = v.root().getNodeById("sib");
                sib.appendChild(row("x"));
                v.ui().flushInvalidation();
                sib.removeChild(sib.children().get(0));
                v.ui().flushInvalidation();
                assertNull(FrameOracle.firstDifference(v), rule);
                sib.children().get(0).toggleClass("hot");
                sib.children().get(1).removeAttribute("class");
                v.ui().flushInvalidation();
                assertNull(FrameOracle.firstDifference(v), rule + " / 属性");
            }
        }
    }

    @Test
    void removingOrInsertingAPrecedingSiblingRestylesTheFollowingSiblings() {
        String[] rules = {".sib > .row + .row { margin-top: 9px }", ".sib > .row ~ .row { margin-top: 9px }", ".sib .row + .row span { color: red } .sib > .row + .row { padding-left: 10px }"};
        for (String rule : rules) {
            for (int pos : new int[]{0, 1, 3, 5}) {
                for (boolean remove : new boolean[]{true, false}) {
                    try (StandaloneHost v = new StandaloneHost(doc(rule), 420, 520, FontResolver.FALLBACK)) {
                        v.ui().flushInvalidation();
                        HtmlNode sib = v.root().getNodeById("sib");
                        if (remove) sib.removeChild(sib.children().get(pos));
                        else sib.insertBefore(row("n" + pos), sib.children().get(pos));
                        v.ui().flushInvalidation();
                        assertNull(FrameOracle.firstDifference(v), rule + " / " + (remove ? "remove" : "insert") + " #" + pos);
                    }
                }
            }
        }
    }

    private static String nestedDoc(String rule, int rows) {
        StringBuilder sb = new StringBuilder("<style>.row{margin:2px} .row span{display:inline-block;width:10px;height:10px} " + rule
                + "</style><div id=pre>pre</div><div id=sib class=sib>");
        for (int i = 0; i < rows; i++) sb.append("<div class=row id=g").append(i).append("><span>s</span><p><span>d</span></p></div>");
        return sb.append("</div><div id=post>post</div>").toString();
    }

    /**
     * BX-265: 兄弟・位置の規則が子の子孫に及ぶ（主語が位置を読む要素の子孫）とき、子の増減で子孫も解き直す。先行する兄弟の子孫に及ぶ規則
     * （{@code :nth-last-child}・{@code :last-child}）は、以前は兄弟だけに印を付けて子孫を古いまま残していた（末尾の挿入・削除で幅が違った）。
     */
    @Test
    void positionalRulesThatReachDescendantsRestyleTheChildSubtrees() {
        String[] rules = {
                ".row + .row span { width: 30px }",
                ".row ~ .row p span { width: 30px }",
                ".row:nth-child(2) span { width: 30px }",
                ".row:nth-last-child(2) span { width: 30px }",
                ".row:last-child span { width: 30px }",
                ".row:first-child span { width: 30px }",
                ":is(.row:nth-child(3)) > p span { width: 30px }",
        };
        for (String rule : rules) {
            for (int pos : new int[]{0, 1, 3, 5, 6}) {
                for (boolean remove : new boolean[]{true, false}) {
                    if (remove && pos == 6) continue;
                    try (StandaloneHost v = new StandaloneHost(nestedDoc(rule, 6), 420, 520, FontResolver.FALLBACK)) {
                        v.ui().flushInvalidation();
                        HtmlNode sib = v.root().getNodeById("sib");
                        HtmlElement added = row("n" + pos);
                        added.appendChild(HtmlElement.create("span"));
                        if (remove) sib.removeChild(sib.children().get(pos));
                        else sib.insertBefore(added, pos < sib.children().size() ? sib.children().get(pos) : null);
                        v.ui().flushInvalidation();
                        assertNull(FrameOracle.firstDifference(v), rule + " / " + (remove ? "remove" : "insert") + " #" + pos);
                    }
                }
            }
        }
    }

    /**
     * BX-265: 要素の子の増減で {@code :empty} が変わると、その要素の後続の兄弟（とその子孫）の一致も変わる。以前は子の並びの変わった要素の
     * 子に印を付けており（親の兄弟ではない）、兄弟が古いまま残った。
     */
    @Test
    void emptinessChangeRestylesTheFollowingSiblingsOfTheParent() {
        String[] rules = {".e:empty + .x span { width: 30px }", ".e:empty ~ .x { width: 30px }", ".e:not(:empty) ~ .x span { width: 30px }"};
        for (String rule : rules) {
            for (boolean fill : new boolean[]{true, false}) {
                String html = "<style>" + rule + " span{display:inline-block;width:5px;height:5px}</style><div id=w><div class=x>a</div>"
                        + "<div class=e id=e>" + (fill ? "" : "<i>x</i>") + "</div><div class=x><span>s</span></div><div class=x><b><span>t</span></b></div></div>";
                try (StandaloneHost v = new StandaloneHost(html, 420, 520, FontResolver.FALLBACK)) {
                    v.ui().flushInvalidation();
                    HtmlNode e = v.root().getNodeById("e");
                    if (fill) e.appendChild(HtmlElement.create("b"));
                    else e.removeChild(e.children().get(0));
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), rule + (fill ? " / 子を足す" : " / 空にする"));
                }
            }
        }
    }

    /**
     * BX-265（§1.4 の 15）: 兄弟の規則がある 1 万行の一覧の先頭近くの 1 個の挿入・削除で、台帳は親の数件だけで兄弟の数に比例せず、あふれない
     * （以前は後続の兄弟を全て台帳へ積み、上限 {@link ChangeLedger#MIN_CAPACITY} をあふれて全体の作り直しへ退いていた）。
     */
    @Test
    void insertNearTheHeadOfTenThousandRowsKeepsTheLedgerSmall() {
        String rule = ".sib > .row + .row { margin-top: 9px } .row:nth-last-child(3) { padding-left: 4px } .row + .row span { color: red }";
        try (StandaloneHost v = new StandaloneHost(doc(rule).replace("</div><div id=post>", rows(10_000) + "</div><div id=post>"), 420, 520, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            HtmlNode sib = v.root().getNodeById("sib");
            ChangeLedger ledger = ((HtmlDocument) sib.getOwnerDocument()).interactionState().changeLedger();
            for (boolean remove : new boolean[]{false, true}) {
                if (remove) sib.removeChild(sib.children().get(1));
                else sib.insertBefore(row("head"), sib.children().get(1));
                assertTrue(ledger.pendingCount() <= 4, "台帳は兄弟の数に比例しない: " + ledger.pendingCount() + " " + Arrays.toString(ledger.pendingKinds()));
                assertTrue(ledger.pendingHas(sib, ChangeKind.CHILDREN));
                v.ui().flushInvalidation();
                assertFalse(ledger.frozenOverflow(), "凍結した世代もあふれない");
                assertNull(FrameOracle.firstDifference(v), remove ? "削除" : "挿入");
            }
        }
    }

    /** {@code #sib} の 6 行の後へ続ける、子を持つ行。 */
    private static String rows(int count) {
        StringBuilder sb = new StringBuilder(count * 60);
        for (int i = 0; i < count; i++) sb.append("<div class=row><span>r").append(i).append("</span></div>");
        return sb.toString();
    }
}
