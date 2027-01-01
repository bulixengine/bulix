package io.github.bulixengine.host.engine_and_devices;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.IntrinsicSize;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.TextureHandle;
import io.github.bulixengine.host.TextureKind;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewOutput;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.gpu.FaultyGpuDevice;
import io.github.bulixengine.platform.gpu.HostTurnContract.Answer;
import io.github.bulixengine.platform.gpu.HostTurnContract.Turn;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * ホストの描画エンジンに合わせるビュー（BX-398。{@link HostGpu#device}）: GL・Vulkan の実装のモジュールを使わず、ホストが渡した装置へだけ、番の中でだけ
 * 命令する。描き手の中から別のビューを描く・閉じる、ほかのスレッドから閉じる、も公開の口で確かめる。
 */
class HostDeviceViewTest {
    private static final String PAGE = "<body style='margin:0;background:#fff'><p>text</p><x-host id=h></x-host></body>";

    private final Faults faults = new Faults();
    private final FaultyGpuDevice device = new FaultyGpuDevice(faults);
    private final Turn turn = new Turn();

    HostDeviceViewTest() {
        faults.watch = turn::gpu;
    }

    private View.Builder view(String html, Runnable painter) {
        int[] frame = new int[1];
        return BulixEngine.html(html).size(80, 60).manualTime().target(BulixEngine.Target.GPU).hostDevice(HostGpu.device(device, turn))
                .extension(ctx -> ctx.elements().define("x-host").intrinsicSize(a -> IntrinsicSize.of(16, 16)).renderer(slot -> {
                    turn.host("描き手");
                    painter.run();
                    int[] px = new int[slot.pixelWidth() * slot.pixelHeight()];
                    java.util.Arrays.fill(px, 0xFF000000 | ++frame[0]);
                    return HostDrawing.pixels(SurfaceImage.of(slot.pixelWidth(), slot.pixelHeight(), px));
                }).register());
    }

    private void finished(String when) {
        turn.assertKept(when);
        device.assertIdle(when);
        faults.assertNothingLeft(when);
    }

    @Test
    void aViewDrawsOnTheDeviceTheHostHands() {
        int[] painted = new int[1];
        try (View v = view(PAGE, () -> painted[0]++).build()) {
            for (int i = 0; i < 3; i++) v.frame(16 * i, true);
            TextureHandle t = v.texture().orElseThrow();
            assertEquals(TextureKind.HOST_TEXTURE, t.kind());
            assertNotEquals(0, t.handle());
            assertEquals(80, t.width());
            ViewOutput out = v.openOutput(2f);
            assertTrue(out.render(v.frames().committed().orElseThrow(), 48));
            assertEquals(160, out.texture().orElseThrow().width());
            v.resize(100, 60);
            v.frame(64, true);
            assertEquals(100, v.texture().orElseThrow().width());
        }
        assertTrue(painted[0] >= 3);
        assertEquals(0, device.surfaceCloses, "装置はホストが閉じる");
        finished("閉じた後");
    }

    /** ホストのテクスチャが何枚あっても、描くフレーム 1 つの番は 1 度だけ。 */
    @Test
    void hostTexturesDoNotAskForMoreTurns() {
        int[] handle = {100};
        try (View v = BulixEngine.html("<body>" + "<x-tex></x-tex>".repeat(20) + "</body>").size(200, 60).manualTime().target(BulixEngine.Target.GPU)
                .hostDevice(HostGpu.device(device, turn)).extension(ctx -> ctx.elements().define("x-tex").intrinsicSize(a -> IntrinsicSize.of(8, 8))
                        .renderer(slot -> HostDrawing.texture(++handle[0], slot.pixelWidth(), slot.pixelHeight())).register()).build()) {
            v.frame(0, true);
            int turns = turn.turns, painted = handle[0];
            v.frame(16, true);
            assertEquals(20, handle[0] - painted, "全ての描き手を呼ぶフレーム");
            assertEquals(1, turn.turns - turns);
        }
        finished("閉じた後");
    }

    @Test
    void theHostMayDrawAnotherViewInsideItsPainter() {
        String shared = "<body style='margin:0'><img src='data:image/svg+xml,%3Csvg xmlns=\"http://www.w3.org/2000/svg\" width=\"8\" height=\"8\"%3E"
                + "%3Crect width=\"8\" height=\"8\" fill=\"red\"/%3E%3C/svg%3E'>inner</body>";
        double[] at = new double[1];
        try (View inner = BulixEngine.html(shared).size(16, 16).manualTime().target(BulixEngine.Target.GPU).hostDevice(HostGpu.device(device, turn)).build();
             View outer = view(PAGE, () -> inner.frame(at[0], true)).build()) {
            for (int i = 0; i < 4; i++) {
                at[0] = 16 * i;
                outer.frame(16 * i, true);
            }
            assertNotEquals(inner.texture().orElseThrow().handle(), outer.texture().orElseThrow().handle());
        }
        finished("内のビューを描き手の中で描いた後");
    }

    @Test
    void aPainterMayCloseItsView() {
        AtomicReference<View> self = new AtomicReference<>();
        View v = view(PAGE, () -> {
            if (self.get() != null) self.get().close();
        }).build();
        v.frame(0, true);
        self.set(v);
        v.window().getDocument().getElementById("h").setAttribute("style", "opacity:.5");
        v.frame(16, true);
        assertTrue(v.isClosed());
        finished("描き手の中で閉じた後");
    }

    @Test
    void aViewClosesFromAnotherThreadWithoutWaitingForTheTurn() throws Exception {
        View v = view(PAGE, () -> { }).build();
        v.frame(0, true);
        turn.answer = Answer.LATER;
        int calls = turn.calls;
        Thread other = new Thread(v::close);
        other.start();
        other.join(20_000);
        assertFalse(other.isAlive(), "番を待たずに閉じ終える");
        assertTrue(v.isClosed());
        assertEquals(calls, turn.calls);
        turn.pump();
        finished("後の番で片付けた");
    }

    @Test
    void aViewIsNotDrawnFromAThreadThatIsNotTheHosts() throws Exception {
        try (View v = view(PAGE, () -> { }).build()) {
            v.frame(0, true);
            turn.answer = Answer.LATER;
            v.window().getDocument().getElementById("h").setAttribute("style", "opacity:.5");
            assertThrows(IllegalStateException.class, () -> v.frame(16, true));
            java.util.List<String> late = new java.util.ArrayList<>();
            faults.watch = name -> {
                turn.gpu(name);
                late.add(name);
            };
            turn.pump();
            late.removeIf(name -> name.equals("enter") || name.equals("exit") || name.startsWith("消す"));
            assertEquals(java.util.List.of(), late, "後の番で動くのは片付けだけ（取り消した描画は動かない）");
            turn.answer = Answer.NOW;
            v.frame(32, true);
        }
        finished("ホストの番が戻った後");
    }
}
