package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitterIncrementalTest;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * flex の塊の使い回し（BX-354）: 箱の塊ごとの項目の要約（{@code FlexRun}）と区間（{@code FlexSegment}。折り返す flex は塊で始まる行、
 * 折り返さない flex は塊の項目）を、全体の結果（主軸の目標・行の交差の大きさ・寄せの間隔ほか）を鍵に使い回しても、挿入・削除・並べ替え・
 * {@code order}・折り返し・逆順・{@code wrap-reverse}・{@code direction:rtl}・ベースライン・自動の余白・伸び縮み・{@code align-content}・
 * 高さの上限のある縦の折り返し・書字方向・流れの外の子の変更のたびに、一から組んだ断片とシーンと同じになる（{@code FrameOracle} と同じ独立の面）。
 */
class FlexChunkReuseTest {
    private static final String[] FLEX_STYLES = {"", "flex-wrap:wrap", "flex-direction:column", "flex-direction:row-reverse",
            "flex-direction:column-reverse", "flex-wrap:wrap-reverse", "flex-wrap:wrap;direction:rtl", "flex-wrap:wrap;align-items:baseline",
            "align-items:baseline", "flex-wrap:wrap;align-content:space-between;height:3000px", "flex-wrap:wrap;align-content:center;height:2000px",
            "flex-direction:column;flex-wrap:wrap;max-height:900px", "flex-direction:column;height:4000px;justify-content:space-around",
            "justify-content:flex-end", "flex-wrap:wrap;gap:4px 7px", "flex-direction:column;gap:3px", "writing-mode:vertical-rl;flex-wrap:wrap",
            "flex-wrap:wrap;justify-content:space-evenly", "flex-direction:column;align-items:flex-end", "width:300px", "flex-wrap:wrap;width:300px"};
    private static final String[] ITEM_STYLES = {"", "flex-grow:1", "flex-shrink:0", "flex:1 1 0", "order:-1", "order:2", "margin-left:auto",
            "margin:auto", "width:180px", "height:30px", "align-self:center", "align-self:baseline;font-size:20px", "display:none",
            "visibility:collapse", "position:absolute;left:4px;top:5px", "flex-basis:40%", "min-width:120px", "max-width:20px",
            "position:relative;top:3px", "padding-top:9px", "align-self:stretch"};

