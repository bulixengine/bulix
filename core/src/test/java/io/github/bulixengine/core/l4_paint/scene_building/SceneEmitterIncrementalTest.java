package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import io.github.bulixengine.core.l3_layout.IncrementalOracleTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 描画シーンの増分構築（BX-196。{@link SceneEmitter}）: 前回の節とチャンクを使い回したシーンが、同じ断片から作り直したシーン・
 * ゼロから組み直した文書のシーンと同じで（描画だけの変化の最新のスタイルを含む）、変わっていない部分木は {@code (LayoutFragment ==,
 * BoxNode ==)}、チャンクは {@code FlowChunk ==} で前回のまま使い回されること。
 */
public class SceneEmitterIncrementalTest {

    @Test
    void hoverRebuildsOnlyTheSpine() {
        SpikeView v = new SpikeView(unwindowed(SpikeView.variedList(200)), 640, UNWINDOWED_H);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        DisplayScene s0 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        int total = count(s0.root);
        v.state.setHoveredNode(v.byId("item-50"));
        DisplayScene s1 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertNotSame(s0.root, s1.root);
        assertTrue(emitter.builtLayers() < 40, "作り直した節 " + emitter.builtLayers() + " / " + total);
        assertTrue(emitter.reusedLayers() > 0 || emitter.reusedChunks() > 0);
        SceneLayer li = find(s1.root, v.byId("item-50"));
        assertEquals(0xFFCC0000, li.source().style().inheritedPaint.color, "最新の木の色");
        assertSame(find(s0.root, v.byId("item-120")), find(s1.root, v.byId("item-120")), "触れていない項目は前回の節");
        assertSameDump(v, s1);
    }

    @Test
    void hoverKeepsTheOpsOfUntouchedLayers() {
        SpikeView v = new SpikeView(unwindowed(SpikeView.variedList(60)), 640, UNWINDOWED_H);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.opsSource(new io.github.bulixengine.core.l4_paint.box_painting.LayerOps(v.vw, v.vh, v.doc.sheet.keyframes));
        DisplayScene s0 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        SceneLayer untouched = find(s0.root, v.byId("item-40"));
        SceneLayer hovered = find(s0.root, v.byId("item-20"));
        assertTrue(!untouched.ops().isEmpty() && !hovered.ops().isEmpty(), "層は自分の描画命令を持つ（BX-190）");
        v.state.setHoveredNode(v.byId("item-20"));
        DisplayScene s1 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertSame(untouched.ops(), find(s1.root, v.byId("item-40")).ops(), "作り直さなかった層は命令をそのまま持つ（記憶は層の鍵だけ）");
        assertNotSame(hovered.ops(), find(s1.root, v.byId("item-20")).ops(), "作り直した層は命令も作り直す");
    }

    @Test
    void insertingAtTheTopReusesTheShiftedItemsAndChunks() {
        SpikeView v = new SpikeView(unwindowed(SpikeView.largeList(300)), 640, UNWINDOWED_H);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        DisplayScene s0 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        int total = count(s0.root);
        SceneLayer item200 = find(s0.root, v.byId("item-200"));
        HtmlElement e = HtmlElement.create("li");
        e.updateTextContent("new first row");
        v.byId("list").insertBefore(e, v.byId("item-1"));
        DisplayScene s1 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertSame(item200, find(s1.root, v.byId("item-200")), "下へずれただけの項目は前回の節（位置はチャンク・親が持つ）");
        assertTrue(emitter.reusedChunks() >= 8, "FlowChunk == で使い回したチャンク数 " + emitter.reusedChunks());
        assertTrue(emitter.builtLayers() < total / 10, "作り直した節 " + emitter.builtLayers() + " / " + total);
        assertSameDump(v, s1);
    }

