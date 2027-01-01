package io.github.bulixengine.whole_page.motion;

import io.github.bulixengine.core.l5_host.live_view.loop_and_timers.LogicLoop;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.event.AddEventListenerOptions;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 境界の事象の順（UI Events §4.3.4: out → leave〔内から外〕→ over → enter〔外から内〕）と、受け手の無い事象を作らずに飛ばしても受け手には
 * 全て届くこと（属性と転送の宣言を受け手に数えることは {@code ListenedForTest}。BX-353。{@code HoverTransition}。スクロールでポインタの下の行が替わるたびに走るので、受け手の無い配送を省いた）。
 */
class HoverTransitionTest {

    private static final String HTML = "<!DOCTYPE html><html><head><style>body{margin:0} div{height:100px}"
            + " #a{height:300px} #b{height:200px} #c{height:100px}</style></head><body>"
            + "<div id=a><div id=b><div id=c></div></div></div><div id=d></div></body></html>";

    private static final List<String> TYPES = List.of("pointerout", "mouseout", "pointerleave", "mouseleave",
            "pointerover", "mouseover", "pointerenter", "mouseenter");

    private static String id(Event e) {
        return e.getTarget() instanceof io.github.bulixengine.api.dom.Element el ? el.getId() : "?";
    }

    @Test
    void boundaryEventsKeepTheirOrderAndReachACaptureListenerOnTheDocument() {
        StandaloneHost h = new StandaloneHost(HTML, 400, 500, 1f, FontResolver.FALLBACK, new LogicLoop(LogicLoop.CALLER));
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(400, 500)) {
            long t = 0;
            h.frame(t += 16, be, true);
            List<String> seen = new ArrayList<>();
            AddEventListenerOptions capture = new AddEventListenerOptions(true, false, false, null);
            for (String type : TYPES) {
                h.document().addEventListener(type, e -> {
                    String target = id(e);
                    if (!target.isEmpty() && !"?".equals(target)) seen.add(type + " " + target);
                }, capture);
            }
            h.mouseMove(50, 50); // c の上（a・b・c に入る）
            h.frame(t += 16, be, true);
            assertEquals(List.of("pointerover c", "mouseover c",
                    "pointerenter a", "mouseenter a", "pointerenter b", "mouseenter b", "pointerenter c", "mouseenter c"), seen,
                    "enter は外から内へ");
            seen.clear();
            h.mouseMove(50, 350); // d の上（c・b・a を出る）
            h.frame(t += 16, be, true);
            assertEquals(List.of("pointerout c", "mouseout c",
                    "pointerleave c", "mouseleave c", "pointerleave b", "mouseleave b", "pointerleave a", "mouseleave a",
                    "pointerover d", "mouseover d", "pointerenter d", "mouseenter d"), seen, "leave は内から外へ");
        } finally {
            h.close();
        }
    }
}
