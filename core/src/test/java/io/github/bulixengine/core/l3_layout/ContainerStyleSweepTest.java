package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertySamples;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 鍵に入れ忘れた入力が無いか（BX-399E）: 入れ物（と、その親）のスタイルを、全てのプロパティについて 1 つずつ替えて増分で組み、前回の物を何も持たずに
 * 組んだ結果と比べる。子は {@code all: initial} で継承を切るので、入れ物の値だけが変わり、子の箱は同じ物のまま残る。入れ物の値を読むのに鍵に無い所が
 * あれば、塊や断片が使い回されて古い配置が残る。
 *
 * <p>{@code ChunkKeyFieldsTest} は「鍵にある欄を比べているか」を、この試験は「比べるべき値が鍵にあるか」を見る。子が継承する頁では、子の箱も一緒に替わるので、
 * 入れ忘れは見えない（不具合 57 はそれで残っていた）。</p>
 */
@Execution(ExecutionMode.CONCURRENT)
class ContainerStyleSweepTest {
    /** 1 つのプロパティで試す値の数。 */
    private static final int VALUES = 8;
    /** 子の継承を切る。文字の大きさを項目ごとに変えて、ベースラインの揃えが位置に出るようにする。 */
    private static final String ISOLATE = "#c > *, #c > * *{all:initial} #c > *{display:block;font:12px monospace} #c > .b{font-size:20px} #c > .s{font-size:9px}";

    /** どの幅でも折り返す文字。 */
    private static final String WRAPPED = "the quick brown fox jumps over the lazy dog, and co&shy;op&shy;er&shy;ates with \u65E5\u672C\u8A9E\u306E\u6587 until dusk";

    private record Page(String name, String html) { }

    /** 縦書きの入れ物の子は、同じ書字方向を自分で宣言する（継承を切ったままだと横書きへ戻り、直交する流れになって入れ物のベースラインに加わらない）。 */
    private static Page page(String name, String css, String own, String kids) {
        return page(name, "div", css, own, kids);
    }

    private static Page page(String name, String tag, String css, String own, String kids) {
        String flow = own.contains("writing-mode") ? " #c > *, #c > * *{writing-mode:vertical-rl}" : "";
        return new Page(name, "<html><head><style>body{margin:0;font:12px monospace} " + ISOLATE + flow + css + "</style></head><body>"
                + "<div id=w style=''><" + tag + " id=c style='" + own + "'>" + kids + "</" + tag + "></div></body></html>");
    }

