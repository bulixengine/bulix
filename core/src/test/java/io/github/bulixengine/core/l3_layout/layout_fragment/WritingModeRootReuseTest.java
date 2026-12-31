package io.github.bulixengine.core.l3_layout.layout_fragment;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 書字方向の根（置かれた流れと書字方向の違う箱）の決め方と使い回し（BX-399E）。鍵は塊の書字方向を持たない: 子の箱が置かれた流れの書字方向を持ち、塊は箱を
 * {@code ==} で比べるので、書字方向は必ず箱から決まる。それが成り立たなかった所は、どれも実際の不具合だった（57〜60）。
 */
class WritingModeRootReuseTest {
    private static SpikeView view(String css, String body) {
        return new SpikeView("<html><head><style>body{margin:0;font:16px monospace}" + css + "</style></head><body>" + body + "</body></html>", 400, 300);
    }

    private static List<String> dump(LayoutFragment f) {
        return SpikeView.dump(f);
    }

    /** {@code #id} の {@code style} を替えて増分で組み、最初から組んだ結果と比べる。戻せば元の結果になる。 */
    private static List<String> change(SpikeView v, String id, String style) {
        List<String> before = dump(v.frame());
        String was = v.byId(id).getAttribute("style");
        v.byId(id).setAttribute("style", style);
        List<String> now = dump(v.frame());
        List<String> out = new ArrayList<>();
        if (!now.equals(dump(v.scratch()))) out.add("替えた後: " + now + " ≠ " + dump(v.scratch()));
        assertTrue(!now.equals(before), "替えても結果が同じで、何も確かめていない: " + before);
        v.byId(id).setAttribute("style", was);
        List<String> back = dump(v.frame());
        if (!back.equals(before)) out.add("戻した後: " + back + " ≠ " + before);
        return out;
    }

    /** 不具合 57: 縦書きの根の中の 1 行だけを書き換えても、ほかの塊は使い回す（以前は、根の中の塊と断片を 1 つも使い回さなかった）。 */
    @Test
    void anEditInsideAVerticalRootKeepsTheOtherChunks() {
        for (String display : List.of("block", "flex;flex-direction:column", "grid", "table")) {
            StringBuilder rows = new StringBuilder();
            for (int i = 0; i < 640; i++) rows.append("<p id=r").append(i).append(">r").append(i).append("</p>");
            SpikeView v = view("p{margin:0} #c{writing-mode:vertical-rl;display:" + display + "}" + (display.equals("table") ? "p{display:table-row}" : ""),
                    "<div id=c>" + rows + "</div>");
            v.frame();
            v.byId("r300").setAttribute("style", "padding:0 3px"); // 積む向きだけ（行の長さを変えると、全ての塊が別の制約になる）
            List<String> now = dump(v.frame());
            assertEquals(dump(v.scratch()), now, display);
            LayoutCache.Stats s = v.cacheStats();
            assertTrue(s.chunkHits >= 8 && s.chunkHits > 3 * s.chunkComputes, display + ": 縦書きの根の中の塊を使い回さない: " + s);
        }
    }

    /** 不具合 57 が隠していた鍵の漏れ: flex の揃えは、縦書きの容器の {@code text-orientation} で基準の線が替わる。子は継承しない（箱は前回のまま）。 */
    @Test
    void theOrientationOfAVerticalFlexContainerMovesTheAlignment() {
        SpikeView v = view("#c > *{all:initial;display:block;writing-mode:vertical-rl;font:12px monospace} #c > .b{font-size:20px}",
                "<div id=c style='writing-mode:vertical-rl;display:flex;align-items:baseline'><div>one</div><div class=b>two</div></div>");
        assertEquals(List.of(), change(v, "c", v.byId("c").getAttribute("style") + ";text-orientation:sideways"));
    }

