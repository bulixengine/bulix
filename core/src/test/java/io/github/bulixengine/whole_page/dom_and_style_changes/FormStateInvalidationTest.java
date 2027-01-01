package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * BX-388: 無効と検証の状態は、欄の属性のほかに、祖先の {@code fieldset}（最初の {@code legend} の中は除く）・持ち主の form・中の選択肢で決まる。
 * どれが変わっても、状態を読む規則はゼロから組んだ結果（{@link FrameOracle}）と一致し、台帳に積む数は中の欄の数に比例する。
 */
class FormStateInvalidationTest {

    private static final String[] RULES = {
            "input:disabled { color: red }", "input:enabled { color: red }", ":disabled { color: red }", "fieldset:disabled { color: red }",
            "input:disabled + p { color: red }", "input:disabled ~ p { color: red }", "div:has(:disabled) { color: red }", "p:has(+ :disabled) { color: red }",
            "input:not(:disabled) + p { color: red }", "input:read-write { color: red }", "input:read-only + p { color: red }", "input:invalid { color: red }",
            "form:invalid { color: red }", "form:valid p { color: red }", "fieldset:invalid { color: red }", "select:invalid { color: red }", "select:invalid + p { color: red }",
            "form:has(select:invalid) { color: red }", "div:has(option:disabled) { color: red }",
    };

    private static final String BODY = "<div id=w><form id=f><fieldset id=o><legend id=l1><input id=a required><p>1</p></legend><p>0</p><input id=c required><p>2</p>"
            + "<fieldset id=i><legend id=l3><input id=d required><p>3</p></legend><input id=e><p>4</p></fieldset></fieldset><input id=z><p>5</p></form></div>"
            + "<div id=x><form id=g><p>6</p></form><fieldset id=xf><input id=out form=g><p>7</p></fieldset></div>"
            + "<div><form id=r1><input id=ra type=radio name=n required><p>9</p></form><form id=r2><input id=rb type=radio name=n required checked><p>10</p></form></div>"
            + "<div id=y><form id=h><select id=s required><option id=s0 value=''>choose</option><optgroup id=og><option id=s1 value=v>V</option></optgroup></select><p>8</p></form></div>";

    private static Map<String, Consumer<Dom>> steps() {
        Map<String, Consumer<Dom>> m = new LinkedHashMap<>();
        m.put("外の fieldset を無効に", d -> d.id("o").setAttribute("disabled", ""));
        m.put("最初の legend の前に別の legend", d -> d.id("o").insertBefore(d.legend("l0", "n0"), d.id("l1")));
        m.put("その legend を外す", d -> d.id("o").removeChild(d.id("l0")));
        m.put("最初の legend を外す", d -> d.keep("l1", d.id("o").removeChild(d.id("l1"))));
        m.put("末尾へ戻す", d -> d.id("o").appendChild(d.kept("l1")));
        m.put("legend を足して 2 つに", d -> d.id("o").insertBefore(d.legend("l2", "n2"), d.id("l1")));
        m.put("legend の順を替える", d -> d.id("o").arrangeChildren(d.swapped(d.id("o"), d.id("l2"), d.id("l1"))));
        m.put("legend の順を戻す", d -> d.id("o").arrangeChildren(d.swapped(d.id("o"), d.id("l2"), d.id("l1"))));
        m.put("欄を無効の外へ移す", d -> d.id("f").appendChild(d.id("c")));
        m.put("欄を無効の中へ移す", d -> d.id("i").appendChild(d.id("z")));
        m.put("入れ子ごと外へ移す", d -> d.id("f").appendChild(d.id("i")));
        m.put("入れ子ごと中へ戻す", d -> d.id("o").appendChild(d.id("i")));
        m.put("中の fieldset も無効に", d -> d.id("i").setAttribute("disabled", ""));
        m.put("外を有効に", d -> d.id("o").removeAttribute("disabled"));
        m.put("中も有効に", d -> d.id("i").removeAttribute("disabled"));
        m.put("外の欄が満たさなくなる", d -> d.id("out").setAttribute("required", ""));
        m.put("外の欄の fieldset を無効に", d -> d.id("xf").setAttribute("disabled", ""));
        m.put("外の欄の fieldset を有効に", d -> d.id("xf").removeAttribute("disabled"));
        m.put("満たさない欄の form の id を外す", d -> d.id("g").setAttribute("id", "g2"));
        m.put("満たさない欄の form の id を戻す", d -> d.id("g2").setAttribute("id", "g"));
        m.put("満たさない外の欄を外す", d -> d.keep("out", d.id("xf").removeChild(d.id("out"))));
        m.put("満たさない外の欄を戻す", d -> d.id("xf").appendChild(d.kept("out")));
        m.put("外の欄が満たす", d -> d.id("out").setAttribute("value", "v"));
        m.put("外の欄の持ち主を替える", d -> d.id("out").setAttribute("form", "f"));
        m.put("外の欄の持ち主を戻す", d -> d.id("out").setAttribute("form", "g"));
        m.put("中の欄を form 属性で外へ", d -> d.id("a").setAttribute("form", "g"));
        m.put("中の欄の form 属性を外す", d -> d.id("a").removeAttribute("form"));
        m.put("見出しの選択肢の値が文字になる", d -> d.id("s0").removeAttribute("value"));
        m.put("その文字を空に", d -> d.text("s0").setData(""));
        m.put("その文字を戻す", d -> d.text("s0").setData("choose"));
        m.put("見出しの選択肢の値を空に", d -> d.id("s0").setAttribute("value", ""));
        m.put("選択肢の selected", d -> d.id("s1").setAttribute("selected", ""));
        m.put("選択肢の値を空に", d -> d.id("s1").setAttribute("value", ""));
        m.put("選択肢の selected を外す", d -> d.id("s1").removeAttribute("selected"));
        m.put("見出しの選択肢を無効に", d -> d.id("s0").setAttribute("disabled", ""));
        m.put("組を無効に", d -> d.id("og").setAttribute("disabled", ""));
        m.put("組を有効に", d -> d.id("og").removeAttribute("disabled"));
        m.put("見出しの選択肢を外す", d -> d.id("s").removeChild(d.id("s0")));
        m.put("選択肢の組を外す", d -> d.keep("og", d.id("s").removeChild(d.id("og"))));
        m.put("選択肢の組を戻す", d -> d.id("s").appendChild(d.kept("og")));
        m.put("ラジオボタンが form 属性で別の組へ", d -> d.id("rb").setAttribute("form", "r1"));
        m.put("ラジオボタンの名前が替わる", d -> d.id("rb").setAttribute("name", "m"));
        m.put("ラジオボタンの名前が戻る", d -> d.id("rb").setAttribute("name", "n"));
        m.put("ラジオボタンが元の組へ", d -> d.id("rb").removeAttribute("form"));
        m.put("ラジオボタンを選ぶ", d -> d.id("ra").setAttribute("checked", ""));
        m.put("select を無効に", d -> d.id("s").setAttribute("disabled", ""));
        return m;
    }

