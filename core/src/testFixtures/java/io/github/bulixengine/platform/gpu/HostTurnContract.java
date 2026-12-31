package io.github.bulixengine.platform.gpu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * ホストの番の契約の筋書き（BX-398。{@link HostTurn}）。GPU の口の偽物（装置・GL・Vulkan）を替えて同じものを回す: 番の外で GPU を呼ばない、番の中で
 * ホストのコードを呼ばない、その場で動かない番では描かない、閉じる仕事は後で動いてもよく、断られたら GPU を呼ばない、どの呼び出しが失敗しても残る物が無い。
 */
public final class HostTurnContract {
    /** ホストの番の返し方。 */
    public enum Answer {
        /** その場で動かす。 */ NOW,
        /** 積んで戻る（{@link Turn#pump} が動かす）。 */ LATER,
        /** 例外で断る。 */ REFUSE,
        /** 受け取って、2 度と動かさない（文脈が消えた）。 */ NEVER
    }

    /** ホストの番の偽物。番の外の GPU の呼び出しと、番の中のホストの呼び出しを覚える。 */
    public static final class Turn implements HostTurn {
        public volatile Answer answer = Answer.NOW;
        /** 渡された仕事の数と、GPU の呼び出しの数。 */
        public int turns, calls;
        private final Deque<Runnable> waiting = new ArrayDeque<>();
        private final List<String> wrong = new ArrayList<>();
        private volatile Thread inside;

        @Override
        public void run(Runnable work) {
            turns++;
            switch (answer) {
                case NOW -> perform(work);
                case LATER -> {
                    synchronized (waiting) {
                        waiting.add(work);
                    }
                }
                case REFUSE -> throw new IllegalStateException("文脈は無い");
                case NEVER -> { }
            }
        }

        private void perform(Runnable work) {
            if (inside != null) wrong.add("番の中で番を求めた");
            inside = Thread.currentThread();
            try {
                work.run();
            } finally {
                inside = null;
            }
        }

        /** 積んだ仕事を、このスレッドで順に動かす。 */
        public void pump() {
            while (true) {
                Runnable next;
                synchronized (waiting) {
                    next = waiting.poll();
                }
                if (next == null) return;
                perform(next);
            }
        }

        /** GPU の口の偽物が、呼び出しのたびに知らせる。 */
        public void gpu(String call) {
            calls++;
            if (inside != Thread.currentThread()) wrong.add("番の外の GPU の呼び出し: " + call);
        }

        /** ホストのコード（画像の出所・描き手）が、呼ばれるたびに知らせる。 */
        public void host(String call) {
            if (inside != null) wrong.add("番の中のホストの呼び出し: " + call);
        }

        /** 約束を破った呼び出しが無いことを確かめる。 */
        public void assertKept(String when) {
            assertEquals(List.of(), wrong, when);
        }
    }

    /** GPU の口の偽物 1 つ。 */
    public interface Gpu {
        /** ホストの文脈・装置の上に面を作る（番の中で呼ばれる）。 */
        GpuSurface open();

        /** 呼び出しのたびに名前を {@code calls} へ知らせる。 */
        void watch(Consumer<String> calls);

        /** {@code n} 番目の呼び出しを失敗させる（0 なら失敗させない）。 */
        void failAt(int n);

        /** 失敗させられる呼び出しを、今までにいくつ数えたか。 */
        int calls();

        /** 作った物が全て 1 度だけ消え、ホストの状態が元のままであることを確かめる。 */
        void assertNothingLeft(String when);

        /** 番の外に出た所で、ホストの状態が元のままであることを確かめる。 */
        default void assertHostState(String when) { }
    }

    private static final int W = 96, H = 64;
    private static final String PAGE = "<body style='margin:0;background:#fff;font-size:10px'><p id=t style='margin:0'>text 1</p>"
            + "<img src='host:a' style='display:block;width:8px;height:8px'>"
            + "<div style='width:40px;height:12px;background:#369;filter:blur(2px)'></div>"
            + "<div id=m style='will-change:transform;width:20px;height:10px;background:#c34;opacity:.5'>x</div></body>";

