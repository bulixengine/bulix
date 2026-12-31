package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 複合値（影・{@code drop-shadow()}・{@code clip-path}）の遷移が、始点・途中・終点で有効な値を保ち描かれ続ける（BX-329 ③）。
 *
 * <p>直す前: 補間が {@code drop-shadow()} に広がりを足した 4 つの長さを書き、フィルタ全体が無効になって途中の影が消えた。文字の影も 4 つの長さを
 * 書いた。片側だけが影の色を省いた組・{@code calc()} の長さの影・片側だけが {@code round} を持つ {@code inset()} は補間せず切り替わった。</p>
 */
class CompoundTransitionTest {
    private static final long T0 = 5_000L;
    private static final String BOX = "#b{margin:20px;width:40px;height:20px;background:rgb(0,0,255)}";

    private static MotionTestPage start(String css) {
        MotionTestPage page = new MotionTestPage(BOX + css, "<div id='b'>x</div>", T0 - 100);
        page.el("b").setAttribute("class", "go");
        page.frame(T0);
        return page;
    }

    @Test
    void dropShadowStaysDrawnThroughoutTheTransition() {
        try (MotionTestPage page = start("#b{filter:none;transition:filter 1s linear}#b.go{filter:drop-shadow(10px 10px 0 rgb(255,0,0))}")) {
            assertEquals(0xFFFFFF, page.rgb(61, 41), "始点は影なし");
            for (long t : new long[] {250, 500, 750}) {
                page.frame(T0 + t);
                String filter = page.computed("b", "filter");
                assertTrue(filter.matches("drop-shadow\\([0-9.]+px [0-9.]+px 0px rgba\\(255, 0, 0, [0-9.]+\\)\\)"), "長さ 3 つと色の drop-shadow: " + filter);
                int c = page.rgb(61, 41);
                assertTrue(((c >> 16) & 0xFF) == 0xFF && (c & 0xFF) < 0xFF, t + " ms で影が描かれている: " + Integer.toHexString(c));
            }
            page.frame(T0 + 1_000);
            assertEquals(0xFF0000, page.rgb(65, 45), "終点の影");
        }
    }

    @Test
    void textShadowKeepsThreeLengthsAndInterpolatesAnOmittedColorFromTheElementColor() {
        try (MotionTestPage page = start("#b{color:rgb(0,0,0);text-shadow:0px 0px red;transition:text-shadow 1s linear}"
                + "#b.go{text-shadow:4px 4px 2px}")) {
            page.frame(T0 + 500);
            assertEquals("2px 2px 1px #800000", page.computed("b", "text-shadow"), "赤 → 要素の色（黒）の中間。広がりは書かない");
            page.frame(T0 + 1_000);
            assertEquals("4px 4px 2px", page.computed("b", "text-shadow"));
        }
    }

    @Test
    void shadowLengthsWrittenWithCalcInterpolate() {
        try (MotionTestPage page = start("#b{box-shadow:0px 0px rgb(255,0,0);transition:box-shadow 1s linear}"
                + "#b.go{box-shadow:calc(2px + 2px) 4px rgb(0,0,255)}")) {
            page.frame(T0 + 500);
            assertEquals("2px 2px 0px 0px #800080", page.computed("b", "box-shadow"));
        }
    }

    @Test
    void insetWithoutRoundInterpolatesAgainstARoundedInset() {
        try (MotionTestPage page = start("#b{clip-path:inset(0px);transition:clip-path 1s linear}#b.go{clip-path:inset(10px round 4px)}")) {
            page.frame(T0 + 500);
            assertEquals("inset(5px 5px 5px 5px round 2px)", page.computed("b", "clip-path"));
            assertEquals(0x0000FF, page.rgb(20 + 7, 20 + 10), "内側へ 5px だけ切る（切り替えなら 10px で白）");
            assertNotEquals(0x0000FF, page.rgb(20 + 3, 20 + 10));
        }
    }
}
