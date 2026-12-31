package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-323B の 4: {@code @keyframes} の段に書いた {@code animation-timing-function} は、その段から、同じプロパティを宣言した次の段までの緩急になる
 * （CSS Animations 1 §4.3）。書かない段は要素の緩急で進む。論理の側が動かすプロパティ（{@code width} ほか）と、描画の側のチャネル
 * （不透明度・変形・色）が同じ規則で進むことを、同じ時刻の値で確かめる。
 *
 * <p>何が壊れていたか: 段の緩急を捨て、要素の緩急で全区間を進めた。{@code steps()}・{@code linear()} は {@code ease} の曲線で進んだ。描画の側は、
 * チャネルを宣言しない段を既定の値（不透明度 1・要素の色）で間に入れた。</p>
 */
class KeyframeEasingTest {
    private static final String BOX = "#b{height:20px;background:rgb(0,0,0);";

    private static MotionTestPage page(String keyframes, String own) {
        return new MotionTestPage("@keyframes k{" + keyframes + "}" + BOX + own + "}", "<div id='b'></div>", 1_000);
    }

    private static float opacity(MotionTestPage p) {
        return Float.parseFloat(p.computed("b", "opacity"));
    }

    /** {@code matrix(a, b, c, d, tx, ty)} の横の移動。 */
    private static float translateX(MotionTestPage p) {
        String t = p.computed("b", "transform");
        return Float.parseFloat(t.substring(t.indexOf('(') + 1, t.indexOf(')')).split(",")[4].trim());
    }

    /** 前の半分は linear、後ろの半分は step-end。要素の緩急（ease-in）は、書いた区間には使わない。 */
    @Test
    void eachIntervalUsesTheEasingOfTheKeyframeItStartsFrom() {
        String frames = "0%{width:0px;opacity:0;transform:translateX(0px);animation-timing-function:linear}"
                + "50%{width:100px;opacity:.5;transform:translateX(100px);animation-timing-function:step-end}"
                + "100%{width:200px;opacity:1;transform:translateX(200px)}";
        try (MotionTestPage p = page(frames, "animation:k 1s ease-in")) {
            p.frame(1_250);
            assertEquals(50f, p.px("b", "width"), 0.1f, "論理の側: 前の半分は linear");
            assertEquals(0.25f, opacity(p), 0.005f, "不透明度");
            assertEquals(50f, translateX(p), 0.1f, "変形");
            p.frame(1_900);
            assertEquals(100f, p.px("b", "width"), 0.1f, "論理の側: 後ろの半分は step-end なので 50% の値のまま");
            assertEquals(0.5f, opacity(p), 0.005f, "不透明度");
            assertEquals(100f, translateX(p), 0.1f, "変形");
        }
    }

    /** 緩急を書かない段は要素の緩急で進む。暗黙の 0% の段も同じ。100% に書いた緩急はどの区間にも使わない。 */
    @Test
    void intervalsWithoutTheirOwnEasingUseTheElements() {
        try (MotionTestPage p = page("50%{width:100px;opacity:.5}100%{width:200px;opacity:0;animation-timing-function:step-start}",
                "width:0px;opacity:1;animation:k 1s linear")) {
            p.frame(1_250);
            assertEquals(50f, p.px("b", "width"), 0.1f);
            assertEquals(0.75f, opacity(p), 0.005f);
            p.frame(1_750);
            assertEquals(150f, p.px("b", "width"), 0.1f);
            assertEquals(0.25f, opacity(p), 0.005f);
        }
    }

    /** 区間はプロパティごと: 途中の段が宣言しないプロパティは、その段の緩急も値も受けずに前の段から次の段まで進む。 */
    @Test
    void keyframesThatDoNotDeclareAPropertyDoNotSplitItsInterval() {
        String frames = "0%{opacity:0;color:rgb(0,0,0);width:0px}"
                + "50%{color:rgb(100,0,0);animation-timing-function:step-end}"
                + "100%{opacity:.4;color:rgb(200,0,0);width:200px}";
        try (MotionTestPage p = page(frames, "animation:k 1s linear")) {
            p.frame(1_500);
            assertEquals(0.2f, opacity(p), 0.005f, "色だけの段は不透明度を 1 にしない");
            assertEquals(100f, p.px("b", "width"), 0.1f);
            assertEquals("rgb(100, 0, 0)", p.computed("b", "color"));
            p.frame(1_750);
            assertEquals(0.3f, opacity(p), 0.005f, "色の段の step-end は不透明度に効かない");
            assertEquals(150f, p.px("b", "width"), 0.1f);
            assertEquals("rgb(100, 0, 0)", p.computed("b", "color"), "色は step-end で止まる");
        }
    }