    private static List<Page> pages() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 9; i++) sb.append("<div class=").append(i % 3 == 0 ? "b" : i % 3 == 1 ? "s" : "m").append(">item ").append(i).append("</div>");
        String items = sb.toString();
        String own = "all:initial;display:block;font:12px monospace;";
        List<Page> out = new ArrayList<>();
        for (String wm : List.of("", "writing-mode:vertical-rl;")) {
            String at = wm.isEmpty() ? "" : "/vertical", base = own + wm;
            out.add(page("flow" + at, "", base, items));
            out.add(page("flow/floats" + at, "#c > .s{float:left;width:20px;height:70px}", base, items));
            out.add(page("flow/lines" + at, "", base, "text one <i>two</i> three <b>four</b> five " + items));
            out.add(page("flow/wrapped" + at, "", base, "<div>" + WRAPPED + "</div><div class=b>" + WRAPPED + "</div>" + WRAPPED)); // 語の測定（BX-355）
            out.add(page("flow/marker" + at, "", base + "display:list-item;margin-left:40px;", items));
            out.add(page("flex" + at, "", base + "display:flex;align-items:baseline;", items));
            out.add(page("flex/wrap" + at, "", base + "display:flex;flex-wrap:wrap;align-items:baseline;height:300px;", items));
            out.add(page("flex/column" + at, "", base + "display:flex;flex-direction:column;", items));
            out.add(page("grid" + at, "", base + "display:grid;grid-template-columns:repeat(3,auto);align-items:baseline;", items));
            out.add(page("grid/whole" + at, "", base + "display:grid;grid-template-columns:1fr 1fr;height:300px;", items));
            out.add(page("table" + at, "#c > *{display:table-row} #c .d{display:table-cell;font:12px monospace;vertical-align:baseline} #c .e{font-size:20px}",
                    base + "display:table;", "<div><div class=d>a</div><div class='d e'>b</div></div><div><div class=d>c c</div><div class=d>d</div></div>"));
            out.add(page("table/collapse" + at, "#c > *{display:table-row} #c .d{display:table-cell;font:12px monospace;border:3px solid} #c > .k{border:5px dashed}", // 帯の辺（BX-355）
                    base + "display:table;border-collapse:collapse;border:4px double;",
                    "<div><div class=d>a</div><div class=d>b b</div></div><div class=k><div class=d>c c</div><div class=d>d</div></div>"));
            out.add(page("table/anonymous" + at, "", base + "display:table;", items)); // 行とセルを補う
            out.add(page("columns" + at, "", base + "columns:2;height:100px;", items));
            out.add(page("flow/generated" + at, "#c::before{content:'ab cd';display:block;width:30px} #c::after{content:'ef gh';position:absolute}", base, items));
            out.add(page("flow/positioned" + at, "#c > .s{position:absolute}", base + "position:relative;", "text " + items));
            out.add(page("flow/atoms" + at, "#c > .b{display:inline-block;width:30px}", base, "text one " + items));
            out.add(page("flex/positioned" + at, "#c > .s{position:absolute}", base + "display:flex;position:relative;height:200px;", items));
            out.add(page("grid/positioned" + at, "#c > .s{position:absolute}", base + "display:grid;position:relative;grid-template-columns:60px 1fr;", items));
            out.add(page("grid/column" + at, "", base + "display:grid;grid-auto-flow:column;grid-template-rows:repeat(4,30px);", items));
            out.add(page("grid/subgrid" + at, "#c > .b{display:grid;grid-template-columns:subgrid;grid-column:span 3} #c .b i{display:block;font:14px monospace}",
                    base + "display:grid;grid-template-columns:repeat(3,auto);", items.replace("item 3", "<i>sub</i><i>grid one</i><i>x</i>")));
            for (String box : List.of("", "display:flex;", "display:grid;grid-template-columns:repeat(3,auto);")) {
                out.add(page("fieldset/" + box + at, "fieldset", "", base + box + "border:3px solid;", "<legend>L</legend>" + items));
            }
        }
        return out;
    }

    @Test
    void aChangeOfTheContainerReachesEveryChunk() throws Exception {
        Map<String, Set<String>> samples = PropertySamples.accepted();
        assertTrue(samples.size() > 200, "値の見本が少なすぎる: " + samples.size());
        Set<String> stale = new ConcurrentSkipListSet<>();
        pages().parallelStream().forEach(p -> {
            for (String target : List.of("c", "w")) sweep(p, target, samples, stale);
        });
        assertEquals("", String.join("\n", new TreeSet<>(stale)), "入れ物の値を替えても、古い配置が残る（その値が鍵に無い）");
    }

    private static void sweep(Page p, String target, Map<String, Set<String>> samples, Set<String> stale) {
        SpikeView v = new SpikeView(p.html, 400, 300);
        v.frame();
        HtmlNode n = v.byId(target);
        String was = n.getAttribute("style");
        for (Map.Entry<String, Set<String>> e : samples.entrySet()) {
            if (e.getKey().startsWith("--") || e.getKey().equals("all")) continue;
            int k = 0;
            for (String value : e.getValue()) {
                if (k++ == VALUES) break;
                String decl = e.getKey() + ":" + value;
                n.setAttribute("style", was + decl);
                compare(v, p.name + " #" + target + " " + decl, stale);
            }
            n.setAttribute("style", was);
            compare(v, p.name + " #" + target + " " + e.getKey() + " を戻す", stale);
        }
    }

    private static void compare(SpikeView v, String what, Set<String> stale) {
        List<String> now = SpikeView.dump(v.frame()), fresh = SpikeView.dump(v.scratch());
        for (int i = 0; i < Math.max(now.size(), fresh.size()); i++) {
            String a = i < now.size() ? now.get(i).trim() : "無い", b = i < fresh.size() ? fresh.get(i).trim() : "無い";
            if (a.equals(b)) continue;
            stale.add(what + ": " + a + " ≠ " + b);
            return;
        }
    }
}