    private final Supplier<? extends Gpu> fresh;

    private HostTurnContract(Supplier<? extends Gpu> fresh) {
        this.fresh = fresh;
    }

    /** 全ての筋書きを、{@code fresh} が作る偽物で回す。 */
    public static void check(Supplier<? extends Gpu> fresh) {
        HostTurnContract c = new HostTurnContract(fresh);
        c.drawsInsideTheTurn();
        c.refusesToDrawWhenTheTurnRunsLater();
        c.closesLaterFromAnyThread();
        c.givesUpWhenTheTurnIsRefusedOrNeverRuns();
        c.keepsNothingWhenAnyCallFails();
    }

    /** 1 つの場面: 番・偽物・文書・描画器。 */
    private static final class Stage {
        final Turn turn = new Turn();
        final Gpu gpu;
        final StandaloneHost page = new StandaloneHost(PAGE, W, H, FontResolver.FALLBACK);
        final Pixmap picture = new Pixmap(4, 4);
        int hostCalls;
        double now = 1000;
        GpuRenderBackend backend;

        Stage(Gpu gpu) {
            this.gpu = gpu;
            gpu.watch(turn::gpu);
        }

        Stage open() {
            backend = GpuBackends.renderer(GpuBackends.lent(turn, gpu::open), W, H, 1f);
            backend.resources().images(new ImageProvider() {
                @Override public ImageProvider.Image load(String src, int w, int h) { return ask(src); }
                @Override public ImageProvider.Image load(PaintItem item, int w, int h) { return ask(item.text()); }
            });
            return this;
        }

        private ImageProvider.Image ask(String src) {
            hostCalls++;
            turn.host("画像 " + src);
            gpu.assertHostState("ホストの画像の出所の中"); // 走査の途中で呼ばれたホストは、自分が置いた状態のまま描ける
            return "host:a".equals(src) ? new ImageProvider.Image(picture, 4, 4) : null;
        }

        void frame(int step) {
            page.ui().findNode("t").setTextContent("text " + step);
            page.ui().findNode("m").setStyleProperty("transform", "translate(" + step + "px,0)");
            picture.markChanged();
            page.frame(now += 16, backend, true);
        }

        void check(String when) {
            turn.assertKept(when);
            gpu.assertHostState(when);
        }
    }

    private void drawsInsideTheTurn() {
        Stage s = new Stage(fresh.get()).open();
        for (int i = 1; i <= 6; i++) {
            s.frame(i);
            s.check("フレーム " + i);
        }
        int turns = s.turn.turns;
        s.frame(7);
        assertEquals(1, s.turn.turns - turns, "描くフレーム 1 つの番の数（溜めた命令を 1 度に流す）");
        turns = s.turn.turns;
        s.page.frame(s.now += 16, s.backend, false);
        assertEquals(0, s.turn.turns - turns, "何も変わらないフレームの番の数");
        assertTrue(s.hostCalls > 0, "ホストの画像の出所を呼ぶ場面であること");
        assertNotNull(s.backend.pixmap(), "読み戻し");
        s.backend.resize(W + 16, H, 1f);
        s.page.resize(W + 16, H);
        s.frame(8);
        s.check("大きさを変えた後");
        turns = s.turn.turns;
        s.backend.close();
        s.backend.close();
        assertEquals(2, s.turn.turns - turns, "閉じる番の数（描画器の物をまとめて 1 つ、面に 1 つ）");
        s.check("閉じた後");
        s.gpu.assertNothingLeft("閉じた後");
        s.page.close();
    }

