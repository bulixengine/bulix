package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.MotionTestPage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 開始時のスタイルと継いだ値の遷移（BX-329 ④）。
 *
 * <p>直す前: {@code @starting-style} は要素だけが持ち、{@code ::before} は終点へ飛んだ。閉じた {@code details} の中身は、箱を作らないと決める前に
 * 補間の記録へ渡され、閉じている間に始まりのスタイルからの遷移を始めた（開いたときには終わっている・別の時計で始まって止まる）。論理の側は
 * 「変化の後の値が親と同じなら遷移を始めない」と推定し、親の変更で継いだ子と、親と同じ値を明示した子の遷移を落とし、親が遷移で動かす値を継いだ
 * 子は自分の遷移の時間を使わなかった。</p>
 */
class StartingStyleInheritanceTest {
    private static final long T0 = 5_000L;

    @Test
    void pseudoElementStartsFromItsStartingStyle() {
        String css = "#b{display:none}#b.go{display:block}#b::before{content:'';display:block;width:100px;height:4px;background:rgb(255,0,0);"
                + "transition:width 1s linear}@starting-style{#b::before{width:0px}}";
        try (MotionTestPage page = new MotionTestPage(css, "<div id='b'></div>", T0 - 100)) {
            page.el("b").setAttribute("class", "go");
            page.frame(T0);
            assertEquals(0, page.redWidth(2), "始まりのスタイルの幅 0");
            page.frame(T0 + 500);
            assertEquals(50, page.redWidth(2));
            page.frame(T0 + 1_000);
            assertEquals(100, page.redWidth(2));
        }
    }

    @Test
    void closedDetailsContentStartsFromItsStartingStyleOnEveryOpen() {
        String css = "summary{display:none}#c{display:block;width:100px;height:4px;background:rgb(255,0,0);transition:width 1s linear}"
                + "@starting-style{#c{width:0px}}";
        try (MotionTestPage page = new MotionTestPage(css, "<details id='d'><summary>s</summary><div id='c'></div></details>", T0 - 100)) {
            assertEquals(0, page.redWidth(2), "閉じている");
            for (long open : new long[] {T0, T0 + 3_000}) {
                page.el("d").setAttribute("open", "");
                page.frame(open);
                assertEquals(0, page.redWidth(2), "開いた時刻は始まりのスタイル");
                page.frame(open + 500);
                assertEquals(50, page.redWidth(2));
                assertEquals(50f, page.px("c", "width"), 0.01f);
                page.frame(open + 1_000);
                assertEquals(100, page.redWidth(2));
                page.el("d").removeAttribute("open");
                page.frame(open + 2_000);
                assertEquals(0, page.redWidth(2), "閉じた");
            }
        }
    }

    private static final String NEST = "<div id='p'><div id='c'>x</div></div>";

    @Test
    void childInheritingAChangedValueTransitions() {
        try (MotionTestPage page = new MotionTestPage("#p{font-size:10px}#p.go{font-size:20px}#c{transition:font-size 1s linear}", NEST, T0 - 100)) {
            page.el("p").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(20f, page.px("p", "font-size"), 0.01f, "親は遷移しない");
            assertEquals(15f, page.px("c", "font-size"), 0.01f, "継いだ値の変化で子が遷移する");
        }
    }

    @Test
    void childDeclaringTheParentsValueTransitions() {
        try (MotionTestPage page = new MotionTestPage("#p{font-size:20px}#c{font-size:10px;transition:font-size 1s linear}#c.go{font-size:20px}",
                NEST, T0 - 100)) {
            page.el("c").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(15f, page.px("c", "font-size"), 0.01f, "変化の後の値が親と同じでも遷移する");
        }
    }

    @Test
    void childOfATransitioningParentUsesItsOwnTiming() {
        try (MotionTestPage page = new MotionTestPage("#p{font-size:10px;transition:font-size 1s linear}#p.go{font-size:20px}"
                + "#c{transition:font-size 2s linear}", NEST, T0 - 100)) {
            page.el("p").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(15f, page.px("p", "font-size"), 0.01f);
            assertEquals(12.5f, page.px("c", "font-size"), 0.01f, "子は親の遷移を除いた値（20px）へ自分の 2 秒で動く");
            page.frame(T0 + 1_000);
            assertEquals(15f, page.px("c", "font-size"), 0.01f);
            page.frame(T0 + 2_000);
            assertEquals(20f, page.px("c", "font-size"), 0.01f);
        }
    }

    @Test
    void childWithoutATransitionFollowsTheParent() {
        try (MotionTestPage page = new MotionTestPage("#p{font-size:10px;transition:font-size 1s linear}#p.go{font-size:20px}", NEST, T0 - 100)) {
            page.el("p").setAttribute("class", "go");
            page.frame(T0);
            page.frame(T0 + 500);
            assertEquals(15f, page.px("c", "font-size"), 0.01f, "継いだ今の値");
        }
    }
}
