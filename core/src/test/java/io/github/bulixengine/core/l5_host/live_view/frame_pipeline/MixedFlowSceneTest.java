package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 行の混ざる流れのシーンを塊ごとに組んで使い回しても（BX-369）、最初から組んだ絵と同じ。行の中の層（インラインの箱・文字）は座標の原点を持たないので、
 * 塊が下へずれたときの位置と、塊の外の値（{@code ::first-line}・{@code text-overflow} の持ち主の書式）・行の中の箱が置く流れの外の箱を見る。
 */
class MixedFlowSceneTest {
    private static final int W = 300, H = 400;
    private static final MutationScenario.NoDraw NONE = new MutationScenario.NoDraw();

    private static StandaloneHost open(String html) {
        StandaloneHost v = new StandaloneHost("<style>body{margin:0;font:12px monospace} p{margin:3px 0}</style>" + html, W, H, FontResolver.FALLBACK);
        v.clock(new Clock.Manual());
        v.frame(10_000, NONE, true);
        return v;
    }

    /** 今の絵が、記憶の無い新しい経路の絵と同じ。 */
    private static void check(StandaloneHost v, String what) {
        assertEquals(V3Fresh.displayList(v.ui()), TestItems.of(v.ui()), what);
    }

    private static String rows(int n) {
        StringBuilder b = new StringBuilder("頭の文字<div id=first>one</div>");
        for (int i = 0; i < n; i++) {
            b.append(switch (i % 5) {
                case 0 -> "<p id=n" + i + ">段落 " + i + "</p>";
                case 1 -> "文字 <span id=n" + i + ">in " + i + "</span> 後";
                case 2 -> "<div id=n" + i + " style='float:left;width:20px;height:18px'></div>";
                case 3 -> "<span id=n" + i + ">前<div>中 " + i + "</div>後</span>";
                default -> "<div id=n" + i + ">箱 " + i + "</div>";
            });
        }
        return b.toString();
    }

    @Test
    void theChunksBelowAChangedRowMoveWithTheirText() {
        try (StandaloneHost v = open("<div id=c>" + rows(100) + "</div>")) {
            int all = v.ui().v3().emitter().builtLayers();
            HtmlElement first = (HtmlElement) v.document().getElementById("first");
            long t = 10_000;
            for (String style : new String[]{"height:40px", "height:7px", "display:none", "", "margin-bottom:-6px", "float:left"}) {
                first.setAttribute("style", style);
                v.frame(t += 16, NONE, true);
                check(v, style);
                assertTrue(v.ui().v3().emitter().builtLayers() < all / 2, style + ": 組んだ層 " + v.ui().v3().emitter().builtLayers() + " / " + all);
            }
            // 塊の途中（原点が 0 でない）の行の中の文字に当たる
            var r = v.document().getElementById("n26").getBoundingClientRect();
            SceneHit h = SceneHitTest.hitTest(v.ui().scene(), v.ui().hitTestContext(), r.getX() + 3, r.getY() + r.getHeight() / 2);
            assertEquals("in 26", h.text());
        }
    }

    /** 行の持ち主の書式は塊の鍵に載らないものがある: 切った行の末の文字列（{@code text-overflow}）と {@code ::first-line}。 */
    @Test
    void theOwnersStyleReachesTheReusedLines() {
        try (StandaloneHost v = open("<style>#c{width:60px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis} #c.b{color:red;background:#ddd} #c.f::first-line{color:lime}"
                + "</style><div id=c>とても長い文字の行です" + "<p>段落の長い文字の行</p>後ろの長い文字の行".repeat(40) + "</div>")) {
            long t = 10_000;
            for (String c : new String[]{"b", "", "f", "b f", "b", ""}) {
                ((HtmlElement) v.document().getElementById("c")).setAttribute("class", c);
                v.frame(t += 16, NONE, true);
                check(v, "class=" + c);
            }
        }
    }

    /** 行の中の箱が包含ブロックになる流れの外の箱は、塊の中の、その箱の子に置く。 */
    @Test
    void outOfFlowBoxesInsideInlinesFollowTheirChunk() {
        String abs = "<i id=a style='position:absolute;top:2px;left:4px;width:9px;height:9px;background:red'></i>";
        for (String body : new String[]{
                "<span id=s style='position:relative'>行 " + abs + " 後</span>",
                "<span id=s style='position:relative'>" + abs + "</span>",
                "<span id=s style='position:relative'><b>深い " + abs + "</b></span><div>次</div>",
                "<span id=s style='position:relative;z-index:1'>前<div>中" + abs + "</div>後</span>",
                "<div style='display:contents'><span id=s style='position:relative'>行" + abs + "</span></div>",
                "<b><div style='position:relative'>" + abs + "</div></b>"}) {
            try (StandaloneHost v = open("<div id=c>" + rows(45) + body + rows(5) + "</div>")) {
                check(v, body);
                long t = 10_000;
                for (String style : new String[]{"height:30px", "display:none", ""}) {
                    ((HtmlElement) v.document().getElementById("first")).setAttribute("style", style);
                    v.frame(t += 16, NONE, true);
                    check(v, style + " " + body);
                }
                ((HtmlElement) v.document().getElementById("a")).setAttribute("style", "position:absolute;top:8px;left:1px;width:5px;height:9px;background:blue");
                v.frame(t += 16, NONE, true);
                check(v, "動かした " + body);
            }
        }
    }

