package io.github.bulixengine.core.l5_host.native_window;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.test_support.FakeWindowSystem;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** 人の手なしで終わる起動（{@code StandaloneViewer --close-after}。BX-407A）を、OS の窓なしで確かめる。 */
class StandaloneViewerTest {

    private final Clock.Manual clock = new Clock.Manual();
    private final FakeWindowSystem system = new FakeWindowSystem(clock);

    /** 最初のフレームの時刻を 1 度だけ書き、頼んだ時間だけ開いてから、全ての窓を閉じて戻る。 */
    @Test
    void theViewerReportsItsFirstFrameAndClosesItselfAfterTheGivenTime() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        clock.advanceMillis(40);
        try (WindowApp app = new WindowApp(system, clock)) {
            for (int i = 0; i < 2; i++) {
                app.open(WindowSpec.of("test", 80, 60), new StandaloneHost("<body style='background:#f00'></body>", 80, 60), null);
            }
            system.onWait = () -> assertTrue(clock.millis() <= 1_040 + 8, "閉じる時刻を過ぎて眠った: " + clock.millis());
            StandaloneViewer.runThenClose(app, clock, 1_000, new PrintStream(out, true, StandardCharsets.UTF_8));
            assertTrue(app.windows().isEmpty());
        }
        assertEquals("first-frame 40", out.toString(StandardCharsets.UTF_8).strip());
        assertTrue(clock.millis() >= 1_040, "頼んだ時間より早く閉じた: " + clock.millis());
        system.opened.forEach(w -> assertTrue(w.presents() > 0 && w.closed()));
    }
}
