package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitterIncrementalTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表の行の帯の使い回し（BX-354）: 箱の塊ごとの帯（{@link TableBand}・{@link TableBandLayout}）を、全体の結果（列の線・間隔・余った高さ・
 * 使う枠線ほか）を鍵に使い回しても、挿入・削除・並べ替え・{@code rowspan}・{@code colspan}・{@code border-collapse}・幅・高さ・書字方向・
 * 潰した行・見出しと脚注・流れの外の子孫の変更のたびに、一から組んだ断片とシーンと同じになる（{@code FrameOracle} と同じ独立の面）。
 */
class TableBandReuseTest {
    private static final String[] TABLE_STYLES = {"", "border-collapse:collapse", "width:700px", "width:300px", "height:9000px",
            "direction:rtl", "writing-mode:vertical-rl", "border-spacing:3px 5px", "table-layout:fixed;width:500px", "position:relative"};
    private static final String[] CELL_STYLES = {"", "height:40px", "vertical-align:middle", "vertical-align:bottom", "width:30%", "width:120px",
            "border:3px solid #333", "padding:6px", "visibility:collapse", "position:relative;top:3px"};

    static String table(int rows) {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:12px monospace} td{border:1px solid #888;padding:1px}"
                + " .oof{position:absolute;left:2px;top:3px;width:5px;height:5px}</style></head><body>\n<table id=t>\n<thead id=head><tr><td>h1</td><td>h2</td></tr></thead>\n<tbody id=tb>\n");
        for (int i = 0; i < rows; i++) {
            sb.append("  <tr id=r").append(i).append(">\n    <td id=c").append(i).append(">row ").append(i).append(i % 17 == 0 ? " long words here" : "")
                    .append("</td>\n    <td id=d").append(i).append(">").append(i % 5).append("</td>\n  </tr>\n");
        }
        return sb.append("</tbody>\n<tfoot id=foot><tr><td colspan=2>f</td></tr></tfoot>\n</table>\n<p id=after>after</p></body></html>").toString();
    }

    private static List<HtmlElement> rows(SpikeView v) {
        List<HtmlElement> out = new ArrayList<>();
        HtmlNode tb = v.byId("tb");
        if (tb != null) for (HtmlNode c : tb.children()) if (c instanceof HtmlElement e) out.add(e);
        return out;
    }

    private static HtmlElement anyCell(SpikeView v, Random rnd) {
        List<HtmlElement> rs = rows(v);
        if (rs.isEmpty()) return null;
        HtmlElement r = rs.get(rnd.nextInt(rs.size()));
        for (HtmlNode c : r.children()) if (c instanceof HtmlElement e) return e;
        return null;
    }

    static String mutate(SpikeView v, Random rnd, int step) {
        HtmlElement tb = (HtmlElement) v.byId("tb");
        List<HtmlElement> rs = rows(v);
        switch (rnd.nextInt(12)) {
            case 0, 1 -> {
                HtmlElement c = anyCell(v, rnd);
                if (c == null) return "skip";
                c.setTextContent("text " + step + (rnd.nextBoolean() ? " wider words" : ""));
                return "text " + c.getAttribute("id");
            }
            case 2 -> {
                HtmlElement tr = HtmlElement.create("tr");
                for (int k = 0; k < 1 + rnd.nextInt(3); k++) {
                    HtmlElement td = HtmlElement.create("td");
                    td.updateTextContent("new " + step);
                    tr.appendChild(td);
                }
                tb.insertBefore(tr, rs.isEmpty() ? null : rs.get(rnd.nextInt(rs.size())));
                return "insert tr";
            }
            case 3 -> {
                if (rs.isEmpty()) return "skip";
                tb.removeChild(rs.get(rnd.nextInt(rs.size())));
                return "remove tr";
            }
            case 4 -> {
                if (rs.size() < 2) return "skip";
                HtmlElement r = rs.get(rnd.nextInt(rs.size()));
                tb.insertBefore(r, rs.get(rnd.nextInt(rs.size())));
                return "move tr";
            }
            case 5 -> {
                HtmlElement c = anyCell(v, rnd);
                if (c == null) return "skip";
                String a = rnd.nextInt(3) == 0 ? "colspan" : "rowspan";
                int span = a.equals("rowspan") && rnd.nextInt(4) == 0 ? 40 : rnd.nextInt(4); // 帯の外へ届く rowspan・0 を含む
                c.setAttribute(a, Integer.toString(span));
                return a + "=" + span;
            }
            case 6 -> {
                String st = TABLE_STYLES[rnd.nextInt(TABLE_STYLES.length)];
                ((HtmlElement) v.byId("t")).setAttribute("style", st);
                return "table " + st;
            }
            case 7, 8 -> {
                HtmlElement target = rnd.nextBoolean() ? anyCell(v, rnd) : rs.isEmpty() ? null : rs.get(rnd.nextInt(rs.size()));
                if (target == null) return "skip";
                String st = CELL_STYLES[rnd.nextInt(CELL_STYLES.length)];
                target.setAttribute("style", st);
                return target.tag + " " + st;
            }
            case 9 -> {
                HtmlElement c = anyCell(v, rnd);
                if (c == null) return "skip";
                HtmlElement d = HtmlElement.create("div");
                d.setAttribute("class", "oof");
                c.appendChild(d);
                return "oof in cell";
            }
            case 10 -> {
                HtmlNode cap = v.byId("cap");
                if (cap != null) {
                    cap.parent().removeChild(cap);
                    return "remove caption";
                }
                HtmlElement e = HtmlElement.create("caption");
                e.setAttribute("id", "cap");
                e.updateTextContent("caption " + step);
                HtmlNode t = v.byId("t");
                t.insertBefore(e, t.children().isEmpty() ? null : t.children().get(0));
                return "caption";
            }
            default -> {
                HtmlNode g = v.byId(rnd.nextBoolean() ? "head" : "foot");
                if (g == null) return "skip";
                ((HtmlElement) g).setAttribute("style", rnd.nextBoolean() ? "display:table-row-group" : "");
                return "group display";
            }
        }
    }

    @Test
    void randomMutationsOfALargeTableMatchARebuild() {
        SpikeView v = new SpikeView(table(160), 800, 600);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        Random rnd = new Random(822);
        int hits = 0;
        for (int step = 0; step < 120; step++) {
            String op = mutate(v, rnd, step);
            LayoutFragment f = v.frame();
            hits += v.cacheStats().chunkHits();
            try {
                assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f));
                SceneEmitterIncrementalTest.assertSameDump(v, emitter.emit(f, v.boxRoot(), v.vw, v.vh, null));
            } catch (AssertionError e) {
                throw new AssertionError("step " + step + " (" + op + ")\n" + e.getMessage(), e);
            }
        }
        assertTrue(hits > 120, "帯を使い回した: " + hits);
    }

    /** 1 つのセルの文字の変更は、変わった帯のセルだけを整形し、他の帯の断片を同じ参照のまま置く。 */
    @Test
    void oneTextChangeRebuildsOnlyItsBand() {
        SpikeView v = new SpikeView(table(400), 800, 600);
        LayoutFragment f0 = v.frame();
        FlowChunk[] before = bands(f0);
        ((HtmlElement) v.byId("c200")).setTextContent("changed");
        LayoutFragment f1 = v.frame();
        FlowChunk[] after = bands(f1);
        assertEquals(before.length, after.length);
        int same = 0;
        for (int k = 0; k < after.length; k++) if (after[k] == before[k]) same++;
        assertEquals(after.length - 1, same, "変わった帯だけを組み直す");
        assertTrue(v.cacheStats().layoutComputes() < 12, v.cacheStats().toString());
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1));
    }

    /** 列の幅が変わる変更（1 つのセルの文字が列を広げる）は全ての帯を組み直す（全体に効く変更）。 */
    @Test
    void aWiderColumnRebuildsEveryBand() {
        for (String width : new String[]{"", "width:700px"}) { // 幅の決まった表は表の幅が変わらず列の線だけが動く
            SpikeView v = new SpikeView(table(200).replace("<table id=t>", "<table id=t style='" + width + "'>"), 800, 600);
            FlowChunk[] before = bands(v.frame());
            ((HtmlElement) v.byId("d100")).setTextContent("a much longer text that widens the second column");
            LayoutFragment f1 = v.frame();
            FlowChunk[] after = bands(f1);
            for (int k = 0; k < after.length; k++) assertTrue(after[k] != before[k], width + " 帯 " + k);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f1), width);
        }
    }

    /** 帯の要約（列の寄与・格子の位置）は同じ箱の塊なら前回のものを使う。 */
    @Test
    void bandSummariesAreReusedForTheSameChunk() {
        SpikeView v = new SpikeView(table(200), 800, 600);
        FlowChunk[] before = bands(v.frame());
        ((HtmlElement) v.byId("c100")).setTextContent("x");
        FlowChunk[] after = bands(v.frame());
        int reused = 0;
        for (int k = 0; k < after.length; k++) {
            if (((TableBand.Out) after[k].facts).band() == ((TableBand.Out) before[k].facts).band()) reused++;
        }
        assertEquals(after.length - 1, reused);
        assertSame(after[0], before[0]);
    }

    private static FlowChunk[] bands(LayoutFragment root) {
        LayoutFragment t = find(root);
        for (LayoutFragment g : t.flow.chunks[0].frags) {
            if (g.box != null && g.box.node.getAttribute("id") != null && g.box.node.getAttribute("id").equals("tb")) return g.flow.chunks;
        }
        throw new AssertionError("tbody が無い");
    }

    private static LayoutFragment find(LayoutFragment f) {
        if (f.box != null && f.box.kind.tableContainer()) return f;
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

    @Test
    void sceneOfAnUnchangedBandIsReused() {
        SpikeView v = new SpikeView(table(300), 800, 600);
        SceneEmitter emitter = new SceneEmitter(v.layout.session());
        DisplayScene s0 = emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        ((HtmlElement) v.byId("c3")).setTextContent("changed");
        emitter.emit(v.frame(), v.boxRoot(), v.vw, v.vh, null);
        assertTrue(emitter.reusedChunks() > 0, "変わらない帯のシーンの塊を使い回す");
        assertTrue(emitter.builtLayers() < 120, "組んだ層 " + emitter.builtLayers());
        assertTrue(s0 != null);
    }
}
