package io.github.bulixengine.host.view_frames;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimationTest;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ElementHandle;
import io.github.bulixengine.host.FrameSnapshot;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewOutput;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

/**
 * 呼び手方式のビューで、描くスレッドは、ほかのスレッドが {@link View#post} に入れた仕事を引き受けない（BX-408。計画書 §1.2 の不具合 73）: 仕事は入れた
 * スレッドで、{@code post} が戻る前に、入れた順に動く。前は、描く側の口が印を 1 つ付ける・値を 1 つ読む短い間に入った仕事が、描くスレッドへ移った。
 *
 * <p>描くスレッドが 1 つの口を呼び続ける間に、別のスレッドが仕事を入れ続けて数える。正しければ、いつ走らせても 0。</p>
 */
class DrawSideQueueTest {
    private static final int TASKS = 3000;
    /** 動く画像は、描くたびに描き直しを頼む（描く側から論理の側への知らせが、いちばん多い頁）。 */
    private static final String PAGE = "<body style='margin:0'><input id=name value=x><video id=i loop autoplay style='width:20px;height:20px' src='" + movingGif() + "'></video></body>";

    private static String movingGif() {
        try {
            return "data:image/gif;base64," + Base64.getEncoder().encodeToString(GifAnimationTest.gif(4, 4, 5));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 描く側の口 1 つ（{@code i} は呼んだ回数）。 */
    @FunctionalInterface
    private interface Door {
        void call(int i) throws Exception;
    }

    /** ビューの口（{@code frame} は論理と描画を続けて行う口なので入らない）。 */
    private static Map<String, Door> doors(View v, Path dir) {
        FrameSnapshot frame = v.frames().committed().orElseThrow();
        ElementHandle img = v.elements().handle(v.window().getDocument().getElementById("i"));
        ViewOutput output = v.openOutput(2f);
        Map<String, Door> all = new LinkedHashMap<>();
        all.put("resize", i -> v.resize(200 + (i & 1), 100));
        all.put("resize(dpr)", i -> v.resize(200, 100, 1f + (i & 1)));
        all.put("render", i -> v.render(frame, 16 + i));
        all.put("output.render", i -> output.render(frame, 16 + i));
        all.put("pixels", i -> v.pixels());
        all.put("output.pixels", i -> output.pixels());
        all.put("writePng", i -> v.writePng(dir.resolve("a.png")));
        all.put("texture", i -> v.texture());
        all.put("openOutput", i -> v.openOutput(1f).close());
        all.put("stepMedia", i -> v.stepMedia());
        all.put("requestFrame", i -> v.requestFrame());
        all.put("invalidate().images", i -> v.invalidate().images());
        all.put("invalidate().fonts", i -> v.invalidate().fonts());
        all.put("invalidate().paint", i -> v.invalidate().paint(img));
        all.put("invalidate().layout", i -> v.invalidate().layout(img));
        all.put("untilNextFrameMs", i -> v.untilNextFrameMs());
        all.put("input().focus", i -> v.input().focus());
        all.put("input().edit", i -> v.input().edit());
        all.put("frames, now, resourceUsage", i -> {
            v.frames().drawn();
            v.now();
            v.resourceUsage();
        });
        return all;
    }

    private static View view() {
        View v = BulixEngine.html(PAGE).size(200, 100).videos(true).build();
        v.frame(0, true);
        v.pixels(); // 画像が揃うのを待つ
        v.frame(16, true);
        assertEquals(0, v.untilNextFrameMs(), "動く画像が、次のフレームを求めている");
        return v;
    }

    @TestFactory
    Stream<DynamicTest> workStaysOnTheThreadThatPostsIt(@TempDir Path dir) {
        List<String> names;
        try (View v = view()) {
            names = List.copyOf(doors(v, dir).keySet());
        }
        return names.stream().map(name -> DynamicTest.dynamicTest(name, () -> assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            try (View v = view()) {
                assertEquals("0 moved, 0 unfinished, 0 out of order", countMoved(v, doors(v, dir).get(name)));
            }
        })));
    }

