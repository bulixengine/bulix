package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import io.github.bulixengine.core.l2_document.dom.node_tree.LedgerProbe;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeIds;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import org.junit.jupiter.api.Test;

/**
 * 節の同一性（鍵は番号から導き、文字列 id を属性へ振らない）・子の並びの位置・セレクタの索引・擬似状態。
 * BX-198 で番号の空間から木の形と Bloom の写しを除いたので、位置と索引は子の並びと属性からその場で保つ形を確かめる。
 */
class NodeIdentityTest {

    private static final String PAGE = "<html><head><title>t</title></head><body>"
            + "<div id=\"a\" class=\"card big\"><span>x</span> text <b id=\"bold\">y</b></div>"
            + "<ul><li>1</li><li class=\"on\">2</li></ul><p>tail</p></body></html>";

    private static HtmlDocument doc(String html) {
        return (HtmlDocument) HtmlParser.parseDocument(html);
    }

    private static void walk(HtmlNode n, List<HtmlNode> out) {
        out.add(n);
        for (HtmlNode c : n.children()) walk(c, out);
    }

    private static List<HtmlNode> all(HtmlNode root) {
        List<HtmlNode> out = new ArrayList<>();
        walk(root, out);
        return out;
    }

    @Test
    void parserNoLongerWritesSyntheticIdsIntoAttributes() {
        HtmlDocument d = doc(PAGE);
        int explicit = 0;
        for (HtmlNode n : all(d)) {
            String id = n.getAttribute("id");
            if (id != null) {
                assertFalse(id.startsWith("gen_") || id.startsWith("txt_"), "合成 id が属性に残っている: " + id);
                if (!id.isEmpty() && n != d) explicit++; // 文書の根（html_root）は索引に載せない
            }
        }
        // 索引に載るのは作者が書いた id だけ
        assertEquals(explicit, d.indexedNodeCount(), "id 索引の件数 = 明示 id を持つ節の数");
        assertEquals(2, explicit, "a, bold");
    }

    @Test
    void keyIsExplicitIdOrDerivedFromArenaNumber() {
        HtmlDocument d = doc(PAGE);
        HtmlNode a = d.getElementById("a");
        assertEquals("a", a.key());
        assertEquals("a", a.getId());

        HtmlNode span = a.children().get(0);
        assertEquals("", span.getId(), "DOM の id は作者の値だけ");
        assertEquals("~" + span.nodeId(), span.key());
        HtmlNode text = a.children().get(1);
        assertEquals(NodeType.TEXT, text.nodeType);
        assertEquals("~t" + text.nodeId(), text.key());

        assertSame(span, d.getNodeById(span.key()), "派生鍵は番号から節へ引ける");
        assertSame(text, d.getNodeById(text.key()));
        assertSame(a, d.getNodeById("a"));
        assertNull(d.getElementById("zzz"));
        assertNull(d.getNodeById("~99999"));
        assertNull(d.getNodeById("~12x"));
    }

    @Test
    void numberingIsPreOrderAndIdenticalAcrossParses() {
        HtmlDocument d1 = doc(PAGE), d2 = doc(PAGE);
        List<HtmlNode> n1 = all(d1), n2 = all(d2);
        assertEquals(n1.size(), n2.size());
        for (int i = 0; i < n1.size(); i++) {
            assertEquals(i, n1.get(i).nodeId(), "行きがけ順の番号");
            assertEquals(n1.get(i).key(), n2.get(i).key(), "同じ文書なら鍵が揃う（サーバーとクライアントの対応付け）");
        }
        NodeIds arena = d1.nodeIds();
        assertEquals(n1.size(), arena.staticCount());
        // 行きがけ順なら部分木は連続区間: 部分木の最大番号 + 1 = id + 部分木の大きさ
        for (HtmlNode n : n1) {
            int max = all(n).stream().mapToInt(HtmlNode::nodeId).max().getAsInt();
            assertEquals(n.nodeId() + all(n).size(), max + 1);
        }
    }

    @Test
    void siblingIndexAndSelectorIndexMirrorTheTree() {
        HtmlDocument d = doc(PAGE);
        assertTreeIndexesMatch(d);
    }

