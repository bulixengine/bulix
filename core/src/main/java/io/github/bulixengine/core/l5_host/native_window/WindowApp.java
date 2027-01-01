package io.github.bulixengine.core.l5_host.native_window;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.view_surface.view_ports.ViewClock;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.window.WindowSpec;
import io.github.bulixengine.spi.window.WindowSystem;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.font.FontSources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * 窓の系 1 つの上の窓（複数）を回す（計画書 §3.8 BX-259 ①）: 出来事を配り、閉じるよう求められた窓を閉じ、残りの窓のフレームを描く。
 * 描くものが無い間は、出来事・知らせ（{@link WindowSystem#wakeUp}）・いちばん早いタイマーの期限まで眠る（BX-338。静止した画面は起きない）。
 * 全ての窓が閉じたら {@link #run()} が戻る。窓を開いたスレッドだけが触る。
 */
public final class WindowApp implements AutoCloseable {
    /** フレームが要るのに描けなかった（窓が前の絵を出している・論理のスレッドがまだ組んでいる）ときに眠る長さ（ms。次のフレームの頃）。 */
    static final long IDLE_WAIT_MS = 8;
    /**
     * 何も待っていないときに眠る上限（ms）。起こす知らせ（入力・論理のスレッドの仕事の終わり・画像と書体の到着）は全て窓の系を起こすので、
     * これは知らせの漏れに対する保険（漏れても 1 秒で追いつく）。静止した画面はこの間隔でも論理のスレッドに仕事を入れない。
     */
    static final long IDLE_CAP_MS = 1000;

    private final WindowSystem system;
    private final Clock clock;
    private final List<WindowedView> windows = new ArrayList<>();
    /** 窓の系と、その後に開いた窓（閉じるのは逆順。1 つが閉じられなくても残りを閉じる）。 */
    private final OwnedResources mine = new OwnedResources();

    /** 窓の系 {@code system} を受け取って持つ（{@link #close} で閉じる）。 */
    public WindowApp(WindowSystem system, Clock clock) {
        this.system = mine.own(system);
        this.clock = clock;
    }

    public WindowSystem system() {
        return system;
    }

    /** 窓を開いて {@code view} を出す（{@link WindowedView}。受け取った物は窓と一緒に閉じる）。 */
    public WindowedView open(WindowSpec spec, StandaloneHost view, FontSources fonts) {
        return add(new WindowedView(system, spec, clock, WindowContent.owned(view, fonts, () -> { }), null));
    }

    /**
     * 中身を待たずに窓を開く（BX-407B）: 回るたびに {@code content} に聞き、null でなくなったら出す。{@code content} が投げた例外は {@link #step()} から
     * 呼び手へ出る。
     */
    WindowedView open(WindowSpec spec, Supplier<WindowContent> content) {
        return add(new WindowedView(system, spec, clock, null, content));
    }

    /** 開いた窓の持ち主になる（閉じた後に開いた窓は、その場で閉じて投げる）。 */
    private WindowedView add(WindowedView w) {
        windows.add(mine.own(w));
        return w;
    }

    /** 開いている窓。 */
    public List<WindowedView> windows() {
        return Collections.unmodifiableList(windows);
    }

    /** 1 回り: 出来事を配り、閉じるよう求められた窓を閉じ、残りの窓のフレームを描く。どれかを描いたか。 */
    public boolean step() {
        system.pollEvents();
        for (int i = windows.size() - 1; i >= 0; i--) {
            if (windows.get(i).closeRequested()) mine.release(windows.remove(i));
        }
        double now = clock.now();
        boolean drew = false;
        for (WindowedView w : windows) drew |= w.tick(now);
        return drew;
    }

    /** 全ての窓が閉じるまで回す。 */
    public void run() {
        while (!windows.isEmpty()) {
            if (!step() && !windows.isEmpty()) system.waitEvents(idleWaitMs());
        }
    }

    /** 描かなかった回りの後に眠る長さ: 窓のうちいちばん早く起きたいものまで（今フレームが要るのに描けなかったら次のフレームの頃）。 */
    public long idleWaitMs() {
        double wait = IDLE_CAP_MS;
        for (WindowedView w : windows) wait = Math.min(wait, w.untilWakeMs());
        return wait == 0 ? IDLE_WAIT_MS : ViewClock.sleepMs(wait);
    }

    /** 残りの窓を新しい順に閉じてから、窓の系を閉じる（1 つが失敗しても残りを閉じる）。2 度目からは何もしない。 */
    @Override
    public void close() {
        windows.clear();
        mine.close();
    }
}