    /**
     * {@code door} を別のスレッドが呼び続ける間に仕事を入れ、入れたスレッドで動かなかった数、{@code post} が戻ったときに済んでいなかった数、古い値が
     * 新しい値の後に着いた数を数える。送り方は MOD と同じ: 画面のスレッドならその場で送り、ほかなら画面のスレッドの列に入れる。
     */
    private static String countMoved(View v, Door door) throws Exception {
        AtomicBoolean stop = new AtomicBoolean();
        Queue<Integer> waiting = new ConcurrentLinkedQueue<>();
        List<Integer> sent = Collections.synchronizedList(new ArrayList<>());
        CompletableFuture<Void> running = new CompletableFuture<>(), stopped = new CompletableFuture<>();
        Thread draws = new Thread(() -> {
            try {
                for (int i = 0; !stop.get(); i++) {
                    door.call(i);
                    for (Integer n; (n = waiting.poll()) != null;) sent.add(n);
                    running.complete(null);
                }
                for (Integer n; (n = waiting.poll()) != null;) sent.add(n);
                stopped.complete(null);
            } catch (Throwable e) {
                running.complete(null);
                stopped.completeExceptionally(e);
            }
        }, "draws");
        draws.setDaemon(true); // 時間切れの後に回り続けて、試験の JVM を止めない
        draws.start();
        running.join();
        Thread poster = Thread.currentThread();
        int moved = 0, unfinished = 0;
        for (int i = 0; i < TASKS; i++) {
            int n = i;
            Thread[] on = {null};
            CompletableFuture<Void> done = v.post(w -> {
                on[0] = Thread.currentThread();
                if (on[0] == draws) sent.add(n);
                else waiting.add(n);
            });
            if (!done.isDone()) unfinished++;
            done.join();
            if (on[0] != poster) moved++;
        }
        stop.set(true);
        stopped.join();
        assertEquals(TASKS, sent.size());
        int late = 0;
        for (int i = 1; i < TASKS; i++) if (sent.get(i) < sent.get(i - 1)) late++;
        return moved + " moved, " + unfinished + " unfinished, " + late + " out of order";
    }

    // ---- 知らせの意味（1 つのスレッドで動かすとき） ----