    static String flex(int items) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:12px monospace} .it{border:1px solid #888;padding:1px}"
                + " .oof{position:absolute;left:2px;top:3px;width:5px;height:5px}</style></head><body>\n<div id=f style='display:flex'>\n");
        for (int i = 0; i < items; i++) {
            sb.append("  <div class=it id=i").append(i).append(">item ").append(i).append(i % 13 == 0 ? " with longer words" : "").append("</div>\n");
        }
        return sb.append("</div>\n<p id=after>after</p></body></html>").toString();
    }

    private static List<HtmlElement> items(SpikeView v) {
        List<HtmlElement> out = new ArrayList<>();
        for (HtmlNode c : v.byId("f").children()) if (c instanceof HtmlElement e) out.add(e);
        return out;
    }

    static String mutate(SpikeView v, Random rnd, int step) {
        HtmlElement f = (HtmlElement) v.byId("f");
        List<HtmlElement> its = items(v);
        HtmlElement any = its.isEmpty() ? null : its.get(rnd.nextInt(its.size()));
        switch (rnd.nextInt(10)) {
            case 0, 1 -> {
                if (any == null) return "skip";
                any.setTextContent("text " + step + (rnd.nextBoolean() ? " wider words here" : ""));
                return "text " + any.getAttribute("id");
            }
            case 2 -> {
                HtmlElement e = HtmlElement.create("div");
                e.setAttribute("class", "it");
                e.updateTextContent("new " + step);
                f.insertBefore(e, any);
                return "insert";
            }
            case 3 -> {
                if (any == null) return "skip";
                f.removeChild(any);
                return "remove";
            }
            case 4 -> {
                if (its.size() < 2) return "skip";
                f.insertBefore(any, its.get(rnd.nextInt(its.size())));
                return "move";
            }
            case 5 -> {
                String st = "display:flex;" + FLEX_STYLES[rnd.nextInt(FLEX_STYLES.length)];
                f.setAttribute("style", st);
                return "flex " + st;
            }
            case 6, 7 -> {
                if (any == null) return "skip";
                String st = ITEM_STYLES[rnd.nextInt(ITEM_STYLES.length)];
                any.setAttribute("style", st);
                return any.getAttribute("id") + " " + st;
            }
            case 8 -> {
                if (any == null) return "skip";
                HtmlElement d = HtmlElement.create("div");
                d.setAttribute("class", "oof");
                any.appendChild(d);
                return "oof in item";
            }
            default -> {
                HtmlElement d = HtmlElement.create("div");
                d.setAttribute("class", "oof");
                f.insertBefore(d, any);
                return "oof child";
            }
        }
    }

    @Test
    void randomMutationsOfALargeFlexMatchARebuild() {
        String[] start = {"", "flex-direction:column", "flex-wrap:wrap"};
        for (int si = 0; si < start.length; si++) {
            long seed = 822 + si;
            SpikeView v = new SpikeView(flex(170).replace("style='display:flex'", "style='display:flex;" + start[si] + "'"), 800, 600);
            SceneEmitter emitter = new SceneEmitter(v.layout.session());
            emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
            Random rnd = new Random(seed);
            int hits = 0, computes = 0;
            for (int step = 0; step < 120; step++) {
                String op = mutate(v, rnd, step);
                LayoutFragment fr = v.frame();
                hits += v.cacheStats().chunkHits();
                computes += v.cacheStats().chunkComputes();
                try {
                    assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(fr));
                    SceneEmitterIncrementalTest.assertSameDump(v, emitter.emit(fr, v.boxRoot(), v.vw, v.vh, null));
                } catch (AssertionError e) {
                    throw new AssertionError("seed " + seed + " step " + step + " (" + op + ")\n" + e.getMessage(), e);
                }
            }
            // order を持つ容器は鍵なしで組む（§2.3）ので、order を足した後は使い回さない。使い回しの量は下の決まった操作の試験で見る
            assertTrue(hits > 0 && computes > 0, "塊を使い回した: " + hits + " / 組んだ: " + computes);
        }
    }

    /**
     * 大きさの変わらない 1 項目の文字の変更は、その項目の塊（折り返す flex は行の区間）だけを組み直し、他の塊を同じ参照のまま置く。折り返す flex は
     * 前の塊で始まって変わった箱の塊へまたがる行の区間も組み直す（区間の鍵は触れた塊の要約を {@code ==} で持つ）ので、高々 2 つ。
     */
    @Test
    void oneTextChangeRebuildsOnlyItsChunk() {
        for (String st : new String[]{"flex-direction:column", "flex-wrap:wrap", "flex-direction:column;align-items:flex-start",
                "flex-wrap:wrap;align-items:baseline"}) {
            SpikeView v = new SpikeView(flex(400).replace("style='display:flex'", "style='display:flex;" + st + "'")
                    .replace(".it{", ".it{width:90px;height:16px;"), 800, 600);
            FlowChunk[] before = chunks(v.frame());
            assertTrue(before.length > 8, st + " 塊の数 " + before.length);
            ((HtmlElement) v.byId("i200")).setTextContent("changed");
            LayoutFragment f1 = v.frame();
            FlowChunk[] after = chunks(f1);
            assertEquals(before.length, after.length, st);
            int same = 0;
            for (int k = 0; k < after.length; k++) if (after[k] == before[k]) same++;
            assertTrue(same >= after.length - (st.contains("wrap") ? 2 : 1), st + " 変わった塊だけを組み直す: " + same + "/" + after.length);
            assertTrue(v.cacheStats().layoutComputes() < 12, st + " " + v.cacheStats());
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1), st);
        }
    }

    /** 縦の折り返さない flex で 1 項目の高さが変わると、後ろの塊は断片を保ったまま位置だけ動く。 */
    @Test
    void aTallerItemShiftsLaterChunksWithoutRebuildingThem() {
        SpikeView v = new SpikeView(flex(400).replace("style='display:flex'", "style='display:flex;flex-direction:column'"), 800, 600);
        FlowChunk[] before = chunks(v.frame());
        ((HtmlElement) v.byId("i100")).setAttribute("style", "height:77px");
        LayoutFragment f1 = v.frame();
        FlowChunk[] after = chunks(f1);
        int same = 0;
        for (int k = 0; k < after.length; k++) if (after[k] == before[k]) same++;
        assertEquals(after.length - 1, same);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1));
    }

    /** 全体に効く変更（容器の交差軸の寄せ・幅）は全ての塊を組み直す。 */
    @Test
    void aGlobalChangeRebuildsEveryChunk() {
        for (String[] c : new String[][]{{"flex-direction:column", "flex-direction:column;align-items:center"},
                {"flex-wrap:wrap", "flex-wrap:wrap;width:500px"}}) {
            SpikeView v = new SpikeView(flex(300).replace("style='display:flex'", "style='display:flex;" + c[0] + "'"), 800, 600);
            FlowChunk[] before = chunks(v.frame());
            ((HtmlElement) v.byId("f")).setAttribute("style", "display:flex;" + c[1]);
            LayoutFragment f1 = v.frame();
            FlowChunk[] after = chunks(f1);
            for (FlowChunk a : after) for (FlowChunk b : before) assertTrue(a != b, c[1]);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1), c[1]);
        }
    }

    @Test
    void sceneOfAnUnchangedChunkIsReused() {
        SpikeView v = new SpikeView(flex(300).replace("style='display:flex'", "style='display:flex;flex-direction:column'"), 800, 600);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        ((HtmlElement) v.byId("i3")).setTextContent("changed");
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.reusedChunks() > 0, "変わらない塊のシーンを使い回す");
        assertTrue(emitter.builtLayers() < 120, "組んだ層 " + emitter.builtLayers());
    }

    static FlowChunk[] chunks(LayoutFragment root) {
        LayoutFragment f = find(root);
        if (f == null) throw new AssertionError("flex が無い");
        return f.flow.chunks;
    }

    private static LayoutFragment find(LayoutFragment f) {
        if (f.box != null && "f".equals(f.box.node.getAttribute("id"))) return f;
        if (f.flow != null) {
            for (FlowChunk c : f.flow.chunks) {
                for (LayoutFragment x : c.frags) {
                    LayoutFragment r = find(x);
                    if (r != null) return r;
                }
            }
        }
        return null;
    }
}
