package io.github.bulixengine.test_support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;

/** 終了と並行する仕事の試験（BX-367A）の待ち方: 実時間で眠らず、ラッチとスレッドの状態で順を決める。 */
public final class ThreadWaits {
    private ThreadWaits() {
    }

    /** {@code latch} が開くまで待つ（割り込まれても待ち続け、戻る前に割り込みの印を戻す。閉じる側の割り込みで止まる仕事を作る）。 */
    public static void awaitUninterruptibly(CountDownLatch latch) {
        boolean interrupted = false;
        while (true) {
            try {
                latch.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    /** {@code t} が待ち（論理の側の仕事・描画の側の仕事が終わるのを待つ）に入るまで待つ。待たずに戻ったら失敗にする。 */
    public static void waitUntilParked(Thread t) {
        while (t.isAlive() && t.getState() != Thread.State.WAITING && t.getState() != Thread.State.BLOCKED) Thread.onSpinWait();
        assertTrue(t.isAlive(), "待たずに戻った: " + t.getName());
    }
}