    @Test
    void randomPaintAndLayoutMutationsMatchARebuild() {
        for (String kind : new String[]{"flex", "text", "tables", "writing"}) {
            String html = switch (kind) {
                case "text" -> SpikeView.inlineText(14).replace("</style>", " .pb::before{content:'[' attr(id) ']';color:#900}</style>");
                case "tables" -> "<html><head><style>td{border:1px solid #888;padding:2px} table{border-collapse:collapse}</style></head><body>"
                        + "<table id=t><tr id=r1><td id=c1>a</td><td id=c2>bb</td></tr><tr id=r2><td id=c3>ccc</td><td id=c4>d</td></tr></table>"
                        + "<div id=d1 style='display:table'><span id=s1 style='display:table-cell'>x</span><span id=s2>y</span></div>"
                        + "<p id=p1>tail <b id=b1>bold</b> text</p></body></html>";
                case "writing" -> SpikeView.nestedFlex(3, 3, true).replace("</style>", " .v{writing-mode:vertical-rl}</style>");
                default -> SpikeView.nestedFlex(4, 3, true);
            };
            SpikeView v = new SpikeView(html, 640, 480);
            SceneEmitter emitter = new SceneEmitter(v.layout.session());
            emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
            Random rnd = new Random(kind.hashCode() * 31L + 7);
            for (int step = 0; step < 60; step++) {
                List<HtmlNode> elems = new ArrayList<>();
                collect(v.doc.root, elems);
                HtmlElement target = (HtmlElement) elems.get(rnd.nextInt(elems.size()));
                String op;
                if (rnd.nextInt(3) > 0) {
                    op = PAINT[rnd.nextInt(PAINT.length)];
                    String old = target.getAttribute("style");
                    target.setAttribute("style", (old == null || old.isEmpty() ? "" : old + ";") + op);
                } else if (kind.equals("writing") && rnd.nextBoolean()) {
                    op = "class v";
                    target.setAttribute("class", rnd.nextBoolean() ? "v" : "");
                } else {
                    op = IncrementalOracleTest.mutate(v, rnd, step);
                }
                DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
                try {
                    assertSameDump(v, scene);
                } catch (AssertionError err) {
                    throw new AssertionError(kind + " step " + step + " (" + op + " on " + target.tag + ")\n" + err.getMessage(), err);
                }
            }
        }
    }

    /**
     * 長い流れ（300 行・約 10 チャンク）の挿入・削除・寸法・最後の子の余白の変化で、使い回したチャンクが持つ到達範囲（BX-228。
     * {@link SceneChunk#overflow}）と作り直すチャンクの分だけ引く前回の子の表から組んだシーンが、ゼロから組み直したシーンと同じ（到達範囲
     * {@code sc} を含む）。
     */
    @Test
    void longFlowMutationsKeepTheReusedChunkOverflow() {
        SpikeView v = new SpikeView(SpikeView.largeList(300).replace("height: 400px; overflow-y: auto;", "height: 400px; overflow: auto;"), 640, 480);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        Random rnd = new Random(20261128L);
        HtmlNode list = v.byId("list");
        int reused = 0;
        for (int step = 0; step < 40; step++) {
            List<HtmlNode> rows = new ArrayList<>();
            for (HtmlNode c : list.children()) if (c instanceof HtmlElement) rows.add(c);
            HtmlElement row = (HtmlElement) rows.get(rnd.nextInt(rows.size()));
            HtmlElement last = (HtmlElement) rows.get(rows.size() - 1);
            String op;
            switch (step % 5) {
                case 0 -> {
                    op = "insert before " + row.getId();
                    HtmlElement e = HtmlElement.create("li");
                    e.updateTextContent("inserted " + step);
                    list.insertBefore(e, row);
                }
                case 1 -> {
                    op = "remove " + row.getId();
                    list.removeChild(row);
                }
                case 2 -> {
                    op = "wide " + row.getId();
                    row.setAttribute("style", rnd.nextBoolean() ? "width:" + (700 + step) + "px" : "");
                }
                case 3 -> {
                    op = "last margin " + last.getId();
                    last.setAttribute("style", "margin-bottom:" + (10 * step) + "px");
                }
                default -> {
                    op = "append";
                    HtmlElement e = HtmlElement.create("li");
                    e.updateTextContent("appended " + step);
                    list.appendChild(e);
                }
            }
            DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
            reused += emitter.reusedChunks();
            try {
                assertSameDump(v, scene);
            } catch (AssertionError err) {
                throw new AssertionError("step " + step + " (" + op + ")\n" + err.getMessage(), err);
            }
        }
        assertTrue(reused > 100, "チャンクを使い回す経路を通る（" + reused + "）");
    }

