package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.api.dom.Element;
import org.junit.jupiter.api.Test;

/**
 * {@code animation-play-state}（CSS Animations 1 §3.10）: 止めている間は経過が進まず値はその時刻のまま、動かすと止めた所から続き、
 * 終わりは止めていた分だけ後ろへずれる。止めた・動かしたことが効くのは、スタイルが変わった後の最初のフレーム。
 */
class AnimationPlayStateTest {

    private static final String PAGE = "<html><head><style>"
            + "body{margin:0} #b{width:100px;height:100px;background:#333;animation:grow 1000ms linear}"
            + "@keyframes grow{from{transform:scale(1)} to{transform:scale(2)}}"
            + "#b.held{animation-play-state:paused}"
            + "</style></head><body><div id=\"b\"></div></body></html>";

    @Test
    void pausingHoldsTheValueAndResumingContinuesFromIt() {
        try (View s = BulixEngine.html(PAGE).size(400, 300).manualTime().build()) {
            Element b = s.window().getDocument().getElementById("b");
            s.frame(0, true);
            s.frame(300, false);
            assertEquals("matrix(1.3, 0, 0, 1.3, 0, 0)", transform(s, b));
            b.setAttribute("class", "held");
            s.frame(400, false); // ここで止まる
            assertEquals("paused", s.window().getComputedStyle(b).getPropertyValue("animation-play-state"));
            s.frame(900, false);
            assertEquals("matrix(1.4, 0, 0, 1.4, 0, 0)", transform(s, b), "止めている間は止めた時刻の値");
            b.setAttribute("class", "");
            s.frame(1000, false); // ここから続く（600 ms 止めていた）
            s.frame(1300, false);
            assertEquals("matrix(1.7, 0, 0, 1.7, 0, 0)", transform(s, b), "止めた所から続く");
            s.frame(1700, false);
            assertEquals("none", transform(s, b), "止めていた分だけ遅れて終わる");
        }
    }

    @Test
    void theShorthandCarriesThePlayState() {
        String page = PAGE.replace("animation:grow 1000ms linear}", "animation:grow 1000ms linear paused}");
        try (View s = BulixEngine.html(page).size(400, 300).manualTime().build()) {
            Element b = s.window().getDocument().getElementById("b");
            s.frame(0, true);
            s.frame(500, false);
            assertEquals("paused", s.window().getComputedStyle(b).getPropertyValue("animation-play-state"));
            assertEquals("grow", s.window().getComputedStyle(b).getPropertyValue("animation-name"), "paused は名前に読まない");
            assertEquals("matrix(1, 0, 0, 1, 0, 0)", transform(s, b), "止めたまま始まったものは 0% に止まる");
        }
    }

    private static String transform(View s, Element e) {
        return s.window().getComputedStyle(e).getPropertyValue("transform");
    }
}
