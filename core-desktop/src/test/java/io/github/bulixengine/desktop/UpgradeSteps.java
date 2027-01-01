package io.github.bulixengine.desktop;

import io.github.bulixengine.spi.gpu.GpuSurface;
import io.github.bulixengine.spi.window.GpuUpgrade;
import io.github.bulixengine.spi.window.PlatformWindow;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 試験の道具（BX-407C）: {@link GpuUpgrade} の用意のスレッドと窓のスレッドを、片方ずつ動かす。呼び出しの順がいつも同じなので、失敗の位置を 1 つずつ
 * 変えて回せる。エンジンの側の受け渡し（{@code Preparation}）と同じ約束に従う: 受け取られなかった面は、用意のスレッドが閉じる。
 */
public final class UpgradeSteps {
    private UpgradeSteps() {
    }

    /**
     * 用意し、{@code take} なら窓につなぐ（偽なら受け取らない）。用意・つなぎ・片付けの失敗は、用意のスレッドが終わってから投げる。
     *
     * @param made 用意できた面で、用意のスレッドが行うこと（描画器を組む代わり）
     */
    public static void run(GpuUpgrade upgrade, PlatformWindow window, boolean take, java.util.function.Consumer<? super GpuSurface> made) {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        CompletableFuture<Boolean> taken = new CompletableFuture<>();
        Throwable[] failed = new Throwable[1];
        Thread maker = new Thread(() -> {
            try {
                upgrade.prepare(surface -> {
                    try {
                        made.accept(surface);
                    } catch (Throwable t) {
                        surface.close();
                        throw t;
                    }
                    ready.complete(null);
                    if (!taken.join()) surface.close();
                });
            } catch (Throwable t) {
                failed[0] = t;
            } finally {
                ready.completeExceptionally(new IllegalStateException("用意できなかった"));
            }
        }, "upgrade-steps");
        maker.start();
        Throwable thrown = null;
        try {
            ready.join();
            if (take) upgrade.attach(window);
            taken.complete(take);
        } catch (Throwable t) {
            thrown = t instanceof CompletionException ? null : t; // 用意の失敗は failed に入る
            taken.complete(false);
        }
        try {
            maker.join();
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
        if (thrown == null) thrown = failed[0];
        else if (failed[0] != null) thrown.addSuppressed(failed[0]);
        if (thrown instanceof RuntimeException e) throw e;
        if (thrown instanceof Error e) throw e;
        if (thrown != null) throw new AssertionError(thrown);
    }
}
