package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.text.font.FontSources;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 窓の系 1 つの上の窓（複数）を回す（計画書 §3.8 M6c ①）: 出来事を配り、閉じるよう求められた窓を閉じ、残りの窓のフレームを描く。
 * 描くものが無い間は出来事か次のフレームの頃まで眠る。全ての窓が閉じたら {@link #run()} が戻る。窓を開いたスレッドだけが触る。
 */
public final class WindowApp implements AutoCloseable {
    /** 描くものが無いときに眠る上限（ms。動いているページの次のフレームの頃）。 */
    static final long IDLE_WAIT_MS = 8;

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
        WindowedView w = new WindowedView(system, spec, view, fonts, clock);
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
        long now = clock.millis();
        boolean drew = false;
        for (WindowedView w : windows) drew |= w.tick(now);
        return drew;
    }

    /** 全ての窓が閉じるまで回す。 */
    public void run() {
        while (!windows.isEmpty()) {
            if (!step() && !windows.isEmpty()) system.waitEvents(IDLE_WAIT_MS);
        }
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