    private void refusesToDrawWhenTheTurnRunsLater() {
        Stage none = new Stage(fresh.get());
        none.turn.answer = Answer.LATER;
        assertThrows(IllegalStateException.class, none::open, "その場で動かない番では、ビューを作れない");
        none.turn.pump();
        assertEquals(0, none.turn.calls, "取り消した仕事は、後で番が来ても GPU を呼ばない");
        none.gpu.assertNothingLeft("作れなかった後");
        none.page.close();

        Stage s = new Stage(fresh.get()).open();
        s.frame(1);
        s.turn.answer = Answer.LATER;
        int calls = s.turn.calls;
        assertThrows(IllegalStateException.class, () -> s.frame(2), "その場で動かない番では描けない");
        s.turn.pump();
        s.turn.answer = Answer.NOW;
        assertTrue(s.turn.calls >= calls);
        s.backend.invalidate();
        s.frame(3);
        s.frame(4);
        s.backend.close();
        s.check("描けないフレームの後");
        s.gpu.assertNothingLeft("描けないフレームの後に閉じた");
        s.page.close();
    }

    private void closesLaterFromAnyThread() {
        Stage s = new Stage(fresh.get()).open();
        s.frame(1);
        s.frame(2);
        s.turn.answer = Answer.LATER;
        int calls = s.turn.calls;
        Throwable[] failed = new Throwable[1];
        Thread other = new Thread(() -> {
            try {
                s.backend.close();
            } catch (Throwable t) {
                failed[0] = t;
            }
        });
        other.start();
        try {
            other.join(20_000);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        assertTrue(!other.isAlive(), "閉じるのは番を待たない");
        assertEquals(null, failed[0], "ほかのスレッドから閉じる");
        assertEquals(calls, s.turn.calls, "番が来るまで GPU を呼ばない");
        s.turn.pump();
        s.check("後で閉じた");
        s.gpu.assertNothingLeft("後で閉じた");
        s.page.close();
    }

    private void givesUpWhenTheTurnIsRefusedOrNeverRuns() {
        for (Answer a : List.of(Answer.REFUSE, Answer.NEVER)) {
            Stage none = new Stage(fresh.get());
            none.turn.answer = a;
            IllegalStateException e = assertThrows(IllegalStateException.class, none::open, a.name());
            if (a == Answer.REFUSE) assertEquals("文脈は無い", e.getCause().getMessage(), "断られた理由を添える");
            assertEquals(0, none.turn.calls);
            none.page.close();

            Stage s = new Stage(fresh.get()).open();
            s.frame(1);
            s.turn.answer = a;
            int calls = s.turn.calls;
            s.backend.close(); // 投げない
            s.backend.close();
            assertEquals(calls, s.turn.calls, a + ": GPU の物はホストの文脈と一緒に消える");
            s.check(a.name());
            s.page.close();
        }
    }

    private void keepsNothingWhenAnyCallFails() {
        Stage whole = new Stage(fresh.get());
        life(whole);
        whole.gpu.assertNothingLeft("失敗なし");
        int calls = whole.gpu.calls();
        List<String> wrong = new ArrayList<>();
        for (int at = 1; at <= calls; at++) {
            Stage s = new Stage(fresh.get());
            s.gpu.failAt(at);
            try {
                life(s);
            } catch (RuntimeException injected) {
                // 残る物と状態だけを見る
            }
            try {
                s.gpu.failAt(0);
                s.check(at + " 番目の失敗");
                if (s.backend != null) {
                    s.backend.close();
                    s.backend.close();
                }
                s.check(at + " 番目の失敗の後に閉じた");
                s.gpu.assertNothingLeft(at + " 番目の失敗の後に閉じた");
            } catch (AssertionError | RuntimeException e) {
                wrong.add(at + " → " + String.valueOf(e).replace('\n', ' '));
            }
            s.page.close();
        }
        assertEquals(0, wrong.size(), () -> calls + " 箇所のうち " + wrong.size() + " 箇所:\n" + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))));
        whole.page.close();
    }

    private static void life(Stage s) {
        s.open();
        s.frame(1);
        s.frame(2);
        s.backend.pixmap();
        s.backend.close();
    }
}