    /** 知らせは、論理の側が動くまで次のフレームを求め続け、動いた後の問いと絵に入っている。 */
    @Test
    void whatTheDrawSideTellsIsReadBeforeTheNextWork() {
        SurfaceImage small = SurfaceImage.of(10, 10, new int[100]), wide = SurfaceImage.of(30, 10, new int[300]);
        AtomicBoolean arrived = new AtomicBoolean();
        try (View v = BulixEngine.html("<body style='margin:0'><div id=d style='width:100%;height:10px'></div><img id=i src='host:a'><div id=h style='position:absolute;width:1px;height:100vh'></div></body>")
                .size(200, 100).images(src -> arrived.get() ? wide : small).manualTime().build()) {
            for (int t = 0; t < 40; t += 16) v.frame(t, false);
            v.pixels();
            v.frame(48, false);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            FrameSnapshot before = v.frames().committed().orElseThrow();

            v.resize(300, 100);
            v.resize(260, 100);
            assertEquals(0, v.untilNextFrameMs(), "大きさの知らせが、次のフレームを求める");
            assertEquals(before.frameNumber(), v.frames().committed().orElseThrow().frameNumber(), "描く側は、論理の側を動かさない");
            v.stepLogic(5000);
            assertEquals(260, v.window().getInnerWidth());
            assertEquals(260, v.window().getDocument().getElementById("d").getBoundingClientRect().getWidth());
            v.frame(5016, false);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            v.resize(260, 140); // 高さだけの変化も届く
            v.stepLogic(9000);
            assertEquals(140, v.window().getInnerHeight());
            assertEquals(140, v.window().getDocument().getElementById("h").getBoundingClientRect().getHeight());
            v.frame(9016, false);
            v.frame(9032, false);
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());

            arrived.set(true);
            v.invalidate().images();
            assertEquals(0, v.untilNextFrameMs(), "画像の知らせが、次のフレームを求める");
            v.stepLogic(9048);
            v.pixels();
            v.stepLogic(9064);
            assertEquals(30, v.window().getDocument().getElementById("i").getBoundingClientRect().getWidth(), "引き直した大きさ");

            v.frame(9080, false);
            v.frame(9096, false);
            v.requestFrame();
            assertEquals(0, v.untilNextFrameMs());
            assertTrue(v.frame(9112, false), "描き直す");
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "同じ知らせは 1 度だけ効く");
            assertFalse(v.frame(9128, false));
        }
    }

    /** 倍率だけの変化と大きさの変化が、論理の側が動く前に重なっても、どちらも届く。見えないビューの知らせは、ホストを起こし続けない。 */
    @Test
    void sizeAndScaleArriveTogetherAndAHiddenViewSleeps() {
        try (View v = BulixEngine.html("<style>@media (min-resolution:2dppx){#d{width:50px}}</style><body style='margin:0'><div id=d style='height:10px'></div></body>")
                .size(200, 100).manualTime().build()) { // 続けて大きさが変わる間の間引きは、ビューの時計で測る
            v.frame(0, true);
            v.resize(200, 100, 2f);
            v.resize(300, 100, 2f);
            v.stepLogic(5000);
            assertEquals(2, v.window().getDevicePixelRatio());
            assertEquals(300, v.window().getInnerWidth());
            assertEquals(50, v.window().getDocument().getElementById("d").getBoundingClientRect().getWidth());
            v.setVisible(false);
            v.resize(400, 100, 1f);
            v.requestFrame();
            assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs());
            v.setVisible(true);
            v.stepLogic(9000);
            assertEquals(400, v.window().getInnerWidth());
        }
    }

    // ---- 描く側と論理の側を、乱数で並べる ----

    /** 2 つのスレッドで描く側と論理の側を重ねて動かした後の値と絵が、同じ操作を 1 つのスレッドで順に動かしたときと同じ。 */
    @Test
    void anyInterleavingEndsInTheSamePageAsOneThread() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            for (int seed = 0; seed < 12; seed++) {
                End alone = run(seed, false), together = run(seed, true);
                assertEquals(alone.typed, together.typed, "打った順 " + seed);
                assertEquals(alone.value, together.value, "欄の値 " + seed);
                assertArrayEquals(alone.pixels, together.pixels, "絵 " + seed);
            }
        });
    }

    private record End(List<String> typed, String value, int[] pixels) {}

    private static End run(int seed, boolean two) throws Exception {
        AtomicInteger images = new AtomicInteger();
        SurfaceImage[] versions = new SurfaceImage[7]; // 同じ版には同じ配列を答える
        for (int i = 0; i < versions.length; i++) {
            int[] argb = new int[(10 + i) * 8];
            java.util.Arrays.fill(argb, 0xFF000000 | 40 * i);
            versions[i] = SurfaceImage.of(10 + i, 8, argb);
        }
        List<String> typed = Collections.synchronizedList(new ArrayList<>());
        String page = "<body style='margin:0'><input id=name style='width:90%'><img src='host:a'><video loop autoplay style='width:20px;height:20px' src='"
                + movingGif() + "'></video><p style='width:50%;background:#ccc'>some words that wrap at the width</p></body>";
        try (View v = BulixEngine.html(page).size(200, 120).videos(true).images(src -> versions[images.get() % versions.length]).build()) {
            v.frame(0, true);
            v.post(w -> {
                w.getDocument().getElementById("name").focus();
                w.getDocument().getElementById("name").addEventListener("input", e ->
                        typed.add(((io.github.bulixengine.web.HTMLInputElement) e.getTarget()).getValue()));
            }).join();
            Random drawOps = new Random(seed), logicOps = new Random(~seed);
            AtomicInteger clock = new AtomicInteger();
            Runnable draw = () -> {
                switch (drawOps.nextInt(6)) {
                    case 0 -> v.resize(150 + drawOps.nextInt(100), 100 + drawOps.nextInt(40));
                    case 1 -> {
                        images.incrementAndGet();
                        v.invalidate().images();
                    }
                    case 2 -> v.requestFrame();
                    case 3 -> v.untilNextFrameMs();
                    case 4 -> v.input().edit();
                    default -> v.render(v.frames().committed().orElseThrow(), clock.get());
                }
            };
            Runnable logic = () -> {
                if (logicOps.nextInt(3) == 0) v.stepLogic(clock.addAndGet(16));
                else assertTrue(v.input().dispatch(HostInput.text(String.valueOf((char) ('a' + logicOps.nextInt(26))))).toCompletableFuture().isDone());
            };
            if (two) {
                CompletableFuture<Void> draws = new CompletableFuture<>();
                Thread t = new Thread(() -> {
                    try {
                        for (int i = 0; i < 300; i++) draw.run();
                        draws.complete(null);
                    } catch (Throwable e) {
                        draws.completeExceptionally(e);
                    }
                }, "draws");
                t.setDaemon(true);
                t.start();
                for (int i = 0; i < 300; i++) logic.run();
                draws.join();
            } else {
                for (int i = 0; i < 300; i++) {
                    draw.run();
                    logic.run();
                }
            }
            // 動く画像を止め、残った知らせを全て出し切ってから比べる
            v.post(w -> w.getDocument().querySelector("video").remove()).join();
            v.pixels();
            v.frame(100_000, true);
            for (int t = 100_016; v.untilNextFrameMs() == 0; t += 16) v.frame(t, false); // 大きさの変更は実時計で間引かれる: 落ち着くまで
            String[] value = new String[1];
            v.post(w -> value[0] = ((io.github.bulixengine.web.HTMLInputElement) w.getDocument().getElementById("name")).getValue()).join();
            return new End(List.copyOf(typed), value[0], v.pixels().clone());
        }
    }
}