    /** {@code steps()} は段で進む（要素に書いても段に書いても）。{@code jump-*} の 4 通りと既定（{@code jump-end}）。 */
    @Test
    void stepsJump() {
        String[][] cases = { // 緩急, 30% の時点の進み（4 段）
                {"steps(4)", "0.25"}, {"steps(4, end)", "0.25"}, {"steps(4, jump-end)", "0.25"},
                {"steps(4, start)", "0.5"}, {"steps(4, jump-start)", "0.5"},
                {"steps(4, jump-none)", "0.33333"}, {"steps(4, jump-both)", "0.4"},
                {"step-start", "1"}, {"step-end", "0"},
        };
        for (String[] c : cases) {
            float at = Float.parseFloat(c[1]);
            try (MotionTestPage p = page("from{width:0px;opacity:0}to{width:100px;opacity:1}", "animation:k 1s " + c[0]);
                 MotionTestPage q = page("from{width:0px;opacity:0;animation-timing-function:" + c[0] + "}to{width:100px;opacity:1}",
                         "animation:k 1s linear")) {
                p.frame(1_300);
                q.frame(1_300);
                assertEquals(100f * at, p.px("b", "width"), 0.1f, c[0]);
                assertEquals(at, opacity(p), 0.005f, c[0]);
                assertEquals(100f * at, q.px("b", "width"), 0.1f, "段に書いた " + c[0]);
                assertEquals(at, opacity(q), 0.005f, "段に書いた " + c[0]);
            }
        }
    }

    /** {@code linear()} は点を結ぶ折れ線（CSS Easing 2 §2.2。位置を省いた点は前後の間を等分する）。 */
    @Test
    void linearFollowsItsPoints() {
        String[][] cases = { // 緩急, 25% の時点の進み, 75% の時点の進み
                {"linear(0, 1)", "0.25", "0.75"},
                {"linear(0, 0.2, 1)", "0.1", "0.6"},
                {"linear(0, 0.8 25%, 1)", "0.8", "0.93333"},
                {"linear(0, 0.5 20% 80%, 1)", "0.5", "0.5"},
        };
        for (String[] c : cases) {
            try (MotionTestPage p = page("from{width:0px;opacity:0}to{width:100px;opacity:1}", "animation:k 1s " + c[0])) {
                p.frame(1_250);
                assertEquals(100f * Float.parseFloat(c[1]), p.px("b", "width"), 0.1f, c[0]);
                p.frame(1_750);
                assertEquals(100f * Float.parseFloat(c[2]), p.px("b", "width"), 0.1f, c[0]);
                assertEquals(Float.parseFloat(c[2]), opacity(p), 0.005f, c[0]);
            }
        }
    }

    /** 遷移の緩急も同じ値の型を読む。 */
    @Test
    void transitionsUseStepsToo() {
        try (MotionTestPage p = new MotionTestPage(BOX + "width:0px;opacity:0;transition:all 1s steps(2, start)}", "<div id='b'></div>", 1_000)) {
            p.el("b").setAttribute("style", "width:100px;opacity:1");
            p.frame(1_100);
            p.frame(1_400);
            assertEquals(50f, p.px("b", "width"), 0.1f);
            assertEquals(0.5f, opacity(p), 0.005f);
            p.frame(1_700);
            assertEquals(100f, p.px("b", "width"), 0.1f);
            assertEquals(1f, opacity(p), 0.005f);
        }
    }

    /** 逆向きに回る間も、区間の緩急は段の側から見た向きのまま（進みだけが戻る）。 */
    @Test
    void reversedIterationsRunTheSameCurveBackwards() {
        String frames = "0%{width:0px;opacity:0;animation-timing-function:step-end}50%{width:100px;opacity:.5;animation-timing-function:linear}"
                + "100%{width:200px;opacity:1}";
        try (MotionTestPage p = page(frames, "animation:k 1s ease reverse")) {
            p.frame(1_250); // 進み 75%
            assertEquals(150f, p.px("b", "width"), 0.1f);
            assertEquals(0.75f, opacity(p), 0.005f);
            p.frame(1_750); // 進み 25%
            assertEquals(0f, p.px("b", "width"), 0.1f);
            assertEquals(0f, opacity(p), 0.005f);
        }
    }
}