    /**
     * 1 つの塊の流れ（flex。チャンクを使い回せず、32 個ずつのチャンクに分ける）の子を、前回の同じ位置の子から引く口（BX-237B。
     * {@code PrevLayers}。外れたときだけ表を作る）: 子の出し入れ・並べ替え（{@code order}）・1 つの子のレイアウトし直し・描画だけの変化の
     * あとのシーンが、作り直したシーン・ゼロから組んだシーンと同じで、描画だけの変化では触れていない子が前回の層のまま。
     */
    @Test
    void wideFlexMutationsMatchARebuild() {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0} #g{display:flex;flex-wrap:wrap;gap:3px}"
                + " .card{width:70px;padding:2px;border:1px solid #888} .card:hover{color:#c00}</style></head><body><div id=g>");
        for (int i = 1; i <= 140; i++) sb.append("<div class=card id=item-").append(i).append(">card ").append(i).append("</div>");
        SpikeView v = new SpikeView(sb.append("</div></body></html>").toString(), 640, 480);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        HtmlNode grid = v.byId("g");
        Random rnd = new Random(202611291L);
        int kept = 0;
        for (int step = 0; step < 36; step++) {
            List<HtmlNode> cards = new ArrayList<>();
            for (HtmlNode c : grid.children()) if (c instanceof HtmlElement) cards.add(c);
            HtmlElement card = (HtmlElement) cards.get(rnd.nextInt(cards.size()));
            HtmlElement other = (HtmlElement) cards.get(rnd.nextInt(cards.size()));
            String op;
            switch (step % 6) {
                case 0 -> {
                    op = "insert before " + card.getId();
                    HtmlElement e = HtmlElement.create("div");
                    e.setAttribute("class", "card");
                    e.updateTextContent("new " + step);
                    grid.insertBefore(e, card);
                }
                case 1 -> {
                    op = "remove " + card.getId();
                    grid.removeChild(card);
                }
                case 2 -> {
                    op = "order " + card.getId();
                    card.setAttribute("style", rnd.nextBoolean() ? "order:-1" : "order:" + rnd.nextInt(3));
                }
                case 3 -> {
                    op = "width " + card.getId();
                    card.setAttribute("style", "width:" + (40 + rnd.nextInt(120)) + "px");
                }
                case 4 -> {
                    op = "color " + card.getId();
                    card.setAttribute("style", "color:#" + Integer.toHexString(0x100000 + rnd.nextInt(0xEFFFFF)));
                }
                default -> {
                    op = "hover " + card.getId();
                    v.state.setHoveredNode(card);
                }
            }
            SceneLayer before = step % 6 >= 4 && other != card ? find(emitter.scene().root, other) : null;
            DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
            try {
                assertSameDump(v, scene);
            } catch (AssertionError err) {
                throw new AssertionError("step " + step + " (" + op + ")\n" + err.getMessage(), err);
            }
            if (before != null) {
                SceneLayer after = find(scene.root, other);
                if (after != null && after.source().frag == before.source().frag && after.source().box == before.source().box) { // 鍵 (断片 ==, 最新の箱 ==) が同じ子は使い回す
                    assertSame(before.ops(), after.ops(), "描画だけの変化: 触れていない子は前回の層（" + op + "）");
                    assertSame(before.children, after.children, "描画だけの変化: 触れていない子の部分木も前回のまま（" + op + "）");
                    kept++;
                }
            }
        }
        assertTrue(kept > 0, "描画だけの変化で前回の層を使い回す経路を通る");
    }

    /** {@code backdrop-filter} の有無はシーンをたどらず根の印で答え、使い回したチャンクの奥の層の変化も根まで届く（BX-228）。 */
    @Test
    void backdropFilterDeepInAReusedFlowReachesTheRoot() {
        SpikeView v = new SpikeView(unwindowed(SpikeView.largeList(300)), 640, UNWINDOWED_H);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        DisplayScene s0 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(!s0.root.backdropBelow());
        HtmlElement row = (HtmlElement) v.byId("item-200");
        row.setAttribute("style", "backdrop-filter: blur(2px)");
        DisplayScene with = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.reusedChunks() > 0, "他のチャンクは使い回す");
        assertSame(find(s0.root, v.byId("item-201")), find(with.root, v.byId("item-201")),
                "作り直すチャンクの隣の行は前回の層（前回の子の表は作り直すチャンクの分だけ引く）");
        assertTrue(with.root.backdropBelow(), "奥の行の backdrop-filter");
        ((HtmlElement) v.byId("item-1")).setAttribute("style", "color: red");
        DisplayScene stillWith = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(stillWith.root.backdropBelow(), "使い回したチャンクの奥の印も親へ伝わる");
        row.setAttribute("style", "");
        assertTrue(!emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null).root.backdropBelow(), "外したら消える");
    }

    /** 増分シーンから出した表示リスト = ゼロから組んだシーンの表示リスト。描画だけ・寸法・属性だけの変化を混ぜる。 */
    @Test
    void adapterOutputMatchesAFreshScene() {
        for (String kind : new String[]{"varied", "flex", "text"}) {
            String html = switch (kind) {
                case "varied" -> unwindowed(SpikeView.variedList(80)).replace("</style>", " .sc{height:60px;overflow:auto}</style>");
                case "text" -> SpikeView.inlineText(14).replace("</style>", " .pb::before{content:'[' attr(id) ']';color:#900}</style>");
                default -> SpikeView.nestedFlex(4, 3, true);
            };
            SpikeView v = new SpikeView(html, 640, 480);
            SceneEmitter emitter = new SceneEmitter(v.layout.session());
                PropertyTrees dyn = PropertyTrees.of(null, v.vw, v.vh);
            TestItems.of(emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null), dyn, v.doc.sheet.keyframes);
            Random rnd = new Random(kind.hashCode() * 17L + 3);
            for (int step = 0; step < 60; step++) {
                List<HtmlNode> elems = new ArrayList<>();
                collect(v.doc.root, elems);
                HtmlElement target = (HtmlElement) elems.get(rnd.nextInt(elems.size()));
                String op;
                int r = rnd.nextInt(5);
                if (r <= 1) {
                    op = PAINT[rnd.nextInt(PAINT.length)];
                    String old = target.getAttribute("style");
                    target.setAttribute("style", (old == null || old.isEmpty() ? "" : old + ";") + op);
                } else if (r == 2) {
                    op = "hover";
                    v.state.setHoveredNode(target);
                } else if (r == 3) {
                    op = "attr";
                    target.setAttribute(rnd.nextBoolean() ? "title" : "value", Integer.toString(rnd.nextInt(30)));
                } else {
                    op = IncrementalOracleTest.mutate(v, rnd, step);
                }
                DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
                List<TestItem> inc = TestItems.of(scene, dyn, v.doc.sheet.keyframes);
                DisplayScene freshScene = new SceneEmitter(v.layout.session())
                        .emit(v.layout.root(), v.boxRoot(), v.vw, v.vh, null);
                List<TestItem> fresh = TestItems.of(freshScene, dyn, v.doc.sheet.keyframes);
                for (int i = 0; i < Math.min(inc.size(), fresh.size()); i++) {
                    if (!inc.get(i).equals(fresh.get(i))) {
                        throw new AssertionError(kind + " step " + step + " (" + op + " on " + target.tag + ") #" + i
                                + "\n  新しく: " + fresh.get(i) + "\n  増分:   " + inc.get(i));
                    }
                }
                assertEquals(fresh.size(), inc.size(), kind + " step " + step + " (" + op + ") 項目の数");
            }
        }
    }

    @Test
    void hoverRebuildsOnlyTheHoveredBranch() {
        SpikeView v = new SpikeView(unwindowed(SpikeView.variedList(200)), 640, UNWINDOWED_H);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        int all = emitter.builtLayers();
        v.state.setHoveredNode(v.byId("item-50"));
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.builtLayers() < 15, "作り直した節 " + emitter.builtLayers() + " / " + all);
        assertTrue(emitter.reusedLayers() + emitter.reusedChunks() > 5,
                "使い回した節/チャンク " + emitter.reusedLayers() + " / " + emitter.reusedChunks());
    }

    private static final String CONTROLS_DOC = "<html><head><style>li:hover{color:#c00} .sc{height:60px;overflow:auto;border:1px solid #444}"
            + " td{border:1px solid #888}</style></head><body><table id=t><tr><td>a</td><td>b</td></tr><tr><td>c</td><td>d</td></tr></table>"
            + "<form id=f><input id=in value=abc><select id=sel><option>x</option><option>y</option></select><textarea id=ta>t</textarea>"
            + "<button id=btn>b</button></form><div class=sc id=sc>" + rows("div", "r", 30) + "</div><ul id=list>" + rows("li", "li", 40) + "</ul></body></html>";

    private static String rows(String tag, String id, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= n; i++) sb.append('<').append(tag).append(" id=").append(id).append(i).append(">row ").append(i).append("</").append(tag).append('>');
        return sb.toString();
    }

    /** 表・フォームの部品・スクロールコンテナもそのまま再利用され、表示リストがゼロからの組み立てと一致する。 */
    @Test
    void controlsTablesAndScrollContainersAreReused() {
        SpikeView v = new SpikeView(CONTROLS_DOC, 640, 480);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        ScrollState scroll = new ScrollState();
        PropertyTrees dyn = PropertyTrees.of(scroll.offsets(), v.vw, v.vh);
        DisplayScene first = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        int all = emitter.builtLayers();
        // 窓より長い文書はビューポートの中身の節も持つ（BX-356 ④）。ここで見るのは要素のスクロールコンテナ
        assertEquals(1, elementContents(TestItems.contents(first, dyn, v.doc.sheet.keyframes)), "中身を 1 つの節にまとめたスクロールコンテナ");
        v.state.setHoveredNode(v.byId("li20"));
        DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.builtLayers() < 10, "作り直した節 " + emitter.builtLayers() + " / " + all);
        DisplayScene freshScene = new SceneEmitter(v.layout.session()).emit(v.layout.root(), v.boxRoot(), v.vw, v.vh, null);
        assertEquals(TestItems.of(freshScene, dyn, v.doc.sheet.keyframes), TestItems.of(scene, dyn, v.doc.sheet.keyframes));
        assertEquals(1, elementContents(TestItems.contents(scene, dyn, v.doc.sheet.keyframes)), "使い回したスクロールコンテナの中身の節の記録");
    }

    /** 要素（文書の根の箱でない）のスクロールコンテナの中身の節の数。 */
    private static long elementContents(java.util.List<TestItems.ScrollContent> cs) {
        return cs.stream().filter(c -> c.node().parent() != null).count();
    }

    /** スクロールの位置は {@link PropertyTrees} で渡すので、{@link DisplayScene} 自体は一切作り直さない。 */
    @Test
    void scrollReusesEntireDisplaySceneWithoutRebuilding() {
        SpikeView v = new SpikeView(CONTROLS_DOC, 640, 480);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        ScrollState scroll = new ScrollState();
        DisplayScene initial = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        for (float y : new float[]{20f, 45f, 45f, 0f}) {
            scroll.setScroll(v.byId("sc"), 0f, y);
            PropertyTrees dyn = PropertyTrees.of(scroll.offsets(), v.vw, v.vh);
            List<TestItem> inc = TestItems.of(initial, dyn, v.doc.sheet.keyframes);
            DisplayScene freshScene = new SceneEmitter(v.layout.session())
                    .emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
            assertEquals(TestItems.of(freshScene, dyn, v.doc.sheet.keyframes), inc, "scrollY=" + y);
            assertEquals(TestItems.contents(freshScene, dyn, v.doc.sheet.keyframes), TestItems.contents(initial, dyn, v.doc.sheet.keyframes),
                    "scrollY=" + y + " の中身の節の記録");
        }
    }

    private static final String[] PAINT = {"color:#a00", "background:#0a0", "opacity:.4", "outline:2px solid red", "border-color:blue",
            "text-decoration:underline", "z-index:2", "box-shadow:1px 1px 2px #000", ""};

    public static void assertSameDump(SpikeView v, DisplayScene inc) {
        List<String> a = dump(inc.root, v.vw, v.vh);
        DisplayScene sameScene = new SceneEmitter(v.layout.session()).emit(v.layout.root(), v.boxRoot(), v.vw, v.vh, null);
        List<String> same = dump(sameScene.root, v.vw, v.vh);
        FragmentPipeline fresh = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK),
                FormattingEngines.session(FontResolver.FALLBACK));
        LayoutFragment f = fresh.frame(v.doc.root, null, v.vw, v.vh);
        DisplayScene scratchScene = new SceneEmitter(fresh.layout().session())
                .emit(f, fresh.boxRoot(), v.vw, v.vh, null);
        List<String> scratch = dump(scratchScene.root, v.vw, v.vh);
        firstDiff("同じ断片から作り直したシーン", same, a);
        firstDiff("ゼロから組み直した文書のシーン", scratch, a);
    }

    private static void firstDiff(String what, List<String> want, List<String> got) {
        for (int i = 0; i < Math.min(want.size(), got.size()); i++) {
            if (!want.get(i).equals(got.get(i))) {
                throw new AssertionError(what + " と違う #" + i + "\n  期待: " + want.get(i) + "\n  増分: " + got.get(i));
            }
        }
        assertEquals(want.size(), got.size(), what + " と節の数が違う");
    }

    private static List<String> dump(SceneLayer root, int vw, int vh) {
        List<String> out = new ArrayList<>();
        dump(TestBoxes.root(root, PropertyTrees.of(null, vw, vh)), 0, out);
        return out;
    }

    private static void dump(TestBoxes.Box b, int depth, List<String> out) {
        out.add("  ".repeat(depth) + b.key + " @" + f(b.x()) + "," + f(b.y()) + " " + f(b.w()) + "x" + f(b.h())
                + " b" + f(b.bT()) + "/" + f(b.bL()) + " p" + f(b.pT()) + "/" + f(b.pL()) + " sc" + f(b.scrollWidth()) + "x" + f(b.scrollHeight())
                + " t" + b.displayTraits() + " style=" + b.style().typed().hashCode() + " eq=" + b.style().typed().toCssMap());
        for (SceneRun r : b.runs()) {
            out.add("  ".repeat(depth + 1) + "| " + f(r.x()) + "," + f(r.y()) + " " + f(r.w()) + "x" + f(r.h()) + (r.text() == null ? "" : " " + r.text()));
        }
        for (TestBoxes.Box c : b.paintChildren()) dump(c, depth + 1, out);
    }

    private static String f(float v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }

    private static int count(SceneLayer n) {
        int c = 1;
        for (SceneChunk ch : n.children.chunks) {
            for (SceneLayer l : ch.layers) c += count(l);
        }
        return c;
    }

    /**
     * リストを入れる箱のスクロールを外した文書（全部の行を組む）。この試験は使い回しの鍵（断片・箱・{@code FlowChunk} の {@code ==}）を確かめるので、
     * スクロールの窓の外を組まない段（BX-271）とは分けて、窓の外の行も層を持つ形で見る（窓の振る舞いは {@code SceneWindowTest}）。ビューポートも
     * スクロールの箱なので（BX-356）、ビューは文書より高い {@link #UNWINDOWED_H} で開く。
     */
    private static final int UNWINDOWED_H = 40_000;

    private static String unwindowed(String html) {
        String out = html.replace("overflow-y: auto;", "");
        assertTrue(!out.equals(html), "前提: リストはスクロールコンテナの中");
        return out;
    }

    private static SceneLayer find(SceneLayer n, HtmlNode node) {
        if (n.node() == node) return n;
        for (SceneChunk ch : n.children.chunks) {
            for (SceneLayer l : ch.layers) {
                SceneLayer r = find(l, node);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static void collect(HtmlNode n, List<HtmlNode> out) {
        if (n instanceof HtmlElement && n.parent() != null && !"html".equals(n.tag) && !"head".equals(n.tag)) out.add(n);
        for (HtmlNode c : n.children()) {
            if (!"head".equals(c.tag) && !"style".equals(c.tag)) collect(c, out);
        }
    }
}
