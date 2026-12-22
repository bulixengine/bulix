package io.github.bulixengine.common.host;

import java.util.ArrayDeque;

/**
 * 1 つのビューの拡張が頼んだ片付け（{@code ExtensionContext#onClose}。M6f-10）。頼んだ逆の順に 1 度だけ動かす。ビューを作るスレッドが足し、
 * 閉じるスレッドが動かす（{@link ViewLifecycle} の錠が 1 本ずつ通す）。
 */
final class ExtensionCleanup {
    private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();

    synchronized void add(Runnable task) {
        tasks.push(task);
    }

    private synchronized Runnable next() {
        return tasks.poll();
    }

    /** 残っている片付けを全て動かす（1 つが投げても続け、失敗は {@code failures} へ）。 */
    void run(CloseFailures failures) {
        for (Runnable t; (t = next()) != null; ) failures.attempt(t);
    }

    /** {@code cause} の後始末として全て動かし、失敗は {@code cause} に添える。 */
    void runAfter(Throwable cause) {
        for (Runnable t; (t = next()) != null; ) {
            try {
                t.run();
            } catch (RuntimeException | Error e) {
                if (e != cause) cause.addSuppressed(e);
            }
        }
    }
}