    /** 不具合 58: {@code sideways-rl} の箱の字は、{@code vertical-rl} の中に置いても寝かせる（逆も）。座標の写し方は同じでも、書字方向は違う。 */
    @Test
    void sidewaysTextInsideVerticalTextKeepsItsOrientation() {
        String text = "日本AAA";
        for (String[] m : new String[][]{{"vertical-rl", "sideways-rl"}, {"sideways-rl", "vertical-rl"}}) {
            List<String> alone = advances(view("", "<div style='writing-mode:" + m[1] + "'>" + text + "</div>"));
            List<String> other = advances(view("", "<div style='writing-mode:" + m[0] + "'>" + text + "</div>"));
            List<String> inside = advances(view("", "<div style='writing-mode:" + m[0] + "'><div style='writing-mode:" + m[1] + "'>" + text + "</div></div>"));
            assertTrue(!alone.equals(other), "2 つの書字方向で行の長さが同じで、何も確かめていない: " + alone);
            assertEquals(alone, inside, m[1] + " を " + m[0] + " の中に");
        }
    }

    /** 行の大きさと、その中の字の並び（位置は除く）。 */
    private static List<String> advances(SpikeView v) {
        List<String> out = new ArrayList<>();
        for (String l : dump(v.frame())) if (l.trim().startsWith("|")) out.add(l.trim().replaceFirst("\\| \\S+ ", ""));
        return out;
    }

    /** 不具合 59: 包含ブロックの書字方向だけが変わっても、位置指定の置換要素の幅は新しい軸で測り直す。 */
    @Test
    void aPositionedReplacedBoxIsMeasuredInTheFlowOfItsContainingBlock() {
        for (String size : List.of("", "width:min-content;", "inline-size:fit-content;", "left:0;right:0;")) {
            SpikeView v = view("", "<div style='writing-mode:vertical-rl'><div id=cb style='position:relative;writing-mode:vertical-rl;width:200px;height:200px'>"
                    + "<div style='writing-mode:horizontal-tb'><canvas width=40 height=90 style='position:absolute;" + size + "'></canvas></div></div></div>");
            assertEquals(List.of(), change(v, "cb", "position:relative;writing-mode:horizontal-tb;width:200px;height:200px"), size);
        }
    }

    /** 不具合 60: 疑似要素も、置かれた流れと書字方向が違えば根になる（以前は疑似要素の {@code writing-mode} が効かず、横書きで組んだ）。 */
    @Test
    void aGeneratedBoxHasItsOwnWritingMode() {
        String box = "display:block;font:16px monospace;width:30px;height:120px;", text = "content:'abcdef'";
        SpikeView pseudo = view("#h::before{" + box + "writing-mode:vertical-rl;" + text + "}", "<div id=h></div>");
        SpikeView element = view("#e{" + box + "writing-mode:vertical-rl}", "<div><div id=e>abcdef</div></div>");
        assertEquals(advances(element), advances(pseudo));
        SpikeView v = view("#h::before{" + box + text + "} #h.v::before{writing-mode:vertical-rl}", "<div id=h></div>");
        v.frame();
        v.byId("h").setAttribute("class", "v");
        assertEquals(dump(v.scratch()), dump(v.frame()), "書字方向が替わった疑似要素");
        assertEquals(advances(element), advances(v));
    }

    /** 不具合 60 の続き: 位置指定の疑似要素も、包含ブロックの書字方向だけが変われば測り直す。 */
    @Test
    void aPositionedGeneratedBoxIsMeasuredInTheFlowOfItsContainingBlock() {
        SpikeView v = null;
        for (String mode : List.of("", "writing-mode:horizontal-tb;", "writing-mode:vertical-rl;")) {
            v = view("#h{writing-mode:horizontal-tb} #h::before{content:'日本AAA';position:absolute;" + mode + "}",
                    "<div style='writing-mode:vertical-rl'><div id=cb style='position:relative;writing-mode:vertical-rl;width:200px;height:200px'><div id=h>x</div></div></div>");
            assertEquals(List.of(), change(v, "cb", "position:relative;writing-mode:horizontal-tb;width:200px;height:200px"), mode);
        }
        float[] at = SpikeView.find(v.frame(), "cb");
        assertArrayEquals(new float[]{200, 200}, new float[]{at[2], at[3]});
    }
}
