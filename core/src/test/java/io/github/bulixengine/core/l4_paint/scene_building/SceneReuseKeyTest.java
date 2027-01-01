package io.github.bulixengine.core.l4_paint.scene_building;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l4_paint.box_painting.LayerOps;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 層を使い回す鍵は {@code (断片 ==, 最新の箱 ==)} だけ（BX-204。計画書 §1.6 決定 U・§2.3 L4a）。親の文脈で決まる値が、鍵の当たった層で
 * 古いまま残らないこと:
 *
 * <ul>
 *   <li>描画される {@code <legend>} は親（fieldset）の値で、前に別の legend が入って流れの中の legend に替わっても正しい。</li>
 *   <li>親の {@code display} が block・flex・grid・table の間で替わると、子の重なりの種類（浮動・原子・重なりの文脈）・原点の印・
 *       伝える描画層が親の文脈に合う（子を引く表は親の {@code display} が同じときだけ使う）。</li>
 * </ul>
 * どちらも、増分で作ったシーンの全ての層の値と組み立てた表示項目が、同じ断片から作り直したシーンと一致することで確かめる。
 */
class SceneReuseKeyTest {
    private static final int W = 640, H = 480;

    @Test
    void renderedLegendIsAParentValue() {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0} fieldset{border:3px solid #333;width:300px;margin:8px}"
                + " legend{background:#ff0}</style></head><body><fieldset id=fs><legend id=l1>First</legend><p id=p>body text</p>"
                + "<legend id=l2>Second</legend></fieldset></body></html>", W, H);
        Run run = new Run(v);
        run.check("初め");
        assertTrue(run.legendKey().endsWith("l1"), "描画される legend は最初の legend: " + run.legendKey());

        HtmlElement l0 = HtmlElement.create("legend");
        l0.updateTextContent("Zero");
        v.byId("fs").insertBefore(l0, v.byId("l1"));
        run.check("前に legend を入れた");
        assertTrue(!run.legendKey().endsWith("l1"), "前に入れた legend が描画される legend になる: " + run.legendKey());

