package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxChildren;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.box.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.dom.node.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.node.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node.HtmlText;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-170 判定基準 5（再生成の局所性）と §3.3 A-1/A-2: {@link BoxTreeCompiler} は {@code ChangeLedger} の凍結世代だけを入口に、
 * 変わっていない部分木を同じ参照で返し、継承値が変わらなければ子孫の作り直しを打ち切る。
 */
public class BoxTreeCompilerTest {
    /** 根・html・body・div#scroller・ul#list の 5 段。 */
    private static final int LIST_ANCESTORS = 5;

    /**
     * BX-289: 台帳のあふれの境目は文書の大きさとの比。6,000 行の一覧で 2,100 行の class を書き換える（台帳に 4,200 件で、以前の定数の
     * 4,096 件を超える）フレームは、全体を作り直さずに触れた節だけを解き直し、ゼロから作った結果と一致する。
     */
    @Test
    void manyClassChangesInALargeDocumentStayIncrementalAndMatchAFreshBuild() {
        SpikeView v = new SpikeView(SpikeView.largeList(6000).replace("<style>", "<style>li.on { color: #a00; padding-left: 9px }"), 800, 600);
        v.frame();
        assertTrue(v.ledger().capacity() >= 2 * 12_000, "全体を組んだ後の境目は節の数に合う: " + v.ledger().capacity());
        for (int round = 0; round < 2; round++) {
            for (int i = 1; i <= 2100; i++) v.byId("item-" + i).setAttribute("class", round == 0 ? "on" : "");
            LayoutFragment f = v.frame();
            assertFalse(v.compiler.stats().full(), "あふれずに増分で組む " + v.compiler.stats());
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f), "round " + round);
        }
    }

    @Test
    void quiescentFrameReturnsSameTreeAndFragment() {
        SpikeView v = new SpikeView(SpikeView.largeList(200), 800, 600);
        LayoutFragment f1 = v.frame();
        BoxNode r1 = v.boxRoot;
        LayoutFragment f2 = v.frame();
        assertSame(r1, v.boxRoot);
        assertSame(f1, f2);
        assertEquals(0, v.compiler.stats().rebuiltBoxes());
        assertEquals(0, v.compiler.stats().restyled());
        assertEquals(1, v.cacheStats().layoutHits);
        assertEquals(0, v.cacheStats().layoutComputes);
    }

    @Test
    void insertAndRemoveIn8000ChildListRebuildOnlyAncestorPathAndOneChunk() {
        SpikeView v = new SpikeView(SpikeView.largeList(8000), 800, 600);
        v.frame();
        BoxChildren before = list(v).children;
        assertEquals(250, before.chunkCount());
        for (String where : new String[]{"item-1", "item-4000", "item-8000", null}) {
            HtmlNode ul = v.byId("list");
            HtmlElement li = HtmlElement.create("li");
            li.updateTextContent("inserted");
            ul.insertBefore(li, where == null ? null : v.byId(where));
            v.frame();
            BoxTreeCompiler.Stats st = v.compiler.stats();
            assertFalse(st.full());
            assertEquals(LIST_ANCESTORS + 2, st.rebuiltBoxes(), where + ": 祖先 5 ＋ 新しい li と文字 " + st);
            assertTrue(st.rebuiltChunks() <= 2, where + ": 作り直したチャンク " + st);
            assertTrue(sharedChunks(before, list(v).children) >= 249, where + ": 共有したチャンク");
            float hit = (float) v.cacheStats().chunkHits / (v.cacheStats().chunkHits + v.cacheStats().chunkComputes);
            // 一覧の 250 チャンクのうち変わったのは 1 個: 残り 249 は同じ (BoxChunk, 制約) で当たる（未変更チャンクのヒット率 100%）
            assertTrue(v.cacheStats().chunkHits >= 249 && hit >= 0.95f, where + ": " + v.cacheStats());

            before = list(v).children;
            ul.removeChild(li);
            v.frame();
            st = v.compiler.stats();
            assertEquals(LIST_ANCESTORS, st.rebuiltBoxes(), where + ": 削除は祖先 5 だけ " + st);
            assertTrue(st.rebuiltChunks() <= 2, where + ": " + st);
            assertTrue(sharedChunks(before, list(v).children) >= 249, where);
            before = list(v).children;
        }
    }

    @Test
    void textChangeRebuildsPathWithoutRestyle() {
        SpikeView v = new SpikeView(SpikeView.largeList(300), 800, 600);
        v.frame();
        ((HtmlText) v.byId("item-150").children().get(0)).setData("changed text");
        v.frame();
        assertEquals(LIST_ANCESTORS + 2, v.compiler.stats().rebuiltBoxes());
        assertEquals(0, v.compiler.stats().restyled(), "文字の変更はスタイルを解き直さない");
    }

    @Test
    void nonInheritedChangeStopsAtTheElement() {
        SpikeView v = new SpikeView(SpikeView.largeList(300), 800, 600);
        v.frame();
        BoxNode li = find(v.boxRoot, v.byId("item-150"));
        BoxNode text = li.children.get(0);
        ((HtmlElement) v.byId("item-150")).setAttribute("style", "padding:9px");
        v.frame();
        BoxNode li2 = find(v.boxRoot, v.byId("item-150"));
        assertNotSame(li, li2);
        assertSame(text, li2.children.get(0), "非継承の変更: 子は同じ参照（継承群が同じ参照のまま）");
        assertSame(li.style.inherited, li2.style.inherited);
        assertEquals(1, v.compiler.stats().restyled());
    }

    @Test
    void inheritedOverrideCutsPropagation() {
        SpikeView v = new SpikeView("<html><body><div id=a><div id=b style='color:red'><p id=p>x</p></div><p id=q>y</p></div></body></html>", 800, 600);
        v.frame();
        BoxNode p = find(v.boxRoot, v.byId("p")), q = find(v.boxRoot, v.byId("q")), b = find(v.boxRoot, v.byId("b"));
        ((HtmlElement) v.byId("a")).setAttribute("style", "color:blue");
        v.frame();
        BoxNode b2 = find(v.boxRoot, v.byId("b"));
        assertSame(b, b2, "b は color を上書きしているので、解き直しても前回と同値 → 同じ参照");
        assertSame(p, find(v.boxRoot, v.byId("p")), "b の下は作り直さない");
        assertNotSame(q, find(v.boxRoot, v.byId("q")), "q は新しい color を継承する");
    }

    @Test
    void inlineInheritFollowsParentsNonInheritedChangeWithoutSheetRules() {
        // シートの規則は inherit を使わず、style 属性だけが使う。親の継承しない値（width）の変化が子の算出値へ届く（BX-285）
        SpikeView v = new SpikeView("<html><body><div id=a style='width:100px'><div id=b style='width:inherit;height:10px'></div></div>"
                + "</body></html>", 800, 600);
        v.frame();
        ((HtmlElement) v.byId("a")).setAttribute("style", "width:200px");
        LayoutFragment f = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f));
        assertEquals(200f, SpikeView.find(f, "b")[2]);
    }

    @Test
    void inheritedChangeRestylesSubtree() {
        SpikeView v = new SpikeView(SpikeView.largeList(100), 800, 600);
        v.frame();
        ((HtmlElement) v.byId("list")).setAttribute("style", "font-size:20px");
        v.frame();
        // li は宣言が書体に依らないので継承する群だけを作り直す（BX-243）。li と文字の全てが新しい値を受け取る
        assertTrue(v.compiler.stats().restyled() + v.compiler.stats().reinherited() >= 200, "li と文字は全て解き直す: " + v.compiler.stats());
        assertEquals(20f, find(v.boxRoot, v.byId("item-7")).style.inherited.fontSize);
    }

    @Test
    void replacedNodeAtSamePositionGetsFreshBox() {
        // DOM の番号は削除で解放・再利用される。番号で照合すると、同じ位置に入った新しい節に古い箱を取り違える（§3.3 の知見）
        SpikeView v = new SpikeView(SpikeView.largeList(50), 800, 600);
        v.frame();
        HtmlNode ul = v.byId("list"), old = v.byId("item-5"), next = v.byId("item-6");
        ul.removeChild(old);
        HtmlElement fresh = HtmlElement.create("li");
        fresh.updateTextContent("fresh");
        ul.insertBefore(fresh, next);
        v.frame();
        BoxNode b = find(v.boxRoot, fresh);
        assertNotNull(b);
        assertEquals("fresh", b.children.get(0).text);
        assertEquals(null, find(v.boxRoot, old));
    }

    @Test
    void nodelessChangeRebuildsWholeTree() {
        SpikeView v = new SpikeView(SpikeView.largeList(50), 800, 600);
        v.frame();
        v.ledger().append(null, ChangeKind.STYLE);
        v.frame();
        assertTrue(v.compiler.stats().full());
        v.ledger().append(null, ChangeKind.SCROLL);
        v.frame();
        assertFalse(v.compiler.stats().full(), "スクロールは箱の木に効かない");
        assertEquals(0, v.compiler.stats().rebuiltBoxes());
    }

    /**
     * BX-265・BX-267: 兄弟の規則がある 1 万行の一覧の先頭近くの 1 個の挿入・削除は、台帳をあふれさせず（全体を作り直さず）、規則が届く子だけを
     * 解き直す（{@code SiblingWindow}）。{@code +} と後ろから数える位置は変わった所の数個、前から {@code B} 以下を数える位置は {@code B} 個まで、
     * 一致が周期の {@code :nth-child(odd)} は後ろの全て。規則が子の子孫に及ぶ（{@code li + li b}）なら届く子の部分木まで。
     */
    @Test
    void siblingRuleInsertNearTheHeadOfTenThousandRowsRestylesOnlyWhatTheRulesReach() {
        Object[][] cases = {
                {"li + li { margin-top: 1px } li:nth-last-child(2) { padding-left: 3px } li:first-child { color: red }", 1, 8},
                {"li + li b { color: red }", 1, 8},
                {"li:nth-child(-n+300) { padding-left: 2px }", 295, 310},
                {"li:nth-child(odd) { padding-left: 2px }", 9_990, 10_010},
        };
        for (Object[] c : cases) {
            String rule = (String) c[0];
            SpikeView v = new SpikeView(SpikeView.largeList(10_000).replace("li { padding", rule + " li { padding"), 800, 600);
            v.frame();
            HtmlNode ul = v.byId("list");
            for (boolean remove : new boolean[]{false, true}) {
                if (remove) ul.removeChild(ul.children().get(1));
                else ul.insertBefore(HtmlElement.create("li"), ul.children().get(1));
                assertTrue(v.ledger().pendingCount() <= 4, rule + ": 台帳は兄弟の数に比例しない " + v.ledger().pendingCount());
                v.frame();
                BoxTreeCompiler.Stats st = v.compiler.stats();
                assertFalse(st.full(), rule + ": 全体を作り直さない " + st);
                assertTrue(st.restyled() >= (int) c[1] && st.restyled() <= (int) c[2], rule + ": 規則が届く子だけを解き直す " + st);
                if ((int) c[2] < 1_000) assertTrue(st.reusedChunks() >= 300, rule + ": 届かないチャンクは前回の参照のまま " + st);
            }
        }
    }

    private static BoxNode list(SpikeView v) {
        return find(v.boxRoot, v.byId("list"));
    }

    private static int sharedChunks(BoxChildren a, BoxChildren b) {
        Set<Object> s = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < a.chunkCount(); i++) s.add(a.chunk(i));
        int n = 0;
        for (int i = 0; i < b.chunkCount(); i++) if (s.contains(b.chunk(i))) n++;
        return n;
    }

    public static BoxNode find(BoxNode b, HtmlNode node) {
        if (b.node == node) return b;
        for (int i = 0, n = b.children.size(); i < n; i++) {
            BoxNode r = find(b.children.get(i), node);
            if (r != null) return r;
        }
        return null;
    }
}
