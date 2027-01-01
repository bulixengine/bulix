package io.github.bulixengine.web.events_and_tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.EventTarget;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ポインターのイベントの的は要素（UI Events §4.3「the topmost event target」・Pointer Events の hit test。Chrome も文字の上の押下は文字を
 * 持つ要素を的にする）。文字の上で動かす・押す・離す・回すと、イベントの {@code target} は文字の節でなく親の要素で、{@code :hover}・
 * {@code :active} もその要素に付く（BX-368。MOD のコンテナの見本で、見出しの文字の上の押下の的が {@code Text} だった）。
 */
class PointerTargetContractTest {

    @Test
    void pointerEventsOverTextTargetTheElementThatHoldsTheText() {
        View view = BulixEngine.html("<html><body style='margin:0'><p id='p' style='margin:0;font-size:40px'>hello world</p>"
                + "<div style='height:2000px'></div></body></html>").size(400, 300).manualTime().build();
        try {
            long[] now = {1000};
            view.frame(now[0], true);
            Document doc = view.window().getDocument();
            Element p = doc.getElementById("p");
            List<String> seen = new ArrayList<>();
            for (String type : List.of("pointermove", "mouseover", "pointerdown", "mousedown", "pointerup", "mouseup", "click", "wheel")) {
                doc.addEventListener(type, e -> {
                    EventTarget t = e.getTarget();
                    seen.add(type + "=" + (t instanceof Element el ? "#" + el.getId() : t == null ? "null" : t.getClass().getSimpleName()));
                }, null);
            }
            DOMRect r = p.getBoundingClientRect();
            double x = r.getX() + 20, y = r.getY() + r.getHeight() / 2; // 最初の字の上
            Runnable step = () -> view.frame(now[0] += 16, false);

            view.input().dispatch(HostInput.pointerMove(x, y));
            step.run();
            assertTrue(p.matches(":hover"), "文字の上で :hover が文字を持つ要素に付かない");
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            step.run();
            assertTrue(p.matches(":active"), "文字の上の押下で :active が文字を持つ要素に付かない");
            view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            step.run();
            view.input().dispatch(HostInput.wheel(0, -1));
            step.run();

            List<String> notElements = seen.stream().filter(s -> !s.endsWith("=#p")).toList();
            assertEquals(List.of(), notElements, "文字の上のポインターのイベントの的が要素でない（全て: " + seen + "）");
            for (String type : List.of("pointerdown", "mousedown", "pointerup", "mouseup", "click", "wheel")) {
                assertTrue(seen.contains(type + "=#p"), type + " が届かない: " + seen);
            }
        } finally {
            view.close();
        }
    }
}
