package io.github.bulixengine.host.engine_and_devices;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.extension.ElementBehavior;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.host.ErrorReport.Source;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.ScriptHost;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.MutationObserverInit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * 利用者のコードが投げた例外がホストの 1 つの口へ 1 度ずつ届き、ほかの受け手とページは続く（計画書 §2.5 の BX-373「利用者のコードの例外」。
 * HTML §8.1.4.3 の report the exception）。公開 API だけを使う。
 */
class ErrorReportTest {
    private final List<ErrorReport> reports = new ArrayList<>();

    private View view(String html) {
        View v = BulixEngine.html(html).size(200, 100).manualTime().onError(reports::add).build();
        v.frame(0, true);
        return v;
    }

    private static RuntimeException boom(String m) {
        return new IllegalStateException(m);
    }

    /** 溜まった報告が 1 件だけで、出所・説明・例外が合うことを確かめて空にする。 */
    private void only(Source source, String detail, RuntimeException error) {
        assertEquals(1, reports.size(), () -> "1 度だけ届く: " + reports);
        ErrorReport r = reports.removeFirst();
        assertEquals(source, r.source());
        assertEquals(detail, r.detail());
        assertSame(error, r.error());
    }

    @Test
    void aThrowingListenerIsReportedAndTheOthersStillRun() {
        try (View v = view("<div id=a style='width:50px;height:50px'></div>")) {
            var a = v.window().getDocument().getElementById("a");
            RuntimeException e = boom("listener");
            List<String> ran = new ArrayList<>();
            a.addEventListener("click", x -> { throw e; });
            a.addEventListener("click", x -> ran.add("second"));
            v.window().getDocument().addEventListener("click", x -> ran.add("document"));
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertEquals(List.of("second", "document"), ran);
            only(Source.EVENT_LISTENER, "click", e);
        }
    }

    @Test
    void timersAnimationFramesAndMicrotasksAreReported() {
        try (View v = view("<p>x</p>")) {
            RuntimeException timer = boom("timer"), raf = boom("raf"), micro = boom("micro");
            List<String> ran = new ArrayList<>();
            v.window().setTimeout(() -> { throw timer; }, 10);
            v.window().setTimeout(() -> ran.add("timer"), 10);
            v.frame(20, false);
            only(Source.TIMER, "", timer);
            v.window().requestAnimationFrame(t -> { throw raf; });
            v.window().requestAnimationFrame(t -> ran.add("raf"));
            v.frame(40, false);
            only(Source.ANIMATION_FRAME, "", raf);
            v.window().queueMicrotask(() -> { throw micro; });
            v.window().queueMicrotask(() -> ran.add("micro"));
            v.frame(60, false);
            only(Source.MICROTASK, "", micro);
            assertEquals(List.of("timer", "raf", "micro"), ran);
        }
    }

    @Test
    void observersAreReported() {
        try (View v = view("<div id=a style='width:50px;height:50px'></div>")) {
            Document doc = v.window().getDocument();
            RuntimeException mutation = boom("mutation"), resize = boom("resize");
            MutationObserverInit attributes = new MutationObserverInit();
            attributes.setAttributes(true);
            v.window().newMutationObserver((records, o) -> { throw mutation; }).observe(doc.getElementById("a"), attributes);
            doc.getElementById("a").setAttribute("title", "x");
            v.frame(20, false);
            only(Source.OBSERVER, "MutationObserver", mutation);
            v.window().newResizeObserver((entries, o) -> { throw resize; }).observe(doc.getElementById("a"));
            v.frame(40, false);
            only(Source.OBSERVER, "ResizeObserver", resize);
        }
    }

    @Test
    void scriptsAreReportedAndTheRestOfThePageLoads() {
        RuntimeException e = boom("script");
        ScriptHost scripts = (w, s) -> {
            if (s.text().contains("throw")) throw e;
        };
        try (View v = BulixEngine.html("<script>throw</script><p id=after>x</p>").size(100, 100).manualTime().scripts(scripts)
                .onError(reports::add).build()) {
            v.frame(0, true);
            assertNotNull(v.window().getDocument().getElementById("after"));
            only(Source.SCRIPT, "", e);
        }
    }

