package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 枠線を重ねる表の辺を行の帯ごとに持ち、使い回しても（BX-355）、変わった所だけを描き直した絵が、同じ文書を全面で描いた絵と、最初から作った
 * 面の絵の両方と一致する。帯の境（箱の塊 32 行ごと）・{@code rowspan} でまとめた帯・見出しと脚注・列・rtl・縦書きを含む。
 */
class CollapsedBorderReuseTest {
    private static final int W = 360, H = 300;

    private static String html(int rows, String tableStyle) {
        StringBuilder sb = new StringBuilder("<style>body{margin:4px;font-size:10px} table{border-collapse:collapse} td{padding:0 3px;border:1px solid #888}"
                + " #s{height:280px;overflow-y:auto}</style><div id=s><table id=t style='" + tableStyle + "'><colgroup id=cg><col id=co><col></colgroup>"
                + "<thead id=head><tr><td>h</td><td>h2</td><td>h3</td></tr></thead><tbody id=tb>");
        for (int i = 0; i < rows; i++) {
            sb.append("<tr id=r").append(i).append("><td id=c").append(i).append(">r").append(i).append("</td><td>").append(i % 7).append("</td><td>x</td></tr>");
        }
        return sb.append("</tbody><tbody id=tb2><tr id=last><td>b</td><td>c</td><td>d</td></tr></tbody><tfoot id=foot><tr><td colspan=3>f</td></tr></tfoot></table></div>").toString();
    }

