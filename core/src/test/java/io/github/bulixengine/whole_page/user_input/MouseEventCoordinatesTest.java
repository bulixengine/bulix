package io.github.bulixengine.whole_page.user_input;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.event.MouseEvent;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * マウスとポインタのイベントの {@code clientX} / {@code clientY} はビューポートの座標（UI Events §3.4。CSSOM View の
 * {@code MouseEvent}）: 当たった要素の中の位置ではなく、要素の位置・入れ子・スクロールに関わらずポインタの位置そのもの。
 */
class MouseEventCoordinatesTest {
    private static final String PAGE = """
            <html><head><style>
            html, body { margin: 0; }
            #box { position: absolute; left: 100px; top: 50px; width: 200px; height: 100px; background: #345; }
            #inner { margin: 10px 0 0 20px; width: 80px; height: 40px; background: #678; }
            #sc { position: absolute; left: 400px; top: 200px; width: 200px; height: 100px; overflow: auto; }
            #tall { height: 600px; background: #9ab; }
            </style></head><body>
            <div id="box"><div id="inner"></div></div>
            <div id="sc"><div id="tall"></div></div>
            </body></html>""";

    @Test
    void everyPointerEventCarriesTheViewportPosition() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 800, 400);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(800, 400, 1f)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            view.clock(clock);
            Document doc = view.document();
            Map<String, double[]> seen = new LinkedHashMap<>();
            for (String type : new String[] {"mousemove", "pointermove", "mouseover", "pointerover", "mousedown", "pointerdown",
                    "mouseup", "pointerup", "click", "dblclick", "wheel"}) {
                doc.addEventListener(type, e -> record(seen, e));
            }
            Element box = doc.getElementById("box");
            box.addEventListener("mouseenter", e -> record(seen, e));
            box.addEventListener("pointerenter", e -> record(seen, e));
            view.frame(clock.millis(), cpu, true);

            view.mouseMove(135, 75); // #inner の中（要素の中では 15, 15）
            frame(view, clock, cpu);
            view.mouseButton(true, 0);
            view.mouseButton(false, 0);
            frame(view, clock, cpu);
            view.mouseButton(true, 0);
            view.mouseButton(false, 0);
            frame(view, clock, cpu);
            view.scroll(0, -1);
            frame(view, clock, cpu);

            for (String type : new String[] {"mousemove", "pointermove", "mouseover", "pointerover", "mouseenter", "pointerenter",
                    "mousedown", "pointerdown", "mouseup", "pointerup", "click", "dblclick", "wheel"}) {
                double[] at = seen.get(type);
                assertTrue(at != null, type + " が届いた");
                assertEquals(135, at[0], 0.01, type + " の clientX");
                assertEquals(75, at[1], 0.01, type + " の clientY");
                assertEquals(135, at[2], 0.01, type + " の screenX");
            }

            // スクロールした箱の中でもポインタの位置そのもの
            doc.getElementById("sc").setScrollTop(120);
            frame(view, clock, cpu);
            seen.clear();
            view.mouseMove(450, 250);
            frame(view, clock, cpu);
            view.mouseButton(true, 0);
            view.mouseButton(false, 0);
            frame(view, clock, cpu);
            assertEquals(450, seen.get("click")[0], 0.01);
            assertEquals(250, seen.get("click")[1], 0.01);
            assertEquals(250, seen.get("mousemove")[1], 0.01);
        }
    }

    private static void record(Map<String, double[]> seen, io.github.bulixengine.api.event.Event e) {
        if (e instanceof MouseEvent m) seen.put(e.getType(), new double[] {m.getClientX(), m.getClientY(), m.getScreenX()});
    }

    private static void frame(StandaloneHost view, Clock.Manual clock, SoftwareRenderBackend cpu) {
        clock.advanceMillis(60);
        view.frame(clock.millis(), cpu, false);
    }
}
