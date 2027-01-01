package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/**
 * 呼び手方式の 1 フレームは、ほかのスレッドの {@code post} が論理の側を動かしている最中でも、戻る前に確定する（契約は {@link View#stepLogic}）。
 * 前は頼んだだけで戻り、続けて描くと前のフレームが出た（別のスレッドで組んだ形を入れる見本の絵が、まれに空になった）。
 */
class CallerFrameTest {
    @Test
    void aStepWaitsForTheThreadThatRunsTheLogicSide() { check((v, ms) -> v.stepLogic(ms)); }

    @Test
    void aFrameDrawsWhatItHasJustStepped() {
        check((v, ms) -> {
            assertTrue(v.frame(ms, false));
            assertEquals(0xFF00FF00, v.pixels()[0]);
        });
    }

    private static void check(BiConsumer<View, Double> frame) {
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            try (View v = BulixEngine.html("<body style='margin:0;background:#ff0000'>").size(20, 20).manualTime().build()) {
                v.frame(0, true);
                CompletableFuture<Void> inside = new CompletableFuture<>(), go = new CompletableFuture<>();
                CompletableFuture<Void> other = CompletableFuture.runAsync(() -> v.post(w -> {
                    inside.complete(null);
                    go.join();
                    w.getDocument().getBody().setAttribute("style", "margin:0;background:#00ff00");
                }).join());
                inside.join();
                CompletableFuture<Void> stepped = new CompletableFuture<>();
                Thread host = new Thread(() -> {
                    try {
                        frame.accept(v, 16.0);
                        assertEquals(16, v.frames().committed().orElseThrow().timeMs());
                        stepped.complete(null);
                    } catch (Throwable t) {
                        stepped.completeExceptionally(t);
                    }
                });
                host.start();
                while (host.getState() != Thread.State.WAITING && !stepped.isDone()) Thread.onSpinWait();
                boolean early = stepped.isDone();
                go.complete(null);
                assertFalse(early, "論理の側が空くまで戻らない");
                stepped.join();
                other.join();
            }
        });
    }
}