    /** ブロックで終わるインラインは次の行に箱を持たない（{@code getBoundingClientRect} はブロックの分だけ。Chrome と同じ）。 */
    @Test
    void aSplitInlineEndingInABlockHasNoBoxOnTheNextLine() {
        try (StandaloneHost v = open("<div><span id=s><div style='height:12px'></div></span><i id=k>next</i></div>")) {
            assertEquals(12, v.document().getElementById("s").getBoundingClientRect().getHeight(), 0.01);
            assertEquals(12, v.document().getElementById("k").getBoundingClientRect().getY(), 3);
        }
    }

    /** 前の塊の最後の中身（行かブロック）は塊の外の事実なので、前の塊の末にブロックを足すと、次の塊の頭の流れの外の箱の静的位置の決まりが変わる。 */
    @Test
    void aBlockAddedToTheChunkBeforeChangesTheStaticPositionBesideAFloat() {
        String two = "<span id=a style='position:absolute;width:6px;height:6px;background:red'></span><div style='float:left;width:30px;height:9px'></div>";
        try (StandaloneHost v = open("<div id=c>" + "<p>行</p>".repeat(20) + "文字" + "<a><div>行</div></a> ".repeat(60) + "<b id=b><div>行</div></b>" + two + "<p>末</p></div>")) {
            HtmlElement c = (HtmlElement) v.document().getElementById("c"), d = (HtmlElement) v.document().createElement("div");
            assertEquals(30, v.document().getElementById("a").getBoundingClientRect().getX(), "行の中身の後ろ: 行の続きの中で float を避ける");
            c.insertBefore(d, v.document().getElementById("a"));
            v.frame(10_016, NONE, true);
            assertEquals(0, v.document().getElementById("a").getBoundingClientRect().getX(), "ブロックの後ろ: 行の外");
            check(v, "足した");
            c.removeChild(d);
            v.frame(10_032, NONE, true);
            assertEquals(30, v.document().getElementById("a").getBoundingClientRect().getX(), "戻した");
        }
    }

    /** 描画される legend も塊の外の事実: 前の塊に legend を足すと、後ろの塊の legend は流れの中の普通の子に戻る。 */
    @Test
    void anEarlierLegendPutsTheOldOneBackIntoTheFlow() {
        try (StandaloneHost v = open("<fieldset id=f>" + "<p>行</p>".repeat(50) + "<legend id=a>題</legend><p id=z>末</p></fieldset>")) {
            HtmlElement f = (HtmlElement) v.document().getElementById("f"), d = (HtmlElement) v.document().createElement("legend");
            d.setTextContent("新");
            f.insertBefore(d, f.getFirstChild());
            v.frame(10_016, NONE, true);
            check(v, "足した");
            assertTrue(v.document().getElementById("a").getBoundingClientRect().getY() > 100, "古い legend は 50 行の後ろ");
            f.removeChild(d);
            v.frame(10_032, NONE, true);
            check(v, "戻した");
        }
    }

    /** 乱数の編集（文字・書式・追加・削除）の後も、絵は最初から組んだものと同じ。 */
    @Test
    void randomEditsMatchAFreshScene() {
        String[] styles = {"", "float:left", "display:contents", "display:inline", "display:block", "position:relative;left:3px", "opacity:.5", "margin:9px 0",
                "position:absolute", "overflow:hidden", "clear:both", "display:none", "background:#cdf"};
        for (int seed = 0; seed < 12; seed++) {
            Random r = new Random(seed);
            try (StandaloneHost v = open("<div id=c style='" + (seed % 3 == 0 ? "columns:2" : seed % 3 == 1 ? "border:2px solid;padding:3px" : "") + "'>" + rows(90) + "</div>")) {
                long t = 10_000;
                List<String> done = new ArrayList<>();
                for (int k = 0; k < 25; k++) {
                    HtmlElement e = (HtmlElement) v.document().getElementById("n" + r.nextInt(90));
                    if (e == null) continue;
                    switch (r.nextInt(4)) {
                        case 0 -> e.setTextContent("編集 " + k);
                        case 1 -> e.setAttribute("style", styles[r.nextInt(styles.length)]);
                        case 2 -> ((HtmlNode) e.getParentNode()).removeChild(e);
                        default -> {
                            HtmlElement d = (HtmlElement) v.document().createElement(r.nextBoolean() ? "div" : "span");
                            d.setTextContent("新 " + k);
                            ((HtmlNode) e.getParentNode()).insertBefore(d, e);
                        }
                    }
                    done.add(String.valueOf(e.getAttribute("id")));
                    v.frame(t += 16, NONE, true);
                    check(v, "種 " + seed + " 手 " + k + " " + done);
                }
            }
        }
    }
}
