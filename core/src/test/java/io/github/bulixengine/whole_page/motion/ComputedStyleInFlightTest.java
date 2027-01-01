package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.dom.Element;
import org.junit.jupiter.api.Test;

/**
 * {@code getComputedStyle} は補間の途中の値を返す（CSS Animations 1 §3・CSS Transitions 1 §2）: 描画の側で補間するプロパティ（変形・不透明度）も、
 * 境界の矩形と同じ時刻の値になる。{@code animation-*} は一括指定から求める。時刻は {@code frame(nowMs)} だけで進む。
 */
class ComputedStyleInFlightTest {

    private static final String PAGE = "<html><head><style>"
            + "body{margin:0} #b{width:100px;height:100px;background:#333}"
            + "#b.go{animation:grow 1000ms linear} @keyframes grow{from{transform:scale(1)} to{transform:scale(2)}}"
            + "#f{width:10px;height:10px;opacity:1;transition:opacity 1000ms linear} #f.off{opacity:0}"
            + "</style></head><body><div id=\"b\"></div><div id=\"f\"></div></body></html>";

    /** キーフレームの途中の変形は matrix(…) で返り、終われば止まった値に戻る。境界の矩形も同じ時刻の大きさ。 */
    @Test
    void aKeyframeAnimationShowsItsTransformInFlight() {
        try (View s = BulixEngine.html(PAGE).size(400, 300).manualTime().build()) {
            Element b = s.window().getDocument().getElementById("b");
            s.frame(0, true);
            String rest = s.window().getComputedStyle(b).getPropertyValue("transform");
            assertEquals("none", s.window().getComputedStyle(b).getPropertyValue("animation-name"));
            b.setAttribute("class", "go");
            s.frame(100, false); // スタイルが変わった後の最初のフレームで始まる
            assertEquals("grow", s.window().getComputedStyle(b).getPropertyValue("animation-name"));
            assertEquals("1s", s.window().getComputedStyle(b).getPropertyValue("animation-duration"));
            assertEquals("linear", s.window().getComputedStyle(b).getPropertyValue("animation-timing-function"));
            assertEquals("matrix(1, 0, 0, 1, 0, 0)", s.window().getComputedStyle(b).getPropertyValue("transform"), "始まった時刻は 0% の値");
            s.frame(600, false);
            assertEquals("matrix(1.5, 0, 0, 1.5, 0, 0)", s.window().getComputedStyle(b).getPropertyValue("transform"));
            assertEquals(150.0, b.getBoundingClientRect().getWidth(), 0.01, "境界の矩形と同じ時刻の値");
            s.frame(1200, false);
            assertEquals(rest, s.window().getComputedStyle(b).getPropertyValue("transform"), "終われば止まった値");
        }
    }

    /** 遷移の途中の不透明度は、始点と目標の間の値。終われば目標。 */
    @Test
    void aTransitionShowsItsOpacityInFlight() {
        try (View s = BulixEngine.html(PAGE).size(400, 300).manualTime().build()) {
            Element f = s.window().getDocument().getElementById("f");
            s.frame(0, true);
            assertEquals("1", s.window().getComputedStyle(f).getPropertyValue("opacity"));
            f.setAttribute("class", "off");
            s.frame(100, false);
            assertEquals("1", s.window().getComputedStyle(f).getPropertyValue("opacity"), "始まった時刻は始点");
            s.frame(600, false);
            assertEquals("0.5", s.window().getComputedStyle(f).getPropertyValue("opacity"));
            s.frame(1200, false);
            assertEquals("0", s.window().getComputedStyle(f).getPropertyValue("opacity"));
        }
    }
}
