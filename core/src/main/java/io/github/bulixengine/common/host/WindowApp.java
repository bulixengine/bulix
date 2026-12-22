package io.github.bulixengine.common.host;

import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowSystem;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.text.font.FontSources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 窓の系 1 つの上の窓（複数）を回す（計画書 §3.8 M6c ①）: 出来事を配り、閉じるよう求められた窓を閉じ、残りの窓のフレームを描く。
 * 描くものが無い間は、出来事・知らせ（{@link WindowSystem#wakeUp}）・いちばん早いタイマーの期限まで眠る（M6a-1。静止した画面は起きない）。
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

    public WindowApp(WindowSystem system, Clock clock) {
        this.system = system;
        this.clock = clock;
    }

    public WindowSystem system() {
        return system;
    }

    /** 窓を開いて {@code view} を出す（{@link WindowedView}。受け取った物は窓と一緒に閉じる）。 */
    public WindowedView open(WindowSpec spec, StandaloneHost view, FontSources fonts) {
        return add(new WindowedView(system, spec, view, fonts, clock));
    }

    /** 公開の {@code View} の中身 {@code view} を窓に出す（窓を閉じてもビューは閉じない。{@link ViewWindow}。M6f-7W）。 */
    WindowedView openBorrowed(WindowSpec spec, StandaloneHost view) {
        return add(new WindowedView(system, spec, view, null, clock, false));
    }

    private WindowedView add(WindowedView w) {
        windows.add(w);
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
            if (windows.get(i).closeRequested()) windows.remove(i).close();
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
    long idleWaitMs() {
        double wait = IDLE_CAP_MS;
        for (WindowedView w : windows) wait = Math.min(wait, w.untilWakeMs());
        return wait == 0 ? IDLE_WAIT_MS : ViewClock.sleepMs(wait);
    }

    /** 残りの窓と系を閉じる。 */
    @Override
    public void close() {
        RuntimeException first = null;
        for (int i = windows.size() - 1; i >= 0; i--) {
            try {
                windows.remove(i).close();
            } catch (RuntimeException e) {
                if (first == null) first = e;
            }
        }
        try {
            system.close();
        } catch (RuntimeException e) {
            if (first == null) first = e;
        }
        if (first != null) throw first;
    }
}
