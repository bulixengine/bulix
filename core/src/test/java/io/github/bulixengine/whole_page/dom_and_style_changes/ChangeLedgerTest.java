package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.LedgerProbe;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.V3Fresh;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-157A L0・L1（変更台帳。設計書 §3.6）: ①台帳の単体〔追記・凍結・世代・祖先を辿る {@code touches}・あふれ・節を絞れない変更〕
 * ②<b>台帳が文字・描画だけの属性の唯一の入口</b>（BX-188 で読み手 {@code ChangeReads} を消し、ビューは凍結した台帳を直接読む）:
 * 乱数の操作列のどの手でも、結果は最初から作った結果と一致する。台帳の追記が取りこぼされる変異は、結果が古いままになって殺される。
 */
public class ChangeLedgerTest {
    /** root(div) > [a(section) > b(p)], c(span)。{@code out} に b・c・a を返す。 */
    private static HtmlElement tree(HtmlElement[] out) {
        HtmlElement root = HtmlElement.create("div"), a = HtmlElement.create("section"), b = HtmlElement.create("p"), c = HtmlElement.create("span");
        root.appendChild(a);
        a.appendChild(b);
        root.appendChild(c);
        out[0] = b;
        out[1] = c;
        out[2] = a;
        return root;
    }

    @Test
    void appendFreezeAndTouchesWalkAncestorsOnly() {
        HtmlElement[] n = new HtmlElement[3];
        HtmlElement root = tree(n);
        HtmlElement b = n[0], c = n[1], a = n[2];
        ChangeLedger l = new ChangeLedger();
        assertEquals(0L, l.freeze());
        assertEquals(0L, l.epoch(), "何も無い静止フレームは世代を進めない");
        l.append(b, ChangeKind.TEXT);
        l.append(b, ChangeKind.TEXT); // 同じ節の同じ変更が続くだけ
        assertEquals(1, l.pendingCount());
        assertTrue(l.pendingHas(b, ChangeKind.TEXT));
        assertFalse(l.pendingHas(b, ChangeKind.ATTR));
        assertEquals(1L, l.freeze());
        assertEquals(0, l.pendingCount());
        assertEquals(1, l.frozenSize());
        assertTrue(l.frozenIs(0, ChangeKind.TEXT) && l.frozenNode(0) == b);
        assertTrue(LedgerProbe.touches(l, b) && LedgerProbe.touches(l, a) && LedgerProbe.touches(l, root), "自分と祖先は触れられている");
        assertFalse(LedgerProbe.touches(l, c), "兄弟の部分木は触れられていない");
        assertEquals(2L, l.freeze(), "凍結した世代が残っているので次の凍結で世代が進み、中身は空になる");
        assertFalse(LedgerProbe.touches(l, b));
        assertEquals(0, l.frozenSize());
        assertEquals(2L, l.freeze(), "空から空は進めない");
    }

    @Test
    void nodelessAndOverflowTouchEverything() {
        HtmlElement[] n = new HtmlElement[3];
        tree(n);
        ChangeLedger l = new ChangeLedger();
        l.append(null, ChangeKind.STYLE);
        l.append(n[0], ChangeKind.TEXT);
        l.freeze();
        assertTrue(LedgerProbe.touches(l, n[1]), "節を絞れない変更は全体に効く");
        assertFalse(l.frozenOverflow());
        assertEquals(2, l.frozenSize(), "節を絞れない変更があっても、個々の変更は読める");
        l.freeze();
        for (int i = 0; i < ChangeLedger.MIN_CAPACITY + 5; i++) l.append(HtmlElement.create("i"), ChangeKind.STYLE);
        assertEquals(Integer.MAX_VALUE, l.pendingCount(), "あふれたら個々を捨てる");
        l.freeze();
        assertTrue(LedgerProbe.touches(l, n[1]));
        assertTrue(l.frozenOverflow());
    }

    @Test
    void overflowThresholdFollowsTheDocumentSize() {
        ChangeLedger l = new ChangeLedger();
        assertEquals(ChangeLedger.MIN_CAPACITY, l.capacity());
        l.fitDocument(10);
        assertEquals(ChangeLedger.MIN_CAPACITY, l.capacity(), "小さな文書は下限のまま");
        l.fitDocument(20_000);
        assertEquals(20_000 * ChangeLedger.ENTRIES_PER_NODE, l.capacity());
        for (int i = 0; i < 39_999; i++) l.append(HtmlElement.create("i"), ChangeKind.STYLE);
        assertEquals(39_999, l.pendingCount(), "境目までは個々を持つ");
        l.append(HtmlElement.create("i"), ChangeKind.STYLE);
        l.append(HtmlElement.create("i"), ChangeKind.STYLE);
        assertEquals(Integer.MAX_VALUE, l.pendingCount(), "境目を超えたらあふれる");
        l.freeze();
        assertTrue(l.frozenOverflow());
        l.fitDocument(100);
        for (int i = 0; i < ChangeLedger.MIN_CAPACITY + 1; i++) l.append(HtmlElement.create("i"), ChangeKind.STYLE);
        assertEquals(Integer.MAX_VALUE, l.pendingCount(), "文書が小さくなれば境目も下がる");
    }

    private static final String HTML = "<style>.hot{color:red} .row:hover{background:#eef} .big{font-size:20px}</style>"
            + "<div id=list><div class=row id=r0>row 0</div><div class=row id=r1>row 1 <b>x</b></div><div class=row id=r2>row 2</div>"
            + "<div class=row id=r3>row 3</div><div class=row id=r4>row 4</div></div><progress id=pg value=3 max=10></progress><p id=tail>tail</p>";

    private static void walk(HtmlNode n, List<HtmlNode> out) {
        out.add(n);
        for (HtmlNode c : n.children()) walk(c, out);
    }

