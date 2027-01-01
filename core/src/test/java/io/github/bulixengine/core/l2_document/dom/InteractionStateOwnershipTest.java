package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.node_tree.LedgerProbe;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeIds;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/**
 * BX-139 ③: {@link InteractionState} が {@link HtmlNode} に持ち主欄や状態欄を書かず、
 * 同一文書・同一ノードを複数ビューで共有しても状態所有権が衝突しないことを検証する。
 */
class InteractionStateOwnershipTest {

    @Test
    void twoViewsSharingSameDocumentKeepIndependentPseudoStatesAndComputedStyles() {
        String html = "<html><head><style>.btn{color:#111}.btn:hover{color:#e11}.btn:active{color:#11e}</style></head>"
                + "<body><button id='b1' class='btn'>one</button><button id='b2' class='btn'>two</button></body></html>";
        Document doc = DocumentLoader.parseDocument(html, "", 400, 200);
        HtmlNode b1 = doc.root.getElementById("b1");
        HtmlNode b2 = doc.root.getElementById("b2");

        InteractionState viewA = new InteractionState();
        InteractionState viewB = new InteractionState();

        TestBoxes.Box rootA = TestBoxes.root(FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, viewA).scene());
        TestBoxes.Box rootB = TestBoxes.root(FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, viewB).scene());

        viewA.setHoveredNode(b1);
        viewB.setActiveNode(b2);
        FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, viewA).scene();
        FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, viewB).scene();

        assertTrue(flag(viewA, b1, StateFlags::isHovered));
        assertFalse(flag(viewA, b1, StateFlags::isActive));
        assertFalse(flag(viewB, b1, StateFlags::isHovered));
        assertFalse(flag(viewB, b1, StateFlags::isActive));

        assertFalse(flag(viewA, b2, StateFlags::isActive));
        assertTrue(flag(viewB, b2, StateFlags::isActive));
        assertNotEquals(viewA.computedStyleOf(b1).get("color"), viewB.computedStyleOf(b1).get("color"));
        assertNotEquals(viewA.computedStyleOf(b2).get("color"), viewB.computedStyleOf(b2).get("color"));
    }

    @Test
    void virtualNodesKeepIndependentStatesAcrossViewsWithoutArenaAllocation() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id='host'></div>");
        NodeIds arena = doc.nodeIds();
        int liveBefore = arena.liveCount();
        HtmlNode virtual = HtmlElement.create("span");
        NodeBuild.linkParent(virtual, doc.getElementById("host"));
        assertEquals(-1, virtual.indexInParent(), "親の並びに載らない仮想の節");

        InteractionState viewA = new InteractionState();
        InteractionState viewB = new InteractionState();
        viewA.setHovered(virtual, true);
        viewB.setActive(virtual, true);

        assertTrue(viewA.get(virtual).isHovered());
        assertFalse(viewA.get(virtual).isActive());
        assertFalse(viewB.get(virtual).isHovered());
        assertTrue(viewB.get(virtual).isActive());
        assertEquals(liveBefore, arena.liveCount());

        viewA.clear();
        assertNull(viewA.get(virtual));
        assertTrue(viewB.get(virtual).isActive());
    }

    /** 文書から外した節は、どのビューの状態も失う（同じ文書の中で移すのも、外してから入れる。BX-386）。番号を継いだ別の節にも現れない。 */
    @Test
    void aNodeLosesTheStateOfEveryViewWhenItLeavesTheDocument() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id='a'><span id='s'><b id='in'>hi</b></span></div><ul id='u'></ul>");
        HtmlNode s = doc.getElementById("s"), in = doc.getElementById("in"), u = doc.getElementById("u");
        InteractionState viewA = new InteractionState();
        InteractionState viewB = new InteractionState();

        viewA.setHovered(s, true);
        viewB.setFocused(in, true, true);
        u.appendChild(s);
        assertNull(viewA.get(s));
        assertNull(viewB.get(in), "中の節も");

        HtmlElement dyn = HtmlElement.create("li");
        u.appendChild(dyn);
        viewA.setHovered(dyn, true);
        viewB.setActive(dyn, true);
        int dynId = dyn.nodeId();
        u.removeChild(dyn);
        assertNull(viewA.get(dyn));
        assertNull(viewB.get(dyn));
        HtmlElement recycled = HtmlElement.create("li");
        u.appendChild(recycled);
        assertEquals(dynId, recycled.nodeId());
        assertNull(viewA.get(recycled));
        assertNull(viewB.get(recycled));
        assertEquals(0, viewA.stateBitsOf(recycled) & ElementState.INTERACTIVE_MASK);
        assertEquals(0, viewB.stateBitsOf(recycled) & ElementState.INTERACTIVE_MASK);
    }

    @Test
    void concurrentReadsAndWritesOnSharedDocumentDoNotCollide() throws Exception {
        StringBuilder sb = new StringBuilder("<div>");
        for (int i = 0; i < 64; i++) sb.append("<span id='n").append(i).append("'>x</span>");
        sb.append("</div>");
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument(sb.toString());
        List<HtmlNode> nodes = new ArrayList<>(64);
        for (int i = 0; i < 64; i++) nodes.add(doc.getElementById("n" + i));

        InteractionState viewA = new InteractionState();
        InteractionState viewB = new InteractionState();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < 4; t++) {
                final int thread = t;
                futures.add(pool.submit(() -> {
                    start.await();
                    InteractionState st = (thread % 2 == 0) ? viewA : viewB;
                    for (int round = 0; round < 20; round++) {
                        for (int i = 0; i < nodes.size(); i++) {
                            HtmlNode n = nodes.get(i);
                            var flags = st.getOrCreate(n);
                            assertNotNull(flags);
                            assertSame(flags, st.get(n));
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) f.get();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void virtualNodeDescendantsKeepPerViewSlotsWithoutEvictingDocumentNumbers() {
        HtmlDocument doc = (HtmlDocument) HtmlParser.parseDocument("<div id='host'></div>");
        HtmlNode host = doc.getElementById("host");
        NodeIds arena = doc.nodeIds();
        int liveBefore = arena.liveCount();

        InteractionState viewA = new InteractionState();
        InteractionState viewB = new InteractionState();
        viewA.setHovered(host, true);
        var hostFlagsA = viewA.get(host);

        List<HtmlNode> texts = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            HtmlNode pseudo = HtmlElement.create("span");
            NodeBuild.markPseudo(pseudo);
            NodeBuild.linkParent(pseudo, host);
            HtmlNode txt = new HtmlText("");
            NodeBuild.appendChild(pseudo, txt);
            assertEquals(-1, txt.parent().indexInParent(), "仮想の節の子");

            viewA.setHovered(txt, true);
            viewB.setActive(txt, true);
            assertFalse(txt.hasNodeId());
            texts.add(txt);
        }

        assertEquals(liveBefore, arena.liveCount());
        assertSame(hostFlagsA, viewA.get(host), "多数（>=MAX_TABS）の仮想節子孫で文書 Tab が追い出されない");
        for (HtmlNode txt : texts) {
            assertTrue(viewA.get(txt).isHovered());
            assertFalse(viewA.get(txt).isActive());
            assertTrue(viewB.get(txt).isActive());
            assertFalse(viewB.get(txt).isHovered());
        }
        // 再スタイルの記録はビューの台帳だけにあり、節の状態には印が残らない（BX-284）
        viewA.changeLedger().freeze();
        viewB.changeLedger().freeze();
        assertFalse(viewA.changeLedger().hasPending());
        viewA.invalidateAll();
        assertTrue(viewA.changeLedger().hasPending());
        assertFalse(viewB.changeLedger().hasPending(), "別のビューの台帳には書かない");
        viewA.changeLedger().freeze();
        for (HtmlNode txt : texts) assertTrue(LedgerProbe.touches(viewA.changeLedger(), txt), "全体の再スタイルは仮想の節にも及ぶ");
    }

    @Test
    void htmlNodeNoLongerDeclaresInteractionOwnerOrFlagsFields() {
        for (Field f : HtmlNode.class.getDeclaredFields()) {
            assertNotEquals("interactionOwner", f.getName());
            assertNotEquals("interactionFlags", f.getName());
        }
    }

    /** 状態の印（状態を持たない節は印なし。経路を 1 本にした BX-188 以降、組み立ては触れていない節の状態を作らない）。 */
    private static boolean flag(InteractionState view, HtmlNode node, java.util.function.Predicate<StateFlags> bit) {
        StateFlags f = view.get(node);
        return f != null && bit.test(f);
    }
}
