package io.github.bulixengine.core.l3_layout.grid_layout;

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
 * grid の塊の使い回し（BX-354）: 箱の塊ごとの項目の要約（{@code GridRun}）・塊の配置（{@code GridPlaced}。自動配置のカーソルとはみ出しを鍵に
 * する）・列の寄与（{@code GridCols}）・行の帯（{@code GridBand}）を使い回しても、挿入・削除・並べ替え・{@code order}・明示の位置・またぐ項目・
 * dense・列の向きの自動配置・{@code auto-fit}・fr と % の行・高さの確定・{@code align-content}・ベースライン・{@code direction:rtl}・書字方向・
 * サブグリッド・流れの外の子の変更のたびに、一から組んだ断片とシーンと同じになる（{@code FrameOracle} と同じ独立の面）。
 */
class GridChunkReuseTest {
    private static final String[] GRID_STYLES = {"grid-template-columns:repeat(4,1fr)", "grid-template-columns:repeat(3,1fr)",
            "grid-template-columns:100px auto 1fr", "grid-template-columns:repeat(4,1fr);gap:3px 7px",
            "grid-template-columns:repeat(3,1fr);grid-auto-flow:dense", "grid-template-columns:repeat(4,1fr);grid-auto-flow:column;grid-template-rows:repeat(5,20px)",
            "grid-template-columns:repeat(auto-fit,minmax(80px,1fr))", "grid-template-columns:repeat(auto-fill,70px)",
            "grid-template-columns:repeat(4,1fr);grid-auto-rows:24px", "grid-template-columns:repeat(4,1fr);grid-auto-rows:1fr",
            "grid-template-columns:repeat(4,1fr);height:3000px", "grid-template-columns:repeat(4,1fr);height:2000px;align-content:space-between",
            "grid-template-columns:repeat(4,1fr);min-height:6000px", "grid-template-columns:repeat(4,1fr);align-items:baseline",
            "grid-template-columns:repeat(4,1fr);direction:rtl", "grid-template-columns:repeat(4,1fr);writing-mode:vertical-rl",
            "grid-template-columns:repeat(4,1fr);grid-template-rows:10% 50px", "grid-template-columns:repeat(4,minmax(0,1fr));justify-items:center",
            "grid-template-columns:fit-content(60px) repeat(3,1fr)", "grid-template-areas:'a b' 'c d';grid-template-columns:1fr 2fr",
            "grid-template-columns:[s] 1fr [m] 1fr [e];align-items:end", "grid-template-columns:repeat(4,1fr);align-content:center;height:8000px",
            "grid-template-columns:repeat(4,1fr);width:300px"};
    private static final String[] ITEM_STYLES = {"", "grid-column:span 2", "grid-row:span 2", "grid-column:2", "grid-row:3",
            "grid-column:1 / -1", "grid-area:b", "order:-1", "order:3", "display:none", "position:absolute;left:4px;top:5px",
            "position:relative;top:3px", "margin:auto", "justify-self:end", "align-self:baseline;font-size:20px", "width:180px",
            "height:40px", "min-width:150px", "grid-column:m / e", "grid-column:-3", "grid-row:span 3;grid-column:span 2",
            "display:grid;grid-template-columns:subgrid;grid-column:span 2", "display:grid;grid-template-rows:subgrid;grid-row:span 2",
            "writing-mode:vertical-lr", "height:50%", "padding-top:9px"};

