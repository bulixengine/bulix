package io.github.bulixengine.whole_page.incremental_vs_full;

import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-267: 子の並びが変わった親で、箱の木は変わった所から兄弟の位置を読む規則が届く子だけを解き直す（{@code SiblingWindow}）。届く範囲を
 * 狭く見積もると、窓から離れた子の一致が古いまま残る。規則の種類（{@code +} の連なり・{@code ~}・前から / 後ろから数える {@code An+B}・
 * 型と {@code of S} で数える位置・{@code :not()}・{@code :is()} の中・子孫に及ぶ規則）を乱数で組み、1 フレームに 1〜3 手の挿入・削除・
 * 移動・置き換え（文字の節を含む）を重ねて、毎フレーム最初から作った面（{@link FrameOracle}）と比べる。
 */
class SiblingWindowOracleTest {
    /** 規則の左側（主語は {@code .r} の行。子孫に及ぶ規則は行の中の {@code i}）。 */
    private static final String[] SELECTORS = {
            ".r + .r", ".r + .r + .r", ".r ~ .r.k", ".k ~ .r", ".r:first-child", ".r:last-child", ".r:only-child",
            ".r:nth-child(3)", ".r:nth-child(-n+3)", ".r:nth-child(2n+1)", ".r:nth-child(n+4)", ".r:nth-child(3n+2)",
            ".r:nth-last-child(2)", ".r:nth-last-child(-n+2)", ".r:nth-last-child(3n)", ".r:nth-last-child(n+3)",
            "p.r:nth-of-type(2)", "p.r:nth-last-of-type(2)", "div.r:first-of-type", ".r:nth-child(2 of .k)", ".r:nth-last-child(1 of .k)",
            ".r:first-child + .r", ".r:nth-child(2) + .r + .r", ".r:not(:first-child)", ":is(.r + .r) + .r", ".r:nth-last-child(2) + .r",
            ".k + .r:last-child", ".r:nth-child(n+2):nth-child(-n+4)", ".r:not(:nth-last-child(-n+2))", ".r:is(:nth-child(4)) + .r",
            ".r + .r i", ".r:first-child + .r i", ".r:nth-child(-n+2) i", ".r:nth-last-child(2) i", ".r ~ .k i",
    };
    private static final String[] PROPERTIES = {"margin-left", "padding-left", "margin-top", "padding-top", "width"};

    @Test
    void positionalRulesStayCorrectUnderRandomChildListChanges() {
        for (int seed = 1; seed <= 60; seed++) {
            Random rnd = new Random(seed);
            StringBuilder css = new StringBuilder(".r{display:block;height:6px;margin:1px} .r i{display:inline-block;width:2px;height:2px} ");
            for (int k = 0, rules = 2 + rnd.nextInt(3); k < rules; k++) {
                String sel = SELECTORS[rnd.nextInt(SELECTORS.length)];
                String prop = sel.endsWith(" i") ? "width" : PROPERTIES[rnd.nextInt(PROPERTIES.length)];
                css.append(sel).append(" { ").append(prop).append(": ").append(prop.equals("width") ? 40 + 7 * k : 3 + 4 * k).append("px } ");
            }
            StringBuilder html = new StringBuilder("<style>").append(css).append("</style><div id=pre>pre</div><div id=list>");
            for (int i = 0, n = 6 + rnd.nextInt(30); i < n; i++) {
                html.append(rnd.nextInt(4) == 0 ? "<p class='r k'><i></i></p>" : "<div class=r><i></i></div>");
                if (rnd.nextInt(5) == 0) html.append("t");
            }
            html.append("</div><div id=post>post</div>");
            try (StandaloneHost v = new StandaloneHost(html.toString(), 420, 900, FontResolver.FALLBACK)) {
                v.ui().flushInvalidation();
                HtmlNode list = v.root().getNodeById("list");
                for (int frame = 0; frame < 8; frame++) {
                    StringBuilder ops = new StringBuilder();
                    for (int m = 0, moves = 1 + rnd.nextInt(3); m < moves; m++) ops.append(mutate(list, rnd)).append(' ');
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), "seed " + seed + " frame " + frame + " " + css + "/ " + ops);
                }
            }
        }
    }

    /** 子の並びへの 1 手（挿入・削除・移動・置き換え。位置は先頭・末尾・中ほどのどこでも）。 */
    private static String mutate(HtmlNode list, Random rnd) {
        List<HtmlNode> kids = list.children();
        int n = kids.size();
        int op = n < 3 ? 0 : rnd.nextInt(4);
        int at = rnd.nextInt(n + 1);
        HtmlNode anchor = at < n ? kids.get(at) : null;
        switch (op) {
            case 0 -> {
                HtmlNode added = row(rnd);
                list.insertBefore(added, anchor);
                return "insert@" + at;
            }
            case 1 -> {
                int victim = Math.min(at, n - 1);
                list.removeChild(kids.get(victim));
                return "remove@" + victim;
            }
            case 2 -> {
                HtmlNode moved = kids.get(rnd.nextInt(n));
                if (moved == anchor) return "move-none";
                list.insertBefore(moved, anchor);
                return "move->" + at;
            }
            default -> {
                int victim = Math.min(at, n - 1);
                list.replaceChild(row(rnd), kids.get(victim));
                return "replace@" + victim;
            }
        }
    }

    private static HtmlNode row(Random rnd) {
        int kind = rnd.nextInt(6);
        if (kind == 0) return new HtmlText("t");
        HtmlElement e = HtmlElement.create(kind == 1 ? "p" : "div");
        e.setAttribute("class", kind <= 2 ? "r k" : "r");
        e.appendChild(HtmlElement.create("i"));
        return e;
    }
}