    /** 子の並びの位置と、セレクタの索引（自分の Bloom は属性どおり・子孫の Bloom は子孫の和を含む）が木と一致する。 */
    static void assertTreeIndexesMatch(HtmlNode root) {
        for (HtmlNode n : all(root)) {
            for (int i = 0; i < n.children().size(); i++) {
                HtmlNode c = n.children().get(i);
                assertEquals(i, c.indexInParent(), "indexInParent of child " + i + " of " + n.tag);
                assertSame(n, c.parent());
                assertSame(i == 0 ? null : n.children().get(i - 1), c.getPreviousSibling());
                assertSame(i == n.children().size() - 1 ? null : n.children().get(i + 1), c.getNextSibling());
            }
            long expected = SelectorIndex.nameBits(n.tag) | SelectorIndex.nameBits(n.getId());
            List<Integer> classHashes = new ArrayList<>();
            for (String c : n.getClasses()) {
                classHashes.add(c.hashCode());
                expected |= SelectorIndex.nameBits(c);
            }
            assertArrayEquals(classHashes.stream().mapToInt(Integer::intValue).toArray(), SelectorIndex.classHashes(n),
                    "class のハッシュは属性どおり: " + n.tag);
            assertEquals(expected, SelectorIndex.selfBloom(n), "自分の Bloom は属性どおり: " + n.tag);
            long union = 0L;
            for (HtmlNode x : all(n)) union |= SelectorIndex.selfBloom(x);
            assertTrue(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(n), union), "子孫の Bloom は子孫の和を含む: " + n.tag);
        }
    }

    @Test
    void mutationsKeepIndexesAndNeverLeakNumbers() {
        HtmlDocument d = doc(PAGE);
        HtmlNode body = d.getElementById("a").parent();
        Random random = new Random(7);
        for (int step = 0; step < 400; step++) {
            List<HtmlNode> nodes = all(d);
            HtmlNode target = nodes.get(random.nextInt(nodes.size()));
            if (target.nodeType == NodeType.TEXT || target == d) continue;
            try {
            switch (random.nextInt(9)) {
                case 0 -> target.appendChild(HtmlElement.create(random.nextBoolean() ? "div" : "span"));
                case 1 -> {
                    if (!target.children().isEmpty() && target != d) {
                        HtmlNode kid = target.children().get(random.nextInt(target.children().size()));
                        target.removeChild(kid);
                    }
                }
                case 2 -> { // 木の中での付け替え（同じ文書の別の親へ）
                    HtmlNode mover = nodes.get(random.nextInt(nodes.size()));
                    if (mover != d && mover != target && !mover.contains(target) && mover.parent() != null) {
                        target.appendChild(mover);
                    }
                }
                case 3 -> target.setTextContent("t" + step);
                case 4 -> target.setAttribute("class", "m" + random.nextInt(5) + " k" + step);
                case 5 -> { // 構築の口（パーサ・バインディングの経路）: まとめて足す・条件で外す
                    if (random.nextBoolean()) {
                        HtmlElement em = HtmlElement.create("em"), u = HtmlElement.create("u");
                        NodeBuild.insertChildren(target, random.nextInt(target.children().size() + 1), List.of(em, u));
                    } else {
                        for (HtmlNode c : List.copyOf(target.children())) if (c.nodeType == NodeType.ELEMENT && random.nextInt(3) == 0) NodeBuild.removeChild(target, c);
                    }
                }
                case 6 -> {
                    if (!target.children().isEmpty()) {
                        HtmlElement s = HtmlElement.create("s");
                        int at = random.nextInt(target.children().size());
                        HtmlNode old = NodeBuild.removeChild(target, at);
                        NodeBuild.insertChild(target, at, s);
                        NodeBuild.linkParent(old, null);
                    }
                }
                case 7 -> HtmlMarkup.replaceInner(target, "<b class=\"in" + step + "\">x</b><i>y</i>");
                default -> {
                    if (!target.children().isEmpty()) {
                        HtmlNode ref = target.children().get(random.nextInt(target.children().size()));
                        target.insertBefore(HtmlElement.create("i"), ref);
                    }
                }
            }
            } catch (RuntimeException ignoredIllegalHierarchyMove) {
                // DOM が拒否した操作（循環など）。木は変わっていないので、そのまま検証へ進む
            }
            assertTreeIndexesMatch(d);
            NodeIds a = d.nodeIds();
            int treeSize = all(d).size();
            // 静的領域から外れた節は欠番として予約されるので、生きている番号 = 木にいる節の数
            assertEquals(treeSize, a.liveCount(), "step " + step + ": 生きている番号と木の節の数が一致する（漏れなし）");
        }
        assertNotNull(body);
    }

    @Test
    void staticNodeKeepsItsKeyWhenMovedAndDynamicNumbersAreRecycled() {
        HtmlDocument d = doc(PAGE);
        HtmlNode a = d.getElementById("a");
        HtmlNode span = a.children().get(0);
        String spanKey = span.key();
        int staticCount = d.nodeIds().staticCount();

        HtmlNode ul = d.querySelector("ul");
        ul.appendChild(span); // 移動
        assertEquals(spanKey, span.key(), "静的な節は移動しても鍵が変わらない");
        assertSame(span, d.getNodeById(spanKey));

        HtmlElement fresh = HtmlElement.create("div");
        ul.appendChild(fresh);
        int freshId = fresh.nodeId();
        assertTrue(freshId >= staticCount, "新しい節は動的領域");
        ul.removeChild(fresh);
        HtmlElement next = HtmlElement.create("div");
        ul.appendChild(next);
        assertEquals(freshId, next.nodeId(), "動的な番号は解放後に再利用される");
        assertNull(d.getNodeById("~9999"), "存在しない番号は引けない");
    }

    @Test
    void detachedFragmentsGetTheirOwnNumberingOnDemand() {
        HtmlNode frag = HtmlParser.parseFragment("<p>a<b>b</b></p><i>c</i>", "div");
        List<HtmlNode> nodes = all(frag);
        for (int i = 0; i < nodes.size(); i++) assertEquals(i, nodes.get(i).nodeId());
        HtmlNode p = frag.children().get(0);
        assertSame(p, frag.getNodeById(p.key()));
        assertNotSame(nodes.get(0).nodeIds(), doc(PAGE).nodeIds());
        assertTreeIndexesMatch(frag);
    }

    @Test
    void virtualNodesDoNotOccupyDocumentSlots() {
        HtmlDocument d = doc(PAGE);
        NodeIds a = d.nodeIds();
        int live = a.liveCount();
        HtmlNode owner = d.getElementById("a");
        HtmlNode pseudo = HtmlElement.create("span"); // 描画が作る仮想の節: parent は持つが子の並びには載らない
        NodeBuild.linkParent(pseudo, owner);
        pseudo.setId("a_before");
        assertEquals(-1, pseudo.indexInParent(), "親の並びに載らない仮想の節");

        InteractionState state = new InteractionState();
        state.setHovered(pseudo, true);
        assertTrue(state.get(pseudo).isHovered());
        assertEquals(live, a.liveCount(), "仮想の節の状態で番号を消費しない");
        state.invalidateAll(); // 節を絞れない 1 件なので、仮想の節にも及ぶ
        state.changeLedger().freeze();
        assertTrue(LedgerProbe.touches(state.changeLedger(), pseudo));
    }

    @Test
    void classAndTagAreHashedIntoTheSelectorIndex() {
        HtmlDocument d = doc(PAGE);
        HtmlNode a = d.getElementById("a");

        assertArrayEquals(new int[]{"card".hashCode(), "big".hashCode()}, SelectorIndex.classHashes(a));
        long self = SelectorIndex.selfBloom(a);
        assertTrue(SelectorIndex.mayContain(self, SelectorIndex.nameBits("card")));
        assertTrue(SelectorIndex.mayContain(self, SelectorIndex.nameBits("div")));
        assertTrue(SelectorIndex.mayContain(self, SelectorIndex.nameBits("a")), "id も入る");

        // 子孫の class は祖先の子孫 Bloom に入る（:has() の棄却用）
        HtmlNode li = d.querySelector("li.on");
        long on = SelectorIndex.nameBits("on");
        assertTrue(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(li.parent()), on));
        assertTrue(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(d), on));

        // class を書き換えたら作り直される
        NodeBuild.putAttribute(a, "class", "zzz-m1-new");
        long fresh = SelectorIndex.nameBits("zzz-m1-new");
        assertArrayEquals(new int[]{"zzz-m1-new".hashCode()}, SelectorIndex.classHashes(a));
        assertTrue(SelectorIndex.mayContain(SelectorIndex.selfBloom(a), fresh));
        assertTrue(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(d), fresh), "祖先へ広がる");
    }

    /** 番号の無い節（仮想の節・切り離された木）も索引を持つ（以前は番号を振った節だけが Bloom を持っていた）。 */
    @Test
    void selectorIndexDoesNotNeedNumbers() {
        HtmlElement detached = HtmlElement.create("section");
        detached.setAttribute("class", "zzz-m5-detached");
        HtmlElement kid = HtmlElement.create("p");
        kid.setAttribute("id", "zzz-m5-kid");
        detached.appendChild(kid);
        assertFalse(detached.hasNodeId(), "番号は問われるまで振らない");
        assertTrue(detached.hasClass("zzz-m5-detached"));
        assertTrue(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(detached), SelectorIndex.nameBits("zzz-m5-kid")));
        assertFalse(detached.hasNodeId(), "索引を読んでも番号を振らない");

        HtmlNode pseudo = HtmlElement.create("span");
        NodeBuild.linkParent(pseudo, detached); // 子の並びに載らない仮想の節
        pseudo.setAttribute("class", "zzz-m5-virtual");
        assertTrue(pseudo.hasClass("zzz-m5-virtual"));
        assertFalse(SelectorIndex.mayContain(SelectorIndex.subtreeBloom(detached), SelectorIndex.nameBits("zzz-m5-virtual")),
                "仮想の節は親の子孫 Bloom に混ざらない");
        assertEquals(-1, pseudo.indexInParent());
    }

    @Test
    void interactionStateKeepsPseudoStateInOneStoreOnly() {
        HtmlDocument d = doc(PAGE);
        HtmlNode b = d.getElementById("bold");
        InteractionState state = new InteractionState();

        assertTrue(state.setHovered(b, true));
        assertFalse(state.setHovered(b, true), "同じ値の再設定は変化なし");
        assertTrue((state.stateBitsOf(b) & ElementState.HOVER) != 0);
        assertTrue(state.setActive(b, true));
        assertTrue((state.stateBitsOf(b) & ElementState.ACTIVE) != 0);
        state.setHovered(b, false);
        assertEquals(0, state.stateBitsOf(b) & ElementState.HOVER);
        assertTrue((state.stateBitsOf(b) & ElementState.ACTIVE) != 0, "別のビットは残る");

        int both = ElementState.CHECKED | ElementState.DISABLED;
        HtmlElement input = HtmlElement.create("input");
        for (HtmlElement e : List.of((HtmlElement) b, input)) {
            e.setAttribute("checked", "");
            e.setAttribute("disabled", "");
        }
        assertEquals(both, state.stateBitsOf(input) & both);
        assertEquals(ElementState.CHECKED, state.stateBitsOf(b) & both, "部品でない要素は無効にならない（BX-388）");

        // アリーナには対話状態を写さない（二重書き込みの撤去）。再スタイルの記録は台帳だけが持つ（BX-284）
        state.invalidateNode(b);
        assertTrue(state.changeLedger().pendingHas(b, ChangeKind.STYLE));
    }

    /**
     * 無効化は台帳に書くだけで、節（{@code StateFlags}）にも祖先にも印を付けない（BX-284）。祖先へ届くかは凍結した台帳の
     * {@code touches} が答え、「仕事があるか」は凍結の前の台帳が空かで答える。状態を作っただけでは仕事にならない。
     */
    @Test
    void invalidationWritesOnlyTheLedgerAndMarksNoNodes() {
        HtmlDocument d = doc("<div id='p'><span id='c'></span></div>");
        HtmlNode p = d.getElementById("p");
        HtmlNode c = d.getElementById("c");
        InteractionState state = new InteractionState();
        state.getOrCreate(p);
        assertFalse(state.changeLedger().hasPending(), "状態を作っただけでは仕事は無い");

        state.invalidateNode(c);
        assertTrue(state.changeLedger().hasPending());
        assertTrue(state.changeLedger().pendingHas(c, ChangeKind.STYLE));
        assertNull(state.get(c), "汚した節にも状態を作らない");
        assertFalse(state.changeLedger().pendingHas(p, ChangeKind.STYLE), "祖先は台帳に書かない");

        state.changeLedger().freeze();
        assertFalse(state.changeLedger().hasPending(), "凍結したら次のフレームの仕事は無い");
        assertTrue(LedgerProbe.touches(state.changeLedger(), c));
        assertTrue(LedgerProbe.touches(state.changeLedger(), p), "祖先へは凍結した台帳から辿って届く");
        state.changeLedger().freeze();
        assertFalse(LedgerProbe.touches(state.changeLedger(), p), "次の世代には持ち越さない");
    }

    /** {@code :checked}・{@code :disabled}・{@code :open}・{@code :indeterminate} は属性だけから決まる（対話の状態に写しを持たない。BX-386）。 */
    @Test
    void theAttributeStatesComeFromTheAttributesOnly() {
        HtmlDocument d = doc("<input id='i' checked disabled>");
        HtmlNode i = d.getElementById("i");
        InteractionState state = new InteractionState();
        int four = ElementState.CHECKED | ElementState.DISABLED | ElementState.OPEN | ElementState.INDETERMINATE;
        assertEquals(ElementState.CHECKED | ElementState.DISABLED, state.stateBitsOf(i) & four);
        i.removeAttribute("checked");
        i.setAttribute("open", "");
        i.setAttribute("indeterminate", "");
        assertEquals(ElementState.DISABLED | ElementState.OPEN | ElementState.INDETERMINATE, state.stateBitsOf(i) & four);
        assertNull(state.get(i), "状態は作らない");
    }

    @Test
    void focusBitsKeepFocusWithinSemantics() {
        HtmlDocument d = doc(PAGE);
        HtmlNode b = d.getElementById("bold");
        InteractionState state = new InteractionState();
        assertTrue(state.setFocusedNode(b, true));
        int bits = state.stateBitsOf(b);
        assertTrue((bits & ElementState.FOCUS) != 0);
        assertTrue((bits & ElementState.FOCUS_VISIBLE) != 0);
        assertTrue((bits & ElementState.FOCUS_WITHIN) != 0);
        assertTrue((state.stateBitsOf(b.parent()) & ElementState.FOCUS_WITHIN) != 0, "祖先は focus-within");
        assertEquals(0, state.stateBitsOf(b.parent()) & ElementState.FOCUS);
        assertTrue(state.setFocusedNode(null, false));
        assertEquals(0, state.stateBitsOf(b) & (ElementState.FOCUS | ElementState.FOCUS_VISIBLE | ElementState.FOCUS_WITHIN));
        assertEquals(0, state.stateBitsOf(b.parent()) & ElementState.FOCUS_WITHIN);
    }

    /** 状態は節が文書を離れるまで: 移した節（外してから入れる）も、番号を継いだ別の節も、前の状態を持たない（BX-386）。 */
    @Test
    void interactionStateDiesWhenTheNodeLeavesTheDocument() {
        HtmlDocument d = doc(PAGE);
        HtmlNode b = d.getElementById("bold");
        InteractionState state = new InteractionState();
        state.setHovered(b, true);
        d.querySelector("ul").appendChild(b);
        assertNull(state.get(b));

        HtmlElement temp = HtmlElement.create("em");
        d.querySelector("ul").appendChild(temp);
        state.setHovered(temp, true);
        int tempId = temp.nodeId();
        d.querySelector("ul").removeChild(temp);
        HtmlElement other = HtmlElement.create("em");
        d.querySelector("ul").appendChild(other);
        assertEquals(tempId, other.nodeId(), "番号は再利用される");
        assertNull(state.get(other), "再利用された番号に前の持ち主の状態は見えない");
        assertEquals(0, state.stateBitsOf(other) & ElementState.INTERACTIVE_MASK);
    }

    @Test
    void clearForgetsAllStates() {
        HtmlDocument d = doc(PAGE);
        InteractionState state = new InteractionState();
        for (HtmlNode n : all(d)) state.getOrCreate(n);
        assertFalse(state.changeLedger().hasPending());
        state.invalidateAll();
        assertTrue(state.changeLedger().hasPending());
        state.clear();
        assertNull(state.get(d.getElementById("a")));
    }
}
