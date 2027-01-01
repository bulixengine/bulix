package io.github.bulixengine.host.view_frames;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.IntersectionObserverEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 要素の見える範囲（{@link FrameSnapshot#visibleBounds}）と {@code IntersectionObserver} の {@code intersectionRect} は、同じ 1 つの式（BX-397）。値は、同じ頁を実機の
 * Chrome の {@code IntersectionObserver} で測ったもの。
 */
class VisibleBoundsTest {

    /** 100 × 60 の {@code #t} を、包む {@code #o}（200 × 100、左上 20,20）の中に置く。 */
    private static View view(String outer, String inner, String target) {
        return BulixEngine.html("<!DOCTYPE html><style>body{margin:0}#o{position:absolute;left:20px;top:20px;width:200px;height:100px;" + outer
                + "}#m{width:200px;height:100px;" + inner + "}#t{width:100px;height:60px;" + target + "}</style><div id=o><div id=m><div id=t></div></div></div>")
                .size(400, 300).manualTime().build();
    }

    /** {@code #o} の宣言 | {@code #m} の宣言 | {@code #t} の宣言 | Chrome 159 の {@code intersectionRect}（交わらなければ 0,0,0,0）。 */
    private static final List<String> ROWS = List.of(
            "''                         | ''                       | ''                                              | 20,20,100,60",
            "overflow:hidden            | ''                       | margin-left:150px                               | 170,20,50,60",
            "overflow:hidden            | ''                       | margin-left:250px                               | 0,0,0,0",
            "overflow:clip              | ''                       | margin-top:70px                                 | 20,90,100,30",
            "overflow:hidden            | ''                       | transform:translate(150px,70px)                 | 170,90,50,30",
            "overflow:hidden            | ''                       | margin-left:250px;transform:translateX(-200px)  | 70,20,100,60",
            "''                         | overflow:hidden          | position:absolute;left:150px;top:0              | 170,20,100,60",
            "overflow:hidden            | overflow:hidden          | position:absolute;left:150px;top:0              | 170,20,50,60",
            "overflow:hidden            | ''                       | position:fixed;left:300px;top:10px              | 300,10,100,60",
            "clip-path:inset(10px 150px 10px 10px) | ''            | ''                                              | 30,30,40,50",
            "''                         | ''                       | margin-left:330px                               | 350,20,50,60",
            "border:5px solid;overflow:hidden | ''                 | margin-left:150px                               | 175,25,50,60",
            "overflow:hidden;transform:scale(.5);transform-origin:0 0 | '' | margin-left:150px                     | 95,20,25,30");

    @Test
    void agreesWithChromeAndWithTheObserver() {
        for (String row : ROWS) {
            String[] c = row.replace("''", "").split("\\|");
            check(row, c[0].trim(), c[1].trim(), c[2].trim(), c[3].trim());
        }
    }

    private static void check(String row, String outer, String inner, String target, String want) {
        try (View v = view(outer, inner, target)) {
            Element t = v.window().getDocument().getElementById("t");
            List<IntersectionObserverEntry> seen = new ArrayList<>();
            v.window().newIntersectionObserver((entries, o) -> seen.addAll(entries)).observe(t);
            v.frame(0, true);
            v.frame(16, true);
            DOMRect shown = v.frames().committed().orElseThrow().visibleBounds(v.elements().handle(t)).orElseThrow();
            DOMRect watched = seen.getLast().getIntersectionRect();
            assertEquals(want, seen.getLast().isIntersecting() ? text(watched) : "0,0,0,0", "IntersectionObserver: " + row);
            assertEquals(want, shown.getWidth() == 0 && shown.getHeight() == 0 ? "0,0,0,0" : text(shown), "visibleBounds: " + row);
        }
    }

    /** 描いたフレームは、描いた時刻の姿勢で答える。無い要素は空。 */
    @Test
    void theDrawnFrameAnswersForItsOwnTime() {
        try (View v = view("overflow:hidden", "", "transition:transform 1000ms linear")) {
            Element t = v.window().getDocument().getElementById("t");
            ElementHandle h = v.elements().handle(t);
            v.frame(0, true);
            t.setAttribute("style", "transform:translateX(200px)");
            v.stepLogic(1000);
            FrameSnapshot c = v.frames().committed().orElseThrow();
            assertTrue(v.render(c, 1750));
            assertEquals("20,20,100,60", text(c.visibleBounds(h).orElseThrow()));
            assertEquals("170,20,50,60", text(v.frames().drawn().orElseThrow().visibleBounds(h).orElseThrow()), "3/4 進んだ所で、右を切られている");
            t.remove();
            v.frame(2000, true);
            assertTrue(v.frames().committed().orElseThrow().visibleBounds(h).isEmpty());
        }
    }

    private static String text(DOMRect r) {
        return Math.round(r.getX()) + "," + Math.round(r.getY()) + "," + Math.round(r.getWidth()) + "," + Math.round(r.getHeight());
    }
}