    @Test
    void everyChangeMatchesTheFromScratchFrame() {
        for (String rule : RULES) {
            try (StandaloneHost v = host(rule, BODY)) {
                Dom d = new Dom(v);
                steps().forEach((name, step) -> {
                    step.accept(d);
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), rule + " / " + name);
                });
            }
        }
    }

    /** 全ての規則を 1 つのシートに置いても同じ（範囲の和で漏れない）。 */
    @Test
    void theRulesTogetherMatchToo() {
        try (StandaloneHost v = host(String.join("\n", RULES), BODY)) {
            Dom d = new Dom(v);
            steps().forEach((name, step) -> {
                step.accept(d);
                v.ui().flushInvalidation();
                assertNull(FrameOracle.firstDifference(v), name);
            });
        }
    }

    /** 台帳に積むのは中の欄の分だけで、欄でない中身・無効と関係の無い子の増減には比例しない。 */
    @Test
    void theCostFollowsTheControlsInside() {
        String rows = "<div><span>t</span></div>".repeat(3000);
        try (StandaloneHost v = host("input:disabled { color: red }", "<fieldset id=o><legend><input></legend>" + rows + "<input><input>" + rows + "</fieldset>")) {
            Dom d = new Dom(v);
            ChangeLedger ledger = ((HtmlDocument) d.id("o").getOwnerDocument()).interactionState().changeLedger();
            for (int k = 0; k < 3; k++) {
                if (k == 1) d.id("o").removeAttribute("disabled");
                else d.id("o").setAttribute("disabled", "");
                assertTrue(ledger.pendingCount() <= 12, "fieldset の切り替え: " + ledger.pendingCount());
                v.ui().flushInvalidation();
                assertNull(FrameOracle.firstDifference(v));
            }
            for (int i = 0; i < 50; i++) d.id("o").appendChild(HtmlElement.create("div"));
            assertTrue(ledger.pendingCount() <= 2 * 50, "無効な fieldset への 50 回の追加: " + ledger.pendingCount()); // 親の 2 件だけ
            v.ui().flushInvalidation();
            assertEquals(3, controls(v.root()), "数えた欄");
        }
    }

    private static int controls(HtmlNode n) {
        int c = "input".equals(n.tag) ? 1 : 0;
        for (HtmlNode k : n.children()) c += controls(k);
        return c;
    }

    private static StandaloneHost host(String css, String body) {
        StandaloneHost v = new StandaloneHost("<html><head><style>" + css + "</style></head><body>" + body + "</body></html>", 500, 400, FontResolver.FALLBACK);
        v.ui().flushInvalidation();
        return v;
    }

    /** 文書の要素を id で引き、外した要素を後の手のために覚える。 */
    private static final class Dom {
        private final StandaloneHost host;
        private final Map<String, HtmlNode> kept = new LinkedHashMap<>();

        Dom(StandaloneHost host) {
            this.host = host;
        }

        HtmlElement id(String id) {
            return (HtmlElement) host.root().getNodeById(id);
        }

        void keep(String id, Object node) {
            kept.put(id, (HtmlNode) node);
        }

        HtmlNode kept(String id) {
            return kept.remove(id);
        }

        Text text(String id) {
            return (Text) id(id).children().getFirst();
        }

        /** {@code parent} の子の並びで、{@code a} と {@code b} を入れ替えたもの。 */
        List<HtmlNode> swapped(HtmlNode parent, HtmlNode a, HtmlNode b) {
            return parent.children().stream().map(c -> c == a ? b : c == b ? a : c).toList();
        }

        HtmlElement legend(String id, String field) {
            HtmlElement legend = HtmlElement.create("legend"), input = HtmlElement.create("input");
            legend.setAttribute("id", id);
            input.setAttribute("id", field);
            legend.appendChild(input);
            legend.appendChild(HtmlElement.create("p"));
            return legend;
        }
    }
}