    @Test
    void extensionBehaviorsAndRenderersAreReported() {
        RuntimeException connected = boom("connected"), draw = boom("draw");
        Extension x = ctx -> {
            ctx.behaviors().register("data-x", el -> new ElementBehavior() {
                @Override
                public void connected() {
                    throw connected;
                }
            });
            ctx.elements().define("x-bad").intrinsicSize(a -> IntrinsicSize.of(20, 20)).renderer(slot -> { throw draw; }).register();
        };
        try (View v = BulixEngine.html("<p data-x>x</p><x-bad></x-bad>").size(100, 100).manualTime().extension(x)
                .onError(reports::add).build()) {
            v.frame(0, true);
            v.frame(20, true);
            assertEquals(List.of(ErrorReport.of(Source.BEHAVIOR, "data-x", connected),
                    ErrorReport.of(Source.RENDERER, "x-bad", draw)), reports); // 描き手は毎フレーム呼ぶので、描き手ごとに最初の 1 度だけ
        }
    }

    @Test
    void stateBindingsAreReportedOncePerKey() {
        try (View v = view("<p>x</p>")) {
            RuntimeException watch = boom("watch"), bind = boom("bind");
            v.state().watch("a", s -> { throw watch; });
            v.state().set("a", 1);
            v.state().set("a", 2);
            only(Source.STATE, "a", watch);
            v.state().bind("b", () -> { throw bind; });
            v.state().forceSync();
            only(Source.STATE, "b", bind);
        }
    }

    /** 作業スレッドの仕事の失敗は、呼び手へ投げ直せないのでここへ届く。{@code post} の仕事の失敗は返した約束に入り、ここへは届かない。 */
    @Test
    void workerThreadFailuresAreReportedButPostedTasksAreNot() throws Exception {
        RuntimeException attached = boom("attached"), posted = boom("posted");
        BlockingQueue<ErrorReport> arrived = new LinkedBlockingQueue<>();
        ViewLifecycleListener bad = new ViewLifecycleListener() {
            @Override
            public void onDocumentAttached(Document document) {
                throw attached;
            }
        };
        try (View v = BulixEngine.html("<p>x</p>").size(100, 100).workerThread().lifecycleListener(bad).onError(arrived::add).build()) {
            ErrorReport r = arrived.poll(30, TimeUnit.SECONDS);
            assertEquals(ErrorReport.of(Source.TASK, "", attached), r);
            ExecutionException f = assertThrows(ExecutionException.class, () -> v.post(w -> { throw posted; }).get(30, TimeUnit.SECONDS));
            assertSame(posted, f.getCause());
            v.post(w -> { }).get(30, TimeUnit.SECONDS);
            assertTrue(arrived.isEmpty(), () -> "余分な報告: " + arrived);
        }
    }

    /** 報告の受け手が投げても、ページとほかの報告は続く（受け手の例外を報告し直して回り続けない）。 */
    @Test
    void aThrowingHandlerDoesNotStopThePage() {
        List<String> ran = new ArrayList<>();
        try (View v = BulixEngine.html("<p>x</p>").size(100, 100).manualTime().onError(r -> { throw boom("handler"); }).build()) {
            v.window().setTimeout(() -> { throw boom("timer"); }, 0);
            v.window().setTimeout(() -> ran.add("next"), 0);
            v.frame(10, false);
            v.frame(20, false);
        }
        assertEquals(List.of("next"), ran);
    }

    /** 口を決めなくても（既定はログ）動きは同じ。 */
    @Test
    void withoutAHandlerThePageGoesOn() {
        List<String> ran = new ArrayList<>();
        try (View v = BulixEngine.html("<p>x</p>").size(100, 100).manualTime().build()) {
            v.window().setTimeout(() -> { throw boom("timer"); }, 0);
            v.window().setTimeout(() -> ran.add("next"), 0);
            v.frame(10, false);
        }
        assertEquals(List.of("next"), ran);
        assertTrue(reports.isEmpty());
    }
}
