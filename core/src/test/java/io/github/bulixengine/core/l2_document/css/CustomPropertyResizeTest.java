package io.github.bulixengine.core.l2_document.css;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

/**
 * BX-369: ビューポートの単位を値に持つ {@code --*} と、ビューの大きさの変更。大きさが変わったときに解き直すのは、単位を使った値を持つ要素だけで、
 * {@code --*} を継いだだけの要素は解き直さない。使った要素は、{@code var()} の先・登録した {@code --*}（算出で px になる）・初期値・書体の
 * 大きさ・疑似要素・補間の値のどこから来ても、新しい大きさに従う。
 */
class CustomPropertyResizeTest {
    private static final String CSS = """
            <style>
            @property --len { syntax: '<length>'; inherits: true; initial-value: 0px }
            @property --own { syntax: '<length>'; inherits: false; initial-value: 0px }
            @keyframes grow { to { width: var(--gap) } }
            :root { --gap: 10vw; --twice: calc(var(--gap) * 2); --len: 20vw; --c: #333 }
            div { height: 10px }
            #plain { width: 100px; color: var(--c) }
            #used { width: var(--gap) }
            #chained { width: var(--twice) }
            #registered { width: var(--len) }
            #own { --own: 30vw; width: var(--own) }
            #fallback { width: var(--none, 5vw) }
            #font { font-size: var(--gap); width: 1em }
            #pseudo::before { content: 'x'; display: block; width: var(--gap); height: 3px }
            #kept { animation: grow 1ms forwards }
            #rebound { --gap: 40px; width: var(--gap) }
            </style>""";
    private static final String[] IDS = {"plain", "used", "chained", "registered", "own", "fallback", "font", "pseudo", "rebound", "inline", "deep"};

    @Test
    void everyWayOfUsingAViewportUnitFollowsTheNewSize() {
        StringBuilder body = new StringBuilder(CSS);
        for (String id : IDS) {
            body.append("<div id=").append(id).append(id.equals("inline") ? " style='width:var(--gap)'" : "")
                    .append(id.equals("deep") ? "><div><div style='width:var(--len)'>x</div></div></div>" : ">x</div>");
        }
        try (StandaloneHost v = new StandaloneHost(body.toString(), 800, 600, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            v.frame(t += 1_000, none, true);
            for (int w : new int[]{800, 600, 1000, 640}) {
                v.resize(w, 600);
                for (int i = 0; i < 3; i++) v.frame(t += 1_000, none, true);
                String[][] expected = {{"used", ".1"}, {"chained", ".2"}, {"registered", ".2"}, {"own", ".3"}, {"fallback", ".05"},
                        {"font", ".1"}, {"inline", ".1"}};
                for (String[] e : expected) {
                    assertEquals(w * Double.parseDouble(e[1]), v.document().getElementById(e[0]).getBoundingClientRect().getWidth(), 0.51, e[0] + " 幅 " + w);
                }
                assertNull(FrameOracle.firstDifference(v), "幅 " + w);
            }
        }
    }

    /** 終わって値を保つアニメーションの値が {@code var()} で単位を使っても、新しい大きさに従う（最初から作る面は動きが始まったばかりなので比べない）。 */
    @Test
    void aFinishedAnimationFollowsTheNewSize() {
        try (StandaloneHost v = new StandaloneHost(CSS + "<div id=kept>x</div>", 800, 600, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            v.frame(t += 1_000, none, true);
            for (int w : new int[]{800, 600, 1000}) {
                v.resize(w, 600);
                for (int i = 0; i < 3; i++) v.frame(t += 1_000, none, true);
                assertEquals(w * .1, v.document().getElementById("kept").getBoundingClientRect().getWidth(), 0.51, "幅 " + w);
            }
        }
    }

    /** 登録した {@code --*} は算出で px になり、値に単位が残らない。ほかに単位を使う値の無い文書でも、宣言した要素が新しい大きさで解き直される。 */
    @Test
    void aRegisteredLengthAloneFollowsTheNewSize() {
        String html = "<style>@property --own { syntax: '<length>'; inherits: true; initial-value: 0px } #o { --own: 30vw } #w { width: var(--own); height: 9px }"
                + "</style><div id=o><div id=w>x</div></div>";
        try (StandaloneHost v = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK)) {
            v.clock(new Clock.Manual());
            var none = new MutationScenario.NoDraw();
            long t = 10_000;
            v.frame(t, none, true);
            for (int w : new int[]{600, 1000}) {
                v.resize(w, 600);
                for (int i = 0; i < 3; i++) v.frame(t += 1_000, none, true);
                assertEquals(w * .3, v.document().getElementById("w").getBoundingClientRect().getWidth(), 0.51, "幅 " + w);
            }
        }
    }
}
