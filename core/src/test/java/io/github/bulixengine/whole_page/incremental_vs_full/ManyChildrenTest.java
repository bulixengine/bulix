package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.ResizeSettle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 子が箱の塊（32 個）を超える入れ物と、{@code display} を替えた入れ物の、断片と最新の箱の対応（BX-390）。
 *
 * <p>描く値だけの変化は断片に現れない（レイアウトは前回の断片を返す）ので、シーンは断片の来た箱の塊から最新の箱を引く。flex・grid の区画は
 * 行が塊の境をまたぐのに、最初の塊だけを見ていたので、2 つ目以降の塊から来た項目の色が画面に出なかった（100 個の grid で 68 個）。どの入れ物の
 * どの位置の子でも、変えた後の面が最初から作った面と一致することを見る。</p>
 */
class ManyChildrenTest {
    private static final int N = 100;
    /** 塊の境の前後と、その間の子。 */
    private static final int[] AT = {0, 7, 31, 32, 33, 36, 45, 63, 64, 65, 80, 95, 96, 99};

    private static final String CSS = "<style>body{margin:0} .i{width:50px;height:20px;background:#eee} .r{background:red} .o{opacity:.5} .f{color:blue}"
            + " .t{transform:translateX(3px)} td{border:1px solid;padding:0} .tall{grid-row:span 3}</style>";

    private static final IntFunction<String> PLAIN = i -> "<div id=i" + i + " class=i>" + i + "</div>";

    private static String in(String style, IntFunction<String> item) {
        StringBuilder h = new StringBuilder("<div id=c style='").append(style).append("'>");
        for (int i = 0; i < N; i++) h.append(item.apply(i));
        return h.append("</div>").toString();
    }

    private static String table(String style, IntFunction<String> row) {
        StringBuilder h = new StringBuilder("<table id=c style='").append(style).append("'>");
        for (int i = 0; i < N; i++) h.append(row.apply(i));
        return h.append("</table>").toString();
    }

