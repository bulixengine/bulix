package io.github.bulixengine.demo.eyepause;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * デモ {@link EyePauseApp} の頁を窓なしで、ビューの時計を 16 ms ずつ進めて流す: Run script（Light 0 ms・Pause 1000 ms・Resume 2500 ms）で、
 * 止める規則に瞳孔を含む A は止めている間 倍率が動かず、瞳孔が抜けた B は動き続ける。続けた後は A が止めた所から戻る。
 */
class EyePauseAppTest {
    @Test
    void thePauseRuleStopsOnlyThePupilItCovers() throws Exception {
        String html = Files.readString(Path.of(EyePauseApp.PAGE));
        Map<Long, String[]> at = new HashMap<>(); // 押してからの ms → {A の状態, A の倍率, B の状態, B の倍率}
        try (StandaloneHost view = new StandaloneHost(html, 760, 560);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(760, 560, 1f)) {
            EyePauseApp.wire(view);
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            view.clock(clock);
            view.frame(clock.millis(), cpu, true);
            view.mouseMove(414, 420); // Run script
            view.mouseButton(true, 0);
            view.mouseButton(false, 0);
            long t0 = clock.millis();
            for (int i = 0; i <= 300; i++) {
                view.frame(clock.millis(), cpu, false);
                var doc = view.document();
                var a = doc.getDefaultView().getComputedStyle(doc.getElementById("pupilA"));
                var b = doc.getDefaultView().getComputedStyle(doc.getElementById("pupilB"));
                at.put(clock.millis() - t0, new String[] {a.getPropertyValue("animation-play-state"), EyePauseApp.scale(a.getPropertyValue("transform")),
                        b.getPropertyValue("animation-play-state"), EyePauseApp.scale(b.getPropertyValue("transform"))});
                clock.advanceMillis(16);
            }
        }
        String[] paused = at.get(1024L), later = at.get(2480L);
        assertEquals("paused", paused[0]);
        assertEquals("running", paused[2]);
        assertEquals(paused[1], later[1], "A は止めている間 倍率が動かない");
        assertNotEquals(paused[3], later[3], "B は止まらずに戻っていく");
        assertTrue(Double.parseDouble(paused[1]) < 0.9, "A は開く途中で止まる: " + paused[1]);
        assertTrue(Double.parseDouble(later[3]) - Double.parseDouble(later[1]) > 0.2, "止めている間に B だけが開く: " + later[1] + " / " + later[3]);
        assertEquals("1.00", at.get(3216L)[3], "B は 3200 ms で開き終える");
        assertNotEquals("1.00", at.get(3216L)[1], "A は止めた 1500 ms 分遅れて、まだ開く途中");
        assertEquals("running", at.get(3216L)[0]);
        assertEquals("1.00", at.get(4800L)[1], "A も 4700 ms で開き終える");
    }
}
