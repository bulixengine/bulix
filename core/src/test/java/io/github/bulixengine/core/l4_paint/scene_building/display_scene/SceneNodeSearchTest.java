package io.github.bulixengine.core.l4_paint.scene_building.display_scene;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.IncrementalOracleTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l4_paint.box_painting.LayerOps;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.SceneAnimations;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 節から層を引く問い（BX-237B。{@code SceneNodeSearch}）: シーンは索引を持たず、根から番号の範囲（{@link SceneLayer#nodeLo}・
 * {@link SceneLayer#nodeHi}）が番号を含む部分木へ下りる。その答え（最初の層・全部の層・有無・根までの道・まとめて問う有無）と、層・チャンク・
 * 子の並びの範囲、補間を描き続ける時刻（{@link SceneLayer#motionMs}）が、シーンを全部たどって求めた答えと同じであること。増分で組んだ
 * シーン（前回の層・チャンクを使い回す）で、節の出し入れで番号が使い回され範囲が重なる場合も確かめる。
 */
class SceneNodeSearchTest {
    private static final String KEYFRAMES = "@keyframes spin{from{transform:rotate(0deg)}to{transform:rotate(90deg)}}"
            + " @keyframes fade{from{opacity:0}to{opacity:1}}";

    /** 配置・重なり・行に割れたインライン・ブロックを含むインライン・表の匿名の箱・生成内容・スクロールコンテナ・補間を混ぜた文書。 */
    private static String mixed() {
        StringBuilder sb = new StringBuilder("<html><head><style>" + KEYFRAMES
                + " body{margin:4px;width:360px} .sc{height:60px;overflow:auto} .t{transition:opacity 120ms}"
                + " .k{animation:fade 300ms 2} .inf{animation:spin 1s infinite} .p::before{content:'>'} .p::after{content:'<'}"
                + " .abs{position:absolute;left:5px;top:5px} .fix{position:fixed;right:0;top:0} .z{position:relative;z-index:2}"
                + "</style></head><body>");
        for (int i = 0; i < 12; i++) {
            sb.append("<div id=b").append(i).append(" class=\"").append(i % 3 == 0 ? "sc" : "").append(i % 4 == 1 ? " t" : "")
                    .append(i % 5 == 2 ? " z" : "").append("\">");
            sb.append("<p class=p id=p").append(i).append(">a long line of text <span id=s").append(i).append(" class=")
                    .append(i % 2 == 0 ? "t" : "k").append(">that wraps across several lines inside a narrow box</span> tail</p>");
            if (i % 4 == 0) sb.append("<div class=abs id=a").append(i).append(">abs</div>");
            if (i == 7) sb.append("<div class=fix id=fx>fixed</div>");
            if (i == 9) sb.append("<div class=inf id=spin>spin</div>");
            if (i % 3 == 1) sb.append("<div style=\"display:table\"><span id=c").append(i).append(" style=\"display:table-cell\">x</span><span>y</span></div>");
            if (i % 6 == 5) sb.append("<div style=\"display:contents\" id=dc").append(i).append("><b id=bb").append(i).append(">bold</b></div>");
            if (i % 4 == 3) sb.append("<span id=bi").append(i).append(" style=\"position:relative;border:1px solid red\">before<div>block in inline</div>after</span>");
            sb.append("</div>");
        }
        return sb.append("</body></html>").toString();
    }

    /** 1 つの塊の流れ（flex）を 32 個ずつのチャンクに分ける大きさのカードの格子（補間を宣言したカード）。 */
    private static String cardGrid(int n) {
        StringBuilder sb = new StringBuilder("<html><head><style>" + KEYFRAMES
                + " body{margin:0} #g{display:flex;flex-wrap:wrap;gap:4px} .card{width:90px;padding:2px;transition:transform 200ms;overflow:hidden}"
                + " .card:nth-child(7n){animation:fade 400ms}</style></head><body><div id=sc style=\"height:300px;overflow:auto\"><div id=g>");
        for (int i = 1; i <= n; i++) sb.append("<div class=card id=item-").append(i).append("><b>#").append(i).append("</b> card</div>");
        return sb.append("</div></div></body></html>").toString();
    }

    @Test
    void answersMatchAFullTraversalUnderMutations() {
        String[] docs = {mixed(), cardGrid(150), SpikeView.inlineText(10), SpikeView.nestedFlex(3, 3, true)};
        for (int d = 0; d < docs.length; d++) {
            SpikeView v = new SpikeView(docs[d], 480, 360);
            SceneEmitter emitter = new SceneEmitter(v.layout.session());
            emitter.opsSource(new LayerOps(v.vw, v.vh, v.doc.sheet.keyframes));
            Random rnd = new Random(20261129L + d);
            String op = "first";
            for (int step = 0; step < 45; step++) {
                DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
                try {
                    check(scene, rnd);
                } catch (AssertionError err) {
                    throw new AssertionError("doc " + d + " step " + step + " (" + op + ")\n" + err.getMessage(), err);
                }
                op = step % 3 == 2 ? moveOne(v, rnd, step) : IncrementalOracleTest.mutate(v, rnd, step);
            }
        }
    }

    /** 節を外して別の場所へ足し直す（番号が手放されて使い回され、文書の順と番号の順がずれる）。 */
    private static String moveOne(SpikeView v, Random rnd, int step) {
        List<HtmlNode> elems = new ArrayList<>();
        collect(v.doc.root, elems);
        HtmlNode a = elems.get(rnd.nextInt(elems.size())), b = elems.get(rnd.nextInt(elems.size()));
        if (a.parent() == null || "body".equals(a.tag) || b.parent() == null || isAncestor(a, b)) return "skip";
        a.parent().removeChild(a);
        HtmlElement fresh = HtmlElement.create("div");
        fresh.updateTextContent("moved " + step);
        b.parent().insertBefore(fresh, rnd.nextBoolean() ? b : null);
        return "remove " + a.tag + " + insert near " + b.tag;
    }

    private static boolean isAncestor(HtmlNode a, HtmlNode b) {
        for (HtmlNode n = b; n != null; n = n.parent()) if (n == a) return true;
        return false;
    }

    private static void collect(HtmlNode n, List<HtmlNode> out) {
        if (n instanceof HtmlElement && n.parent() != null && !"html".equals(n.tag) && !"head".equals(n.tag)) out.add(n);
        for (HtmlNode c : n.children()) {
            if (!"head".equals(c.tag) && !"style".equals(c.tag)) collect(c, out);
        }
    }

    // ---- 神託: シーンを全部たどる ----

    private static final class Full {
        final List<SceneLayer> order = new ArrayList<>();
        final Map<SceneLayer, SceneLayer> parent = new IdentityHashMap<>();
        final Map<SceneLayer, SceneChunk> in = new IdentityHashMap<>();
        int maxId;

        Full(SceneLayer root) {
            visit(root, null, null);
        }

        private void visit(SceneLayer l, SceneLayer p, SceneChunk c) {
            order.add(l);
            parent.put(l, p);
            in.put(l, c);
            maxId = Math.max(maxId, l.nodeId());
            for (SceneChunk k : l.children.chunks) for (SceneLayer x : k.layers) visit(x, l, k);
        }

        List<SceneLayer> layersOf(int id) {
            List<SceneLayer> out = new ArrayList<>();
            if (id > 0) for (SceneLayer l : order) if (l.nodeId() == id) out.add(l);
            return out;
        }
    }

    private static void check(DisplayScene scene, Random rnd) {
        Full full = new Full(scene.root);
        checkRanges(scene.root);
        for (int id = -1; id <= full.maxId + 2; id++) {
            List<SceneLayer> want = full.layersOf(id);
            assertSame(want.isEmpty() ? null : want.get(0), scene.layerByNodeId(id), "最初の層 #" + id);
            assertEquals(want, scene.layersByNodeId(id), "全部の層 #" + id);
            assertEquals(!want.isEmpty(), scene.contains(id), "有無 #" + id);
            for (boolean scrollOnly : new boolean[]{false, true}) {
                List<Object> got = new ArrayList<>();
                scene.forEachToRoot(id, scrollOnly, null, (l, c) -> { got.add(l); got.add(c); });
                List<Object> exp = new ArrayList<>();
                for (SceneLayer l : want) {
                    if (scrollOnly && !l.isScrollContainer()) continue;
                    for (SceneLayer a = l; a != null; a = full.parent.get(a)) { exp.add(a); exp.add(full.in.get(a)); }
                }
                assertEquals(exp, got, "根までの道 #" + id + (scrollOnly ? "（スクロールコンテナ）" : ""));
            }
        }
        // 道を共有する節: 印の表で祖先を 1 度だけ渡す
        Set<SceneLayer> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<SceneLayer> expSeen = Collections.newSetFromMap(new IdentityHashMap<>());
        int[] some = new int[Math.min(12, full.maxId + 1)];
        for (int i = 0; i < some.length; i++) some[i] = 1 + rnd.nextInt(Math.max(1, full.maxId));
        for (int id : some) {
            scene.forEachToRoot(id, false, seen, (l, c) -> assertTrue(expSeen.add(l), "同じ層を 2 度渡した"));
        }
        Set<SceneLayer> union = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int id : some) for (SceneLayer l : full.layersOf(id)) for (SceneLayer a = l; a != null; a = full.parent.get(a)) union.add(a);
        assertEquals(union, expSeen, "共有する道の層の和");
        // まとめて問う有無（無い番号・負の番号を混ぜる）
        TreeSet<Integer> ask = new TreeSet<>();
        for (int i = 0; i < 40; i++) ask.add(rnd.nextInt(full.maxId + 30) - 3);
        int[] ids = ask.stream().mapToInt(Integer::intValue).toArray();
        boolean[] got = new boolean[ids.length], exp = new boolean[ids.length];
        scene.markPresent(ids, ids.length, got);
        for (int i = 0; i < ids.length; i++) exp[i] = !full.layersOf(ids[i]).isEmpty();
        assertArrayEquals(exp, got, "まとめて問う有無");
        List<SceneLayer> nodeLayers = new ArrayList<>();
        for (SceneLayer l : full.order) if (l.nodeId() > 0) nodeLayers.add(l);
        assertEquals(nodeLayers, scene.nodeLayers(), "節の番号を持つ層の全部");
        assertEquals(untilByWalking(scene, 1000L), SceneAnimations.until(scene, 1000L), "補間を描き続ける時刻");
    }

    /** 層・チャンク・子の並びの番号の範囲が、部分木の番号の最小・最大（無ければ空）。 */
    private static int[] checkRanges(SceneLayer l) {
        int lo = l.nodeId() > 0 ? l.nodeId() : Integer.MAX_VALUE, hi = Math.max(0, l.nodeId());
        int clo = Integer.MAX_VALUE, chi = 0;
        for (SceneChunk c : l.children.chunks) {
            int klo = Integer.MAX_VALUE, khi = 0;
            for (SceneLayer k : c.layers) {
                int[] r = checkRanges(k);
                klo = Math.min(klo, r[0]);
                khi = Math.max(khi, r[1]);
            }
            assertEquals(klo + ".." + khi, c.nodeLo + ".." + c.nodeHi, "チャンクの範囲 " + l);
            clo = Math.min(clo, klo);
            chi = Math.max(chi, khi);
        }
        SceneChildren ch = l.children;
        assertEquals(clo + ".." + chi, ch.nodeLo() + ".." + ch.nodeHi(), "子の並びの範囲 " + l);
        lo = Math.min(lo, clo);
        hi = Math.max(hi, chi);
        assertEquals(lo + ".." + hi, l.nodeLo() + ".." + l.nodeHi(), "層の範囲 " + l);
        return new int[]{lo, hi};
    }

    /** BX-237B の前の {@code SceneAnimations.until}（補間を宣言した部分木の命令を全部読む）。 */
    private static double untilByWalking(DisplayScene scene, double nowMs) {
        return untilByWalking(scene.root, nowMs, nowMs, new DrawOps.Cursor());
    }

    private static double untilByWalking(SceneLayer layer, double nowMs, double until, DrawOps.Cursor c) {
        if (!layer.ops().isEmpty()) {
            for (c.reset(layer.ops()); c.nextEntry(); ) { // 箱の変形・不透明度の補間は錨の記録が持つ（BX-209A）
                AnimationSpec spec = c.animDef();
                if (spec != null && spec.durationMs() > 0 && !spec.frames().isEmpty()) {
                    if (spec.infinite()) return Double.POSITIVE_INFINITY;
                    until = Math.max(until, nowMs + spec.delayMs() + (long) Math.ceil(spec.durationMs() * spec.iterationCount()) + 50);
                }
                if (c.transitionDuration() > 0) until = Math.max(until, nowMs + c.transitionDuration() + 50);
            }
        }
        for (SceneChunk chunk : layer.children.chunks) {
            for (SceneLayer child : chunk.layers) {
                if (!child.declaresMotion()) continue;
                until = untilByWalking(child, nowMs, until, c);
                if (until == Double.POSITIVE_INFINITY) return until;
            }
        }
        return until;
    }

    /**
     * 神託が何かを確かめている（文書に補間・根でないスクロールコンテナ・分けたチャンクがある）。1 つの節が複数の層になるのは multicol の列ごとの
     * 断片で（G3。BX-185 で戻す）、今の文書には無い（問いは複数の層をたどり続ける形で答える）。
     */
    @Test
    void theDocumentsExerciseTheInterestingCases() {
        SpikeView v = new SpikeView(mixed(), 480, 360);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.opsSource(new LayerOps(v.vw, v.vh, v.doc.sheet.keyframes));
        DisplayScene scene = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        Full full = new Full(scene.root);
        boolean scroller = false;
        for (int id = 1; id <= full.maxId; id++) {
            for (SceneLayer l : full.layersOf(id)) scroller |= l.isScrollContainer() && full.parent.get(l) != null;
        }
        assertTrue(scroller, "根でないスクロールコンテナがある");
        assertEquals(Double.POSITIVE_INFINITY, SceneAnimations.until(scene, 1000L), "無限の補間");
        SpikeView g = new SpikeView(cardGrid(150), 480, 360);
        SceneEmitter ge = new SceneEmitter(g.layout.session());
        ge.opsSource(new LayerOps(g.vw, g.vh, g.doc.sheet.keyframes));
        DisplayScene gs = ge.emit(g.frame(), g.boxRoot(), g.vw, g.vh, null);
        SceneLayer grid = gs.layerByNodeId(g.byId("g").nodeId());
        assertTrue(grid.children.chunks.length >= 4, "1 つの塊の流れを分けたチャンク " + grid.children.chunks.length);
        assertEquals(1000L + 400 + 50, SceneAnimations.until(gs, 1000L), "有限の補間の最大（キーフレーム 400 ms）");
    }
}