    private static Map<String, String> containers() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("block", in("", PLAIN));
        m.put("inline-block", in("font-size:10px", i -> "<span id=i" + i + " class=i style='display:inline-block'>" + i + "</span>"));
        m.put("inline", in("font-size:10px", i -> "<span id=i" + i + ">" + i + " </span>"));
        m.put("float", in("", i -> "<div id=i" + i + " class=i style='float:left'>" + i + "</div>"));
        m.put("absolute", in("position:relative;height:300px", i -> "<div id=i" + i + " class=i style='position:absolute;left:" + i + "px'>" + i + "</div>"));
        m.put("columns", in("columns:3;height:400px", PLAIN));
        for (String d : List.of("flex", "flex;flex-direction:column", "flex;flex-flow:row wrap;width:300px", "flex;flex-flow:row-reverse wrap-reverse;width:300px",
                "flex;flex-flow:column wrap;height:300px", "grid;grid-template-columns:repeat(5,60px)", "grid;grid-template-columns:repeat(5,60px);height:900px",
                "grid;grid-auto-flow:column;grid-template-rows:repeat(5,20px)", "grid;grid-template-columns:repeat(5,60px);grid-auto-flow:dense")) {
            m.put(d, in("display:" + d, PLAIN));
        }
        m.put("grid（行をまたぐ項目）", in("display:grid;grid-template-columns:repeat(5,60px)", i -> "<div id=i" + i + " class='i" + (i % 7 == 3 ? " tall" : "") + "'>" + i + "</div>"));
        m.put("grid（order）", in("display:grid;grid-template-columns:repeat(5,60px)", i -> "<div id=i" + i + " class=i style='order:" + i * 37 % N + "'>" + i + "</div>"));
        m.put("contents の中の項目", in("display:flex;flex-wrap:wrap;width:300px", i -> (i % 10 == 0 ? "<div style='display:contents'>" : "") + PLAIN.apply(i) + (i % 10 == 9 ? "</div>" : "")));
        m.put("table の行", table("", i -> "<tr id=i" + i + "><td>" + i + "<td>b</tr>"));
        m.put("table の行（rowspan）", table("border-collapse:collapse", i -> "<tr id=i" + i + ">" + (i % 4 == 0 ? "<td rowspan=4>s" : "") + "<td>" + i + "</tr>"));
        m.put("table の列", table("", i -> i == 0 ? "<tr>" + IntStream.range(0, N).mapToObj(k -> "<td id=i" + k + ">" + k).reduce("", String::concat) + "</tr>" : ""));
        return m;
    }

    /** 描く値だけの変化（と、重ねの文脈・変形だけの変化）が、どの入れ物のどの位置の子でも画面へ届く。 */
    @Test
    void paintOnlyChangesReachEveryChild() {
        List<String> bad = containers().entrySet().parallelStream()
                .flatMap(c -> IntStream.of(AT).boxed().flatMap(at -> java.util.stream.Stream.of("r", "f", "o", "t").map(k -> change(c.getKey(), CSS + c.getValue(), at, k, false))))
                .filter(java.util.Objects::nonNull).toList();
        assertEquals(List.of(), bad);
    }

    /** スクロールの窓の外で組まなかった子が変わり、その後で窓に入っても、変えた後の値で描く。 */
    @Test
    void paintOnlyChangesOutsideTheWindowAreThereWhenScrolledIn() {
        List<String> bad = containers().entrySet().parallelStream()
                .flatMap(c -> IntStream.of(AT).mapToObj(at -> change(c.getKey(), CSS + "<div id=s style='height:60px;overflow:auto'>" + c.getValue() + "</div>", at, "r", true)))
                .filter(java.util.Objects::nonNull).toList();
        assertEquals(List.of(), bad);
    }

    private static String change(String name, String html, int at, String cls, boolean scroll) {
        try (StandaloneHost v = new StandaloneHost(html, 320, scroll ? 200 : MutationScenario.VIEW_H, FontResolver.FALLBACK); var be = new MutationScenario.NoDraw()) {
            ResizeSettle.freezeClock(v);
            v.frame(1000, be, true);
            HtmlElement e = (HtmlElement) v.document().getElementById("i" + at);
            e.setAttribute("class", (e.getAttribute("class") == null ? "" : e.getAttribute("class") + " ") + cls);
            v.frame(1016, be, true);
            String where = name + " の " + at + " 番目に " + cls + ": ";
            FrameOracle.Difference d = FrameOracle.firstDifference(v);
            if (d != null || !scroll) return d == null ? null : where + d;
            e.scrollIntoView();
            v.frame(1032, be, true);
            v.frame(1048, be, true);
            var layers = v.ui().scene().nodeLayers().stream().filter(l -> l.node() == e).toList();
            if (layers.isEmpty()) return where + "スクロールしても層が無い";
            for (var l : layers) {
                String color = l.source().style().cssomProperty("background-color");
                if (!"rgb(255, 0, 0)".equals(color)) return where + "スクロールした後の色が " + color;
            }
            return null;
        }
    }

    /** {@code display} をどの組で替えても（子が無い・1 つ・塊を超える）、前回の断片を別の組み方の形として読まない。 */
    @Test
    void everyChangeOfDisplayMatchesAFreshSurface() {
        List<String> kinds = List.of("block", "inline", "inline-block", "flow-root", "flex", "inline-flex", "grid", "inline-grid", "table", "inline-table", "table-row-group",
                "table-row", "table-cell", "table-caption", "list-item", "contents", "none");
        List<String> bad = kinds.parallelStream().flatMap(from -> kinds.stream().flatMap(to -> IntStream.of(0, 1, 40).mapToObj(n -> {
            StringBuilder h = new StringBuilder(CSS).append("<p>a</p><div id=c style='display:").append(from).append("'>");
            for (int i = 0; i < n; i++) h.append(PLAIN.apply(i));
            try (StandaloneHost v = new StandaloneHost(h.append("</div><p>b</p>").toString(), 320, MutationScenario.VIEW_H, FontResolver.FALLBACK);
                 var be = new MutationScenario.NoDraw()) {
                ResizeSettle.freezeClock(v);
                v.frame(1000, be, true);
                v.document().getElementById("c").setAttribute("style", "display:" + to);
                v.frame(1016, be, true);
                FrameOracle.Difference d = FrameOracle.firstDifference(v);
                return d == null ? null : from + " → " + to + "（子 " + n + "）: " + d;
            } catch (RuntimeException e) {
                return from + " → " + to + "（子 " + n + "）: " + e;
            }
        }))).filter(java.util.Objects::nonNull).toList();
        assertEquals(List.of(), new ArrayList<>(bad));
    }
}
