package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** 公開の温めの口 {@link BulixEngine#prewarm()}（BX-070 → BX-376）: 完了し、何度呼んでも 1 回で、画面の結果を変えず、並走しても壊れない。 */
class EnginePrewarmTest {

    private static final String DOC = "<html><head><style>body{margin:8px} .a{display:flex;gap:4px} .a div{padding:4px;background:#def}"
            + " p{line-height:1.3}</style></head><body><p>Some wrapped paragraph text for the prewarm equivalence check, long enough to wrap.</p>"
            + "<div class=\"a\"><div>x</div><div>y</div><div>z</div></div><ul><li>one</li><li>two</li></ul></body></html>";

    private static int[] open() {
        try (View v = BulixEngine.html(DOC).size(400, 300).manualTime().build()) {
            v.frame(0, true);
            v.frame(16, true);
            return v.pixels().clone();
        }
    }

    @Test
    void startCompletesAndIsIdempotent() throws Exception {
        CompletableFuture<Void> a = BulixEngine.prewarm();
        a.get(60, TimeUnit.SECONDS);
        CompletableFuture<Void> b = BulixEngine.prewarm();
        assertTrue(b.isDone(), "2 回目は何も始めず、同じ温めの終わりを返す");
        assertNotSame(a, b, "呼び手が自分の結果を触っても、ほかの呼び手には届かない");
    }

    @Test
    void prewarmDoesNotChangeTheRenderedResult() {
        int[] before = open();
        EnginePrewarm.runNow();
        assertArrayEquals(before, open(), "温めたあとに開いた画面は、温める前と同じ絵");
    }

    @Test
    void openingWhilePrewarmRunsOnAnotherThreadGivesTheSameResult() throws Exception {
        int[] expected = open();
        for (int i = 0; i < 5; i++) {
            Thread t = new Thread(EnginePrewarm::runNow);
            t.start();
            assertArrayEquals(expected, open(), "別スレッドの温めと並走しても結果は同じ（" + i + "）");
            t.join(60_000);
            assertFalse(t.isAlive());
        }
    }
}
