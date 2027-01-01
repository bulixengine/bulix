package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-334: 兄弟を対象にする {@code :has()}（{@code :has(+ X)}・{@code :has(~ X)}）の無効化と照合。変わった要素から見た持ち主は {@code +} の段の数の
 * 先行する兄弟だけで、全ての先行する兄弟ではない。照合は相対セレクタの形で候補を絞り、どの手もゼロから組んだ結果（{@link FrameOracle}）と一致する。
 */
class SiblingHasInvalidationTest {

    private static String items(String rule, int n) {
        return "<html><head><style>" + rule + "</style></head><body>" + "<i></i>".repeat(n) + "</body></html>";
    }

    /**
     * 2,000 個の兄弟の末尾の class を変えても、{@code :has(+ .active)} の持ち主は直前の 1 個だけ（台帳は兄弟の数に比例しない）。以前は先行する
     * 兄弟を全て台帳へ積み、2,000 個を照合し直していた。{@code + i +} の連なりなら 2 個前まで。
     */
    @Test
    void adjacentHasRecordsOnlyTheOwnersWithinThePlusChain() {
        for (String[] c : new String[][]{{"i:has(+ .active) { color: red }", "1"}, {"i:has(+ i + .active) { color: red }", "2"}}) {
            try (StandaloneHost v = new StandaloneHost(items(c[0], 2000), 400, 300, FontResolver.FALLBACK)) {
                v.ui().flushInvalidation();
                List<HtmlNode> kids = new ArrayList<>();
                collect(v.root(), "i", kids);
                HtmlNode last = kids.get(kids.size() - 1);
                ChangeLedger ledger = ((HtmlDocument) last.getOwnerDocument()).interactionState().changeLedger();
                for (int k = 0; k < 2; k++) {
                    if (k == 0) last.setAttribute("class", "active");
                    else last.removeAttribute("class");
                    assertTrue(ledger.pendingCount() <= 8, c[0] + ": 台帳は兄弟の数に比例しない（自身・祖先・持ち主・属性の数件） " + ledger.pendingCount() + " " + Arrays.toString(ledger.pendingKinds()));
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), c[0] + " #" + k);
                }
                int back = Integer.parseInt(c[1]);
                last.setAttribute("class", "active");
                v.ui().flushInvalidation();
                var sel = SelectorParser.parse(c[0].substring(0, c[0].indexOf(" {")));
                for (int i = kids.size() - 4; i < kids.size(); i++) {
                    assertEquals(i == kids.size() - 1 - back, SelectorMatcher.matches(sel, kids.get(i)), c[0] + " の持ち主 " + i);
                }
            }
        }
    }

    /**
     * 形の違う相対セレクタ（隣接・後続・兄弟の中の子孫・兄弟の後の兄弟・子の後の兄弟・疑似状態）を、文字の節を挟んだ兄弟の上で、一致なし・
     * 複数一致・中ほどと端の切り替え・挿入・削除で変えても、ゼロから組んだ結果と一致する。
     */
    @Test
    void everyRelativeShapeMatchesTheFromScratchFrame() {
        String[] rules = {
                ".s:has(+ .a) { color: red }",
                ".s:has(~ .a) { color: red }",
                ".s:has(+ .a .b) { color: red }",
                ".s:has(+ .a ~ .b) { color: red }",
                ".s:has(~ .a + .b) { color: red }",
                ".s:has(+ .a + .b) { color: red }",
                ".p:has(> .a + .b) { color: red }",
                ".s:has(+ :checked) { color: red }",
                ".s:has(~ .a:not(.x)) { color: red }",
        };
        for (String rule : rules) {
            StringBuilder html = new StringBuilder("<html><head><style>" + rule + "</style></head><body><div class=p id=p>");
            for (int i = 0; i < 12; i++) {
                html.append(i % 4 == 2 ? "<input type=checkbox class=s id=e" + i + ">" : "<div class=s id=e" + i + "><span>t</span></div>");
                html.append(i % 3 == 0 ? " text " : "");
            }
            html.append("</div></body></html>");
            try (StandaloneHost v = new StandaloneHost(html.toString(), 400, 300, FontResolver.FALLBACK)) {
                v.ui().flushInvalidation();
                HtmlNode p = v.root().getNodeById("p");
                List<Consumer<StandaloneHost>> steps = new ArrayList<>();
                steps.add(h -> node(h, "e11").setAttribute("class", "s a"));                   // 末尾が一致
                steps.add(h -> node(h, "e5").setAttribute("class", "s a"));                    // 複数一致
                steps.add(h -> node(h, "e11").setAttribute("class", "s"));                     // 1 つ外す
                steps.add(h -> node(h, "e6").setAttribute("checked", ""));                    // 疑似状態（:checked）
                steps.add(h -> ((HtmlElement) node(h, "e1").children().get(0)).setAttribute("class", "b")); // 兄弟の中の子孫
                steps.add(h -> node(h, "e2").setAttribute("class", "s b"));                    // 兄弟の後の兄弟
                steps.add(h -> node(h, "e5").setAttribute("class", "s a x"));                  // :not() で外れる
                steps.add(h -> p.insertBefore(element("div", "s a", "n1"), node(h, "e3")));   // 挿入で隣が変わる
                steps.add(h -> p.removeChild(node(h, "n1")));                                  // 削除で元へ
                steps.add(h -> p.removeChild(node(h, "e4")));                                  // 間の要素を削除
                steps.add(h -> node(h, "e0").setAttribute("class", "a"));                      // 先頭
                steps.add(h -> node(h, "e5").setAttribute("class", "s"));                      // 一致なしへ
                int k = 0;
                for (Consumer<StandaloneHost> step : steps) {
                    step.accept(v);
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), rule + " / 手 " + k++);
                }
            }
        }
    }

    private static HtmlElement node(StandaloneHost v, String id) {
        return (HtmlElement) v.root().getNodeById(id);
    }

    private static HtmlElement element(String tag, String cls, String id) {
        HtmlElement e = HtmlElement.create(tag);
        e.setAttribute("class", cls);
        e.setAttribute("id", id);
        e.appendChild(new HtmlText("n"));
        return e;
    }

    private static void collect(HtmlNode n, String tag, List<HtmlNode> out) {
        if (tag.equals(n.tag)) out.add(n);
        for (HtmlNode c : n.children()) collect(c, tag, out);
    }
}