    private static int[] whole(StandaloneHost v, long now) {
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(now, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    private static StandaloneHost open(String html) {
        StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        v.clock(new Clock.Manual());
        return v;
    }

    private static String diff(int[] want, int[] got) {
        int n = 0, first = -1;
        for (int i = 0; i < want.length; i++) if (want[i] != got[i] && n++ == 0) first = i;
        return n == 0 ? "" : n + " 画素（最初は " + first % W + "," + first / W + "）";
    }


    private static HtmlElement el(StandaloneHost v, String id) {
        return (HtmlElement) v.ui().findNode(id);
    }

    /** 枠線の色だけの変更（どの箱の命令も位置も変わらない）で、表の描いた辺の範囲を描き直す。 */
    @Test
    void aBorderColorChangeRepaintsTheEdges() {
        StringBuilder bad = new StringBuilder();
        for (String id : List.of("c3", "r3", "c31", "c32", "tb2", "head", "cg", "co", "t")) {
            try (StandaloneHost v = open(html(70, "")); SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
                el(v, id).setAttribute("style", "border:3px solid #00f");
                if (id.equals("c31") || id.equals("c32") || id.equals("tb2")) el(v, "s").setScrollTop(id.equals("tb2") ? 9999 : 300);
                v.frame(1000, live, true);
                v.frame(1016, live, false);
                el(v, id).setAttribute("style", "border:3px solid #f00");
                v.frame(1032, live, false);
                String d = diff(whole(v, 1032), live.pixmap().pixels());
                if (!d.isEmpty()) bad.append("\n  ").append(id).append(": ").append(d);
            }
        }
        assertEquals("", bad.toString());
    }

    private static final String[] TABLE = {"", "direction:rtl", "border:4px solid #0a0", "width:300px", "writing-mode:vertical-rl", "border:2px dashed #a0a;direction:rtl"};
    private static final String[] PART = {"", "border:3px solid #36c", "border:1px dotted #c00", "border-bottom:4px double #080", "border:hidden", "border-left:5px solid #f80",
            "background:#fda", "color:#00f;border:2px solid", "visibility:hidden", "border-top:2px solid #0cc;border-right:3px solid #c0c"};

    private static String mutate(StandaloneHost v, Random rnd, int step) {
        List<HtmlElement> rows = new ArrayList<>();
        HtmlElement tb = el(v, "tb");
        for (HtmlNode n : tb.children()) if (n instanceof HtmlElement e) rows.add(e);
        // 帯の境の行（32 行ごと）を多めに選ぶ
        int at = rnd.nextInt(3) == 0 ? Math.min(rows.size() - 1, 32 * (1 + rnd.nextInt(2)) - rnd.nextInt(3)) : rnd.nextInt(Math.min(40, rows.size()));
        HtmlElement row = rows.get(at), cell = (HtmlElement) row.children().get(rnd.nextInt(row.children().size()));
        switch (rnd.nextInt(10)) {
            case 0, 1, 2 -> {
                String s = PART[rnd.nextInt(PART.length)];
                cell.setAttribute("style", s);
                return "cell " + at + " " + s;
            }
            case 3, 4 -> {
                String s = PART[rnd.nextInt(PART.length)];
                row.setAttribute("style", s);
                return "row " + at + " " + s;
            }
            case 5 -> {
                String id = List.of("tb", "tb2", "head", "foot", "cg", "co", "last").get(rnd.nextInt(7)), s = PART[rnd.nextInt(PART.length)];
                el(v, id).setAttribute("style", s);
                return id + " " + s;
            }
            case 6 -> {
                String s = TABLE[rnd.nextInt(TABLE.length)];
                el(v, "t").setAttribute("style", s);
                return "table " + s;
            }
            case 7 -> {
                String a = rnd.nextInt(3) == 0 ? "colspan" : "rowspan", n = Integer.toString(1 + rnd.nextInt(4));
                cell.setAttribute(a, n);
                return "cell " + at + " " + a + "=" + n;
            }
            case 8 -> {
                if (rnd.nextBoolean()) {
                    tb.insertBefore(row.cloneNode(true), row);
                    return "insert before " + at;
                }
                tb.removeChild(row);
                return "remove " + at;
            }
            default -> {
                cell.setTextContent("t" + step + (rnd.nextInt(4) == 0 ? " wide text" : ""));
                return "text " + at;
            }
        }
    }

    /** 乱数の変更列: 部分描画の絵 = 全面の絵 = 同じ HTML から作り直した面の絵。 */
    /** セルの無い表の枠線を、Chrome と同じ範囲に描く（実測。描かないなら null）。幅を宣言しない列だけの表は、大きさを指定しても描かない。 */
    @Test
    void aTableWithoutCellsPaintsOnlyDeclaredColumns() {
        String[][] cases = {{"", "<colgroup>", null}, {"", "<col>", null}, {"width:50px;height:40px", "<col>", null}, {"", "<col style='border:6px solid red'>", null},
                {"", "<col style='width:0'>", null}, {"", "<col style='min-width:20px'>", null}, {"", "<col style='width:20px'>", "8,8,31,11"},
                {"", "<colgroup style='width:20px'></colgroup>", "8,8,31,11"}, {"", "<col style='width:20px'><col>", "8,8,31,11"},
                {"", "<col style='width:20px;border:6px solid red'>", "8,8,33,13"}, {"width:60px", "<col style='width:50%'>", "8,8,67,11"},
                {"width:60px;table-layout:fixed", "<col>", "8,8,67,11"}};
        for (String[] c : cases) {
            try (StandaloneHost v = new StandaloneHost("<!DOCTYPE html><style>body{margin:8px}</style><table style='border:4px solid #000;border-collapse:collapse;" + c[0]
                    + "'>" + c[1] + "<tr></tr></table>", 120, 60, FontResolver.FALLBACK)) {
                SoftwareRenderBackend bk = new SoftwareRenderBackend(120, 60, 1f);
                v.frame(1000, bk, true);
                assertEquals(c[2], painted(bk.pixmap().toStraightArgb(), 120), c[0] + " " + c[1]);
            }
        }
    }

    /** 塗った画素を包む矩形「左,上,右,下」（無ければ null）。 */
    private static String painted(int[] px, int w) {
        int x0 = w, y0 = px.length, x1 = -1, y1 = -1;
        for (int i = 0; i < px.length; i++) {
            if (px[i] >>> 24 == 0) continue;
            x0 = Math.min(x0, i % w);
            x1 = Math.max(x1, i % w);
            y0 = Math.min(y0, i / w);
            y1 = Math.max(y1, i / w);
        }
        return x1 < 0 ? null : x0 + "," + y0 + "," + x1 + "," + y1;
    }

    @Test
    void randomChangesMatchAFreshTable() {
        for (int seed = 1; seed <= 4; seed++) {
            Random rnd = new Random(9500 + seed);
            try (StandaloneHost v = open(html(70, TABLE[seed % TABLE.length])); SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
                long now = 1000;
                v.frame(now, live, true);
                StringBuilder log = new StringBuilder("seed " + seed);
                for (int step = 0; step < 60; step++) {
                    log.append("\n  ").append(step).append(": ").append(mutate(v, rnd, step));
                    if (step % 9 == 0) el(v, "s").setScrollTop(rnd.nextInt(3) * 230f);
                    v.frame(now += 16, live, false);
                    assertEquals("", diff(whole(v, now), live.pixmap().pixels()), "部分描画 " + log);
                    if (step % 6 != 5) continue;
                    el(v, "s").setScrollTop(el(v, "s").getScrollTop()); // 中身が縮んで上限を超えた分を収める（不具合 35）
                    v.frame(now += 16, live, false);
                    try (StandaloneHost f = open(HtmlMarkup.getOuterHTML(v.root()))) {
                        whole(f, 1000);
                        el(f, "s").setScrollTop(el(v, "s").getScrollTop());
                        assertEquals("", diff(whole(f, 1016), live.pixmap().pixels()), "作り直し " + log);
                    }
                }
            }
        }
    }
}