    private static String sig(TestItem i) {
        return i.id() + "|" + i.baseId() + "|" + i.type() + "|" + i.x() + "," + i.y() + "," + i.width() + "," + i.height()
                + "|" + i.text() + "|" + i.color() + "|" + i.bgColor();
    }

    /** 今の表示リストと、同じ DOM から最初から作った表示リスト。 */
    private static List<List<String>> liveAndFresh(StandaloneHost v) {
        EngineView ui = v.ui();
        ui.flushInvalidation();
        List<String> live = new ArrayList<>(), fresh = new ArrayList<>();
        for (TestItem i : TestItems.of(ui)) live.add(sig(i));
        for (TestItem i : V3Fresh.displayList(ui)) fresh.add(sig(i));
        return List.of(live, fresh);
    }

    @Test
    void randomChangesMatchAFreshBuildAtEveryStepWithTheLedgerAsTheOnlyInlet() {
        for (long seed = 1; seed <= 12; seed++) {
            Random rnd = new Random(seed);
            try (StandaloneHost v = new StandaloneHost(HTML, 320, 240, FontResolver.FALLBACK); var be = new MutationScenario.NoDraw()) {
                ResizeSettle.freezeClock(v); // 止めた時計: リサイズの間引きが実時間に依らない
                v.frame(1000, be, true);
                for (int step = 0; step < 40; step++) {
                    List<HtmlNode> all = new ArrayList<>();
                    walk(v.root(), all);
                    HtmlNode t = all.get(rnd.nextInt(all.size()));
                    String what;
                    switch (rnd.nextInt(8)) {
                        case 0 -> { if (t instanceof HtmlElement e) e.setAttribute("class", rnd.nextBoolean() ? "row hot" : "row"); what = "class"; }
                        case 1 -> { if (t instanceof HtmlElement e) e.setAttribute("style", "padding-left:" + rnd.nextInt(20) + "px"); what = "style"; }
                        case 2, 3 -> { if (t instanceof HtmlText x) x.setData("t" + rnd.nextInt(1000) + (rnd.nextBoolean() ? " longer text to wrap" : "")); what = "text"; }
                        case 4 -> {
                            if (t instanceof HtmlElement e) {
                                HtmlElement add = (HtmlElement) ((HtmlDocument) v.root().nodeDocument()).createElement("div");
                                add.setAttribute("class", "row");
                                add.setTextContent("n" + step);
                                e.appendChild(add);
                            }
                            what = "append";
                        }
                        case 5 -> { if (!t.children().isEmpty() && t != v.root()) t.removeChild(t.children().get(rnd.nextInt(t.children().size()))); what = "remove"; }
                        case 6 -> { HtmlNode pg = v.root().getNodeById("pg"); if (pg instanceof HtmlElement e) e.setAttribute("value", String.valueOf(rnd.nextInt(10))); what = "attr"; }
                        default -> { v.mouseMove(rnd.nextInt(320), rnd.nextInt(240)); what = "hover"; }
                    }
                    List<List<String>> r = liveAndFresh(v);
                    assertEquals(r.get(1), r.get(0), "seed " + seed + " step " + step + " " + what);
                }
            }
        }
    }

    /**
     * 文字の変化の入口は台帳だけ（BX-176 ④。新経路は汚れ印を読まない）: 台帳に載れば最初から作った結果と同じになり、追記が取りこぼされると
     * 反映されない（別の経路が拾って偶然に正しくなることが無い）。
     */
    @Test
    void theLedgerIsTheOnlyInletOfTheTextRelayout() {
        for (boolean drop : new boolean[]{false, true}) {
            try (StandaloneHost v = new StandaloneHost(HTML, 320, 240, FontResolver.FALLBACK); var be = new MutationScenario.NoDraw()) {
                ResizeSettle.freezeClock(v);
                v.frame(1000, be, true);
                HtmlText text = (HtmlText) v.root().getNodeById("tail").children().get(0);
                text.setData("changed text that is rather longer");
                if (drop) {
                    ChangeLedger l = v.ui().interactionState().changeLedger();
                    l.freeze();
                    l.freeze(); // 追記が失われた状態（世代が 1 つ進んで捨てられる）
                }
                List<List<String>> r = liveAndFresh(v);
                boolean shown = r.get(0).stream().anyMatch(sig -> sig.contains("|changed"));
                if (drop) {
                    assertFalse(shown, "台帳に載らなければ文字の変化は反映されない（新経路の入口は台帳だけ）");
                } else {
                    assertTrue(shown, "台帳に載れば文字の変化が反映される");
                    assertEquals(r.get(1), r.get(0), "最初から作った結果と同じ");
                }
            }
        }
    }

    @Test
    void hoverAndResizeReachTheLedger() {
        try (StandaloneHost v = new StandaloneHost(HTML, 320, 240, FontResolver.FALLBACK); var be = new MutationScenario.NoDraw()) {
            ChangeLedger l = v.ui().interactionState().changeLedger();
            v.frame(1000, be, true);
            assertEquals(0, l.pendingCount());
            // :hover の規則（.row:hover）が掛かる行の上へ（状態を読む規則の無い要素のホバーは何も変えないので台帳に載らない）
            v.mouseMove(20, 15);
            assertTrue(l.pendingCount() > 0, "ホバーで台帳に載る（対話状態の入口）");
            v.frame(1016, be, true);
            v.resize(300, 240);
            assertEquals(0, l.pendingCount(), "リサイズは台帳に積まない（解き方の差し替えが視口に依る要素だけを解き直す。BX-349）");
            assertTrue(v.needsFrame(), "リサイズの予約でフレームが要る");
        }
    }
}