    static String grid(int items) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:12px monospace} .it{border:1px solid #888;padding:1px}"
                + " .oof{position:absolute;left:2px;top:3px;width:5px;height:5px}</style></head><body>\n<div id=f style='display:grid'>\n");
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
                any.setTextContent("text " + step + (rnd.nextBoolean() ? " wider words here and more" : ""));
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
                String st = "display:grid;" + GRID_STYLES[rnd.nextInt(GRID_STYLES.length)];
                f.setAttribute("style", st);
                return "grid " + st;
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
    void randomMutationsOfALargeGridMatchARebuild() {
        String[] start = {"grid-template-columns:repeat(4,1fr)", "grid-template-columns:repeat(3,1fr);gap:2px",
                "grid-template-columns:100px auto 1fr", "grid-template-columns:repeat(4,1fr);grid-auto-flow:column;grid-template-rows:repeat(9,18px)"};
        for (int si = 0; si < start.length; si++) {
            long seed = 922 + si;
            SpikeView v = new SpikeView(grid(170).replace("style='display:grid'", "style='display:grid;" + start[si] + "'"), 800, 600);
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
            assertTrue(computes > 0, "塊を使い回した: " + hits + " / 組んだ: " + computes);
        }
    }

    /**
     * 大きさの変わらない 1 項目の文字の変更は、その項目の帯だけを組み直し、他の帯を同じ参照のまま置く。行の数が塊の項目の数で割り切れない
     * 容器は、前の塊で始まって変わった塊へまたがる行の帯も組み直すので高々 2 つ。
     */
    @Test
    void oneTextChangeRebuildsOnlyItsBand() {
        for (String st : new String[]{"grid-template-columns:repeat(4,1fr)", "grid-template-columns:repeat(3,1fr)",
                "grid-template-columns:repeat(4,1fr);align-items:baseline", "grid-template-columns:repeat(5,1fr);gap:4px"}) {
            SpikeView v = new SpikeView(grid(400).replace("style='display:grid'", "style='display:grid;" + st + "'")
                    .replace(".it{", ".it{height:16px;"), 800, 600);
            FlowChunk[] before = chunks(v.frame());
            assertTrue(before.length > 8, st + " 帯の数 " + before.length);
            ((HtmlElement) v.byId("i200")).setTextContent("changed");
            LayoutFragment f1 = v.frame();
            FlowChunk[] after = chunks(f1);
            assertEquals(before.length, after.length, st);
            int same = 0;
            for (int k = 0; k < after.length; k++) if (after[k] == before[k]) same++;
            assertTrue(same >= after.length - 2, st + " 変わった帯だけを組み直す: " + same + "/" + after.length);
            assertTrue(v.cacheStats().layoutComputes() < 12, st + " " + v.cacheStats());
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1), st);
        }
    }

    /** 1 項目の高さが変わると、後ろの帯は断片を保ったまま位置だけ動く。 */
    @Test
    void aTallerItemShiftsLaterBandsWithoutRebuildingThem() {
        SpikeView v = new SpikeView(grid(400).replace("style='display:grid'", "style='display:grid;grid-template-columns:repeat(4,1fr)'"), 800, 600);
        FlowChunk[] before = chunks(v.frame());
        ((HtmlElement) v.byId("i100")).setAttribute("style", "height:77px");
        LayoutFragment f1 = v.frame();
        FlowChunk[] after = chunks(f1);
        int same = 0;
        for (int k = 0; k < after.length; k++) if (after[k] == before[k]) same++;
        assertTrue(same >= after.length - 1, "後ろの帯を組み直さない: " + same + "/" + after.length);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1));
    }

    /** 全体に効く変更（列の寸法・列の揃え）は全ての帯を組み直し、行を全体で解く容器（高さの確定）は帯を 1 つにする。 */
    @Test
    void aGlobalChangeRebuildsEveryBand() {
        for (String[] c : new String[][]{{"grid-template-columns:repeat(4,1fr)", "grid-template-columns:repeat(4,1fr);justify-items:center"},
                {"grid-template-columns:repeat(4,1fr)", "grid-template-columns:repeat(4,1fr);width:500px"},
                {"grid-template-columns:repeat(4,1fr)", "grid-template-columns:1fr 3fr 1fr 1fr"}}) {
            SpikeView v = new SpikeView(grid(300).replace("style='display:grid'", "style='display:grid;" + c[0] + "'"), 800, 600);
            FlowChunk[] before = chunks(v.frame());
            ((HtmlElement) v.byId("f")).setAttribute("style", "display:grid;" + c[1]);
            LayoutFragment f1 = v.frame();
            FlowChunk[] after = chunks(f1);
            for (FlowChunk a : after) for (FlowChunk b : before) assertTrue(a != b, c[1]);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1), c[1]);
        }
        SpikeView v = new SpikeView(grid(300).replace("style='display:grid'", "style='display:grid;grid-template-columns:repeat(4,1fr);height:4000px'"), 800, 600);
        assertEquals(1, chunks(v.frame()).length, "高さの確定した容器は行を全体で解く");
    }

    @Test
    void sceneOfAnUnchangedBandIsReused() {
        SpikeView v = new SpikeView(grid(300).replace("style='display:grid'", "style='display:grid;grid-template-columns:repeat(4,1fr)'"), 800, 600);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        ((HtmlElement) v.byId("i3")).setTextContent("changed");
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.reusedChunks() > 0, "変わらない帯のシーンを使い回す");
        assertTrue(emitter.builtLayers() < 120, "組んだ層 " + emitter.builtLayers());
    }

    /**
     * 共有する軸の外へ出た項目を寄せた後のサブグリッドの列の寄与（WPT {@code subgrid/repeat-auto-fill-005}: 内在サイズを測る間は共有する
     * 列が 0 本で、項目を寄せた先が置いた時の最大の線より後ろになる）。塊の寄与を畳む表は寄せた後の線で大きさを決める。
     */
    @Test
    void aSubgridItemClampedIntoNoTracksStillLaysOut() {
        String[] lists = {"[] [] repeat(auto-fill,[]) [] [x]", "[x] [x] repeat(auto-fill,[x]) [] [x] []", "[] [] repeat(1,[]) [] [] [] [x]",
                "repeat(2,[x]) repeat(auto-fill,[x]) [] []", "repeat(4,[]) repeat(auto-fill,[x]) [x]", "repeat(auto-fill,[x]) [] [] [] [] [x]",
                "[] repeat(auto-fill,[x]) [] [] [] [x]", "repeat(5,[]) repeat(auto-fill,[]) [x]"};
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:10px/1 monospace} .grid{display:inline-grid;"
                + "grid-auto-columns:20px} .sub{display:grid;grid-column:2 / span 4} item{min-width:0;min-height:10px;grid-column:x -2 / x -1}"
                + "</style></head><body>");
        for (String l : lists) sb.append("<div class=grid><div class=sub style='grid-template-columns:subgrid ").append(l).append("'><item></item></div></div>");
        SpikeView v = new SpikeView(sb.append("</body></html>").toString(), 800, 600);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()));
    }

    static FlowChunk[] chunks(LayoutFragment root) {
        LayoutFragment f = find(root);
        if (f == null) throw new AssertionError("grid が無い");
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
