package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 文字色が補間で動いている間、{@code currentcolor} を使う値（枠・影・色の関数）も同じ時刻の色で描かれ、同じ時刻の算出値を答える（BX-329 ④）。
 *
 * <p>直す前: 文字色の補間は描画の側のチャネルだけが持ち、論理の側の算出値の {@code currentcolor} は目標の色で解かれたので、枠・影・
 * {@code color-mix()} は始めから終点の色で描かれた（文字だけが動いた）。</p>
 */
class CurrentColorMotionTest {
    private static final long T0 = 5_000L;
    /** 枠 4px の箱（20,20 から）。枠の画素は (21, 30)。 */
    private static final String BOX = "#b{margin:20px;width:40px;height:20px;color:rgb(0,0,0);border:4px solid currentcolor}";

    private static int red(int rgb) {
        return (rgb >> 16) & 0xFF;
    }

    @Test
    void borderAndShadowFollowTheColorTransition() {
        try (MotionTestPage page = new MotionTestPage(BOX + "#b{box-shadow:8px 8px 0 currentcolor;transition:color 1s linear}"
                + "#b.go{color:rgb(200,0,0)}", "<div id='b'></div>", T0 - 100)) {
            page.el("b").setAttribute("class", "go");
            page.frame(T0);
            assertEquals(0x000000, page.rgb(21, 30), "始点は黒");
            page.frame(T0 + 500);
            assertEquals("rgb(100, 0, 0)", page.computed("b", "color"));
            assertEquals("rgb(100, 0, 0)", page.computed("b", "border-top-color"), "算出値は同じ時刻の文字色");
            assertEquals(100, red(page.rgb(21, 30)), 1, "枠の画素");
            assertEquals(100, red(page.rgb(20 + 48 + 4, 20 + 28 + 4)), 1, "影の画素");
            page.frame(T0 + 1_000);
            assertEquals(0xC80000, page.rgb(21, 30));
            assertEquals("rgb(200, 0, 0)", page.computed("b", "border-top-color"));
        }
    }

    @Test
    void colorFunctionsResolveCurrentColorAtTheSameTime() {
        try (MotionTestPage page = new MotionTestPage(BOX + "#b{border-color:color-mix(in srgb, currentcolor 50%, rgb(0,0,200));"
                + "transition:color 1s linear}#b.go{color:rgb(200,0,0)}", "<div id='b'></div>", T0 - 100)) {
            page.el("b").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            int c = page.rgb(21, 30);
            assertEquals(50, red(c), 1, "混色の半分は 100 の半分: " + Integer.toHexString(c));
            assertEquals(100, c & 0xFF, 1);
        }
    }

    @Test
    void childBorderFollowsAnInheritedColorTransition() {
        try (MotionTestPage page = new MotionTestPage(BOX + "#p{color:rgb(0,0,0);transition:color 1s linear}#p.go{color:rgb(200,0,0)}#b{color:inherit}",
                "<div id='p'><div id='b'></div></div>", T0 - 100)) {
            page.el("p").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(100, red(page.rgb(21, 30)), 1, "子の枠は継いだ動いている色");
            assertEquals("rgb(100, 0, 0)", page.computed("b", "border-top-color"));
            page.frame(T0 + 1_000);
            assertEquals(0xC80000, page.rgb(21, 30));
        }
    }

    @Test
    void keyframedColorDrivesCurrentColorBorders() {
        try (MotionTestPage page = new MotionTestPage(BOX + "@keyframes k{from{color:rgb(0,0,0)}to{color:rgb(200,0,0)}}#b.go{animation:k 1s linear}",
                "<div id='b'></div>", T0 - 100)) {
            page.el("b").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(100, red(page.rgb(21, 30)), 1);
            page.frame(T0 + 1_100);
            assertEquals(0x000000, page.rgb(21, 30), "終わって元の色");
        }
    }

    @Test
    void elementsWithoutVisibleCurrentColorAreNotRestyledEveryFrame() {
        try (MotionTestPage page = new MotionTestPage("#b{color:rgb(0,0,0);transition:color 1s linear}#b.go{color:rgb(200,0,0)}",
                "<div id='b'>x</div>", T0 - 100)) {
            page.el("b").setAttribute("class", "go");
            page.frame(T0);
            var animator = page.view.ui().interactionState().animator();
            assertTrue(animator.advance(T0 + 500).isEmpty(), "文字色だけの遷移は描画の側が動かす（論理の側は解き直さない）");
            assertTrue(!animator.isRunning(T0 + 500));
        }
    }
}