        v.byId("fs").removeChild(l0);
        run.check("入れた legend を消した");
        v.byId("l1").setAttribute("style", "position:absolute;left:0;top:0");
        run.check("最初の legend を絶対配置にした");
        assertTrue(!run.legendKey().endsWith("l1"), "絶対配置の legend は描画される legend でない: " + run.legendKey());
        v.byId("l1").setAttribute("style", "");
        run.check("絶対配置を外した");
    }

    @Test
    void childContextFollowsTheParentDisplay() {
        String kids = "<div id=fl style='float:left;width:40px;height:20px;background:#f00'>f</div>"
                + "<div id=z style='z-index:3;width:50px;height:20px;background:#0f0'>z</div>"
                + "<span id=ib style='display:inline-block;width:30px;height:10px;background:#00f'>ib</span>"
                + "<div id=ab style='position:absolute;left:5px;top:5px;width:10px;height:10px;background:#000'></div>"
                + "<div id=op style='opacity:.5;width:20px;height:20px;background:#0ff'></div>text";
        SpikeView v = new SpikeView("<html><head><style>body{margin:0}</style></head><body><div id=c style='position:relative'>" + kids
                + "</div></body></html>", W, H);
        Run run = new Run(v);
        run.check("block");
        for (String d : new String[]{"flex", "grid", "table", "inline-block", "flex", "block", "grid", "block"}) {
            v.byId("c").setAttribute("style", "position:relative;display:" + d);
            run.check("display:" + d);
        }
    }

    @Test
    void untouchedLayersAreReusedByTheKeyAlone() {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0} .x{width:50px;height:12px;background:#09f;float:left}"
                + "</style></head><body><div id=c style='display:flex'><div id=a class=x>a</div><div id=b class=x>b</div></div>"
                + "</body></html>", W, H);
        Run run = new Run(v);
        SceneLayer a0 = find(run.scene.root, "a");
        assertNotNull(a0);
        v.byId("b").setAttribute("style", "background:#f00");
        run.check("隣の背景");
        assertSame(a0, find(run.scene.root, "a"), "flex の子（浮動の指定は効かない）は鍵が当たれば前回の層");
    }

    @Test
    void blockTextLayersAreReusedByTheKeyAloneWhenTheyMove() {
        // BX-173B: flex・grid の子の文字（ブロックの文字の層）は断片を層自身の座標で持つ。前の兄弟が伸びて位置だけ変わっても、
        // 鍵が当たれば前回の命令を使う（以前は断片の座標が層の位置を含むので、毎回作り直した）。描く項目は作り直したシーンと同じ
        SpikeView v = new SpikeView("<html><head><style>body{margin:0} .x{width:40px;height:12px;background:#09f}"
                + "</style></head><body><div id=c style='display:flex;flex-direction:column'><div id=a class=x>a</div>"
                + "flex text item<div id=b class=x>b</div></div>"
                + "<div style='display:grid;grid-template-columns:60px 1fr'><div id=g class=x>g</div>grid text</div></body></html>", W, H);
        Run run = new Run(v);
        run.check("初め");
        List<SceneLayer> texts = new ArrayList<>();
        collectBlockTexts(run.scene.root, texts);
        assertEquals(2, texts.size(), "前提: flex と grid の子の文字の層");

        v.byId("a").setAttribute("style", "height:30px");
        v.byId("g").setAttribute("style", "height:40px"); // grid の行が伸びるので文字の断片も作り直す（作り直したシーンと同じかだけ見る）
        run.check("前の兄弟を伸ばした");
        List<SceneLayer> moved = new ArrayList<>();
        collectBlockTexts(run.scene.root, moved);
        assertTrue(moved.get(0).y > texts.get(0).y, "前提: flex の文字が下へずれた");
        assertSame(texts.get(0).ops(), moved.get(0).ops(), "flex の子の文字の層は位置だけ替えた前回の層");
    }

    private static void collectBlockTexts(SceneLayer l, List<SceneLayer> out) {
        if (l.runsFromSelf()) out.add(l);
        for (SceneChunk c : l.children.chunks) for (SceneLayer k : c.layers) collectBlockTexts(k, out);
    }

    @Test
    void anonymousTableBoxesAreReusedByTheKeyAloneAndKeepUniqueIds() {
        // BX-173B: 表の匿名の箱の ID は包んだ子から決まる箱の値。前に匿名の箱が増えても、後ろの匿名の箱の層は鍵だけで使い回す
        // （以前は走査の順の通し番号で、番号がずれると作り直した）
        // ブロックの流れの中のセルの並びは、匿名の表（の中の匿名の行）で包まれる。前の匿名の表は高さ 0（空のセル）なので、消しても
        // 後ろの断片は同じで、変わるのは前の匿名の箱の数だけ
        SpikeView v = new SpikeView("<html><head><style>body{margin:0} .c{display:table-cell;padding:2px;background:#eef}"
                + "</style></head><body><div id=t><div id=c1 style='display:table-cell'></div><div id=b1>block</div>"
                + "<div id=c2 class=c>two</div><div id=b2>block</div><div id=c3 class=c>three</div></div></body></html>", W, H);
        Run run = new Run(v);
        run.check("初め");
        assertUniqueAnonymousIds(run.scene.root);
        SceneLayer c2Table = anonymousWrapping(run.scene.root, "c2");
        assertNotNull(c2Table, "c2 は匿名の表に包まれる");
        assertNotNull(anonymousWrapping(run.scene.root, "c1"), "前提: 空のセルも匿名の表に包まれる");

        v.byId("c1").setAttribute("style", "display:none");
        run.check("前の匿名の表を消した");
        assertUniqueAnonymousIds(run.scene.root);
        assertSame(c2Table.children, anonymousWrapping(run.scene.root, "c2").children,
                "前の匿名の箱が減っても c2 を包む匿名の表の層は前回の層");

        // 戻すとレイアウトが流れの断片を作り直す（層も作り直す）。ID は作り直したシーンと同じで重ならない
        v.byId("c1").setAttribute("style", "display:table-cell");
        run.check("前の匿名の表を戻した");
        assertUniqueAnonymousIds(run.scene.root);
    }

    private static void assertUniqueAnonymousIds(SceneLayer root) {
        List<String> ids = new ArrayList<>();
        collectAnonymousIds(root, ids);
        assertTrue(ids.size() >= 3, "匿名の箱がある: " + ids);
        assertEquals(ids.size(), new java.util.HashSet<>(ids).size(), "匿名の箱の ID は重ならない: " + ids);
    }

    private static void collectAnonymousIds(SceneLayer l, List<String> out) {
        if (l.source().box != null && l.source().box.anonymousTableBox()) out.add(l.key());
        for (SceneChunk c : l.children.chunks) for (SceneLayer k : c.layers) collectAnonymousIds(k, out);
    }

    /** 最初の子が節 {@code id} の匿名の箱の層のうち、いちばん外のもの。 */
    private static SceneLayer anonymousWrapping(SceneLayer l, String id) {
        if (l.source().box != null && l.source().box.anonymousTableBox()) {
            io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode first = l.source().box;
            while (first.anonymousTableBox() && first.children.size() > 0) first = first.children.get(0);
            if (id.equals(first.node.getId())) return l;
        }
        for (SceneChunk c : l.children.chunks) {
            for (SceneLayer k : c.layers) {
                SceneLayer hit = anonymousWrapping(k, id);
                if (hit != null) return hit;
            }
        }
        return null;
    }

    /** 増分の構築と、毎回同じ断片から作り直したシーンを比べる。 */
    private static final class Run {
        final SpikeView v;
        final SceneEmitter emitter;
        final PropertyTrees dyn = PropertyTrees.of(null, W, H);
        DisplayScene scene;

        Run(SpikeView v) {
            this.v = v;
            this.emitter = new SceneEmitter(v.layout.session());
            emitter.opsSource(new LayerOps(W, H, v.doc.sheet.keyframes));
            this.scene = emitter.emit(v.frame(), v.boxRoot(), W, H, null);
        }

        void check(String what) {
            scene = emitter.emit(v.frame(), v.boxRoot(), W, H, null);
            SceneEmitter freshEmitter = new SceneEmitter(v.layout.session());
            freshEmitter.opsSource(new LayerOps(W, H, v.doc.sheet.keyframes));
            DisplayScene fresh = freshEmitter.emit(v.layout.root(), v.boxRoot(), W, H, null);
            List<String> want = new ArrayList<>(), got = new ArrayList<>();
            walk(fresh.root, 0, want::add);
            walk(scene.root, 0, got::add);
            for (int i = 0; i < Math.min(want.size(), got.size()); i++) {
                assertEquals(want.get(i), got.get(i), what + ": 層 #" + i + " の値が作り直したシーンと違う");
            }
            assertEquals(want.size(), got.size(), what + ": 層の数");
            List<TestItem> wi = TestItems.of(fresh, dyn, v.doc.sheet.keyframes);
            List<TestItem> gi = TestItems.of(scene, dyn, v.doc.sheet.keyframes);
            for (int i = 0; i < Math.min(wi.size(), gi.size()); i++) {
                assertEquals(wi.get(i), gi.get(i), what + ": 項目 #" + i);
            }
            assertEquals(wi.size(), gi.size(), what + ": 項目の数");
        }

        String legendKey() {
            SceneLayer fs = find(scene.root, "fs");
            assertNotNull(fs);
            return fs.children.legend != null ? fs.children.legend.node.key() : "";
        }
    }

    /** 層の値のうち親の文脈で決まりうるもの（重なりの種類・印・伝える描画層・効果・legend）と位置・寸法。 */
    private static void walk(SceneLayer l, int depth, Consumer<String> out) {
        out.accept("  ".repeat(depth) + (l.node() != null ? l.node().key() : "?") + " kind=" + l.stackingKind() + " z=" + l.zIndex()
                + " flags=" + Integer.toHexString(l.flags) + " layers=" + Integer.toHexString(l.propagatedLayers())
                + " fx=" + (l.effects() != null) + " clip=" + (l.clip() != null) + " @" + l.x + "," + l.y + " " + l.w + "x" + l.h
                + " legend=" + (l.children.legend != null ? l.children.legend.node.key() : "-") + " ops=" + l.ops().count());
        for (SceneChunk c : l.children.chunks) for (SceneLayer k : c.layers) walk(k, depth + 1, out);
    }

    private static SceneLayer find(SceneLayer l, String id) {
        if (l.node() != null && id.equals(l.node().getId())) return l;
        for (SceneChunk c : l.children.chunks) {
            for (SceneLayer k : c.layers) {
                SceneLayer hit = find(k, id);
                if (hit != null) return hit;
            }
        }
        return null;
    }
}
