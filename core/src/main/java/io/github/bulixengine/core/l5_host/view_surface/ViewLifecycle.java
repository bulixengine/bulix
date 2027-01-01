package io.github.bulixengine.core.l5_host.view_surface;

import io.github.bulixengine.core.l5_host.view_surface.engine_resources.CloseFailures;
import java.util.function.BooleanSupplier;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.api.ViewLifecycleListener;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * 1 つのビュー（{@link EngineSurface}）の寿命の購読と、終了の手順（計画書 §2.5 の BX-367A）。終了は要求と解放完了を分ける:
 * <ol>
 *   <li>要求（1 度だけ）: 閉じた印を立て、{@code onClosed} を全ての購読へ出し、論理の側の実行列の終わりに文書を外す仕事を入れる。</li>
 *   <li>待ち: 今動いている論理の側の仕事が終わり、文書を外し終える（{@code onDocumentDetached} を 1 度）まで待つ。上限は持たず、割り込まれたら
 *       解放せずに投げる。呼び直すと続きを待つ。</li>
 *   <li>解放: 購読を外し、描画の側の通知が配り終わるのを待ち、ビューの資源を個別に閉じ、エンジンの一覧から抜ける。</li>
 * </ol>
 * 通知と解放の失敗は後続を止めず、全て試した後に最初の失敗へ後続を添えて投げる。状態はビューに閉じる（static の可変の欄を持たない）。
 */
final class ViewLifecycle {

    /** ビューが終了の手順に渡す段（{@link #close}）。 */
    interface Steps {
        /** 閉じ始める: 論理の側に文書を外す仕事を入れ、外し終えたら完了する結果を返す（入れる間に片付けた別の仕事の失敗は {@code failures} へ）。 */
        CompletableFuture<Void> begin(Consumer<Throwable> failures);

        /** {@code done} が出るまで待つ（論理の側の外から。割り込まれたら投げる）。 */
        void await(CompletableFuture<Void> done, Consumer<Throwable> failures) throws InterruptedException;

        /** 資源を個別に閉じる（失敗は {@code failures} へ足して続ける）。 */
        void release(CloseFailures failures);

        /** エンジンの一覧から抜ける（解放が失敗しても必ず呼ぶ）。 */
        void unregister();
    }

    final List<ViewLifecycleListener> listeners = new CopyOnWriteArrayList<>();
    /** 閉じ始めた（以後は仕事・入力・フレームを受けない。ビュー・入力の口・論理の側〔{@code StandaloneHost#closing}〕が共有する 1 つの印）。 */
    private final AtomicBoolean closed;
    /** 終了の要求・待ち・解放を 1 本ずつ通す錠。 */
    private final ReentrantLock lock = new ReentrantLock();
    /** 論理の側が文書を外し終えたら完了する結果（{@link #lock} の中で読み書きする。閉じ始める前は null）。 */
    private CompletableFuture<Void> teardown;
    /** 閉じ始めてから解放を終えるまでの失敗（{@link #lock} の中で読み書きする）。 */
    private CloseFailures failures;
    /** 解放を終えた（2 度目からの {@link #close} は何もしない）。 */
    private volatile boolean released;
    /** 論理の側の通知が投げた失敗（論理の側だけが読み書きする。全ての購読へ出した後、その仕事の終わりか終了で投げる）。 */
    private RuntimeException notifyFailure;

    ViewLifecycle(AtomicBoolean closed) {
        this.closed = closed;
    }

    boolean released() {
        return released;
    }

    /** 購読を足す（閉じ始めた後なら足さない: もう知らせず、閉じたビューに受け手を残さない）。 */
    void add(ViewLifecycleListener l) {
        listeners.add(l);
        if (closed.get()) listeners.remove(l); // 閉じる側は印を立ててから一覧を空にする
    }

    /**
     * 論理の側: 通知を今の全ての購読へ 1 度ずつ出す。1 つが投げても後続へ出し、失敗は文書の入れ替えを途中で止めずに覚えておき、その仕事の
     * 終わり（{@link #rethrowNotifyFailure}）か終了（{@link #close}）で投げる。
     */
    void notifyLogic(Consumer<ViewLifecycleListener> event) {
        for (ViewLifecycleListener l : listeners) {
            try {
                event.accept(l);
            } catch (RuntimeException e) {
                if (notifyFailure == null) notifyFailure = e;
                else notifyFailure.addSuppressed(e);
            }
        }
    }

    /** 描画の側の通知（{@link #notifyRender}）を配る間の錠。終了はこれが空くのを待ってから解放する。 */
    private final ReentrantLock delivering = new ReentrantLock();

    /**
     * 描画の側（と窓のスレッド）の通知を今の全ての購読へ出す（BX-374）。閉じ始めたら残りへは出さず、{@link #close} は配っている最中の 1 つが
     * 戻るのを待つので、閉じ終えた後には何も届かない。1 つが投げても後続へ出し、最初の失敗を呼び手へ投げる（残りは suppressed）。
     */
    void notifyRender(Consumer<ViewLifecycleListener> event) {
        CloseFailures failures = new CloseFailures();
        delivering.lock();
        try {
            for (ViewLifecycleListener l : listeners) {
                if (closed.get()) break;
                failures.attempt(() -> event.accept(l));
            }
        } finally {
            delivering.unlock();
        }
        failures.throwIfAny();
    }

    /** 論理の側: 覚えた通知の失敗があれば投げる（文書を替え終えた仕事の終わり）。 */
    void rethrowNotifyFailure() {
        RuntimeException e = notifyFailure;
        notifyFailure = null;
        if (e != null) throw e;
    }

    /** 描いている入れ子の深さと、描き終えたら終了の続きを行うか（どちらも描画の側の錠の中だけで変える。{@link #draw}）。 */
    private int drawing;
    private boolean closeAfterDraw;

    /**
     * 描く仕事 {@code body} を描画の側の錠 {@code renderLock} の中で行い、描いたかを返す（閉じた後なら描かずに false）。描き手・ホストの書体・
     * 画像の出所が仕事の中からこのビューを閉じたら、描き終えて錠を離してから {@code close} で終了の続き（解放）を行う（BX-398）。
     */
    boolean draw(Object renderLock, Runnable close, BooleanSupplier body) {
        boolean drew;
        try {
            synchronized (renderLock) { // 描く間は閉じる側が描画器・画像・音の出口を閉じない（BX-367A）
                if (closed.get()) return false; // 待つ間に閉じた
                drawing++;
                try {
                    drew = body.getAsBoolean();
                } finally {
                    drawing--;
                }
            }
        } catch (RuntimeException | Error e) {
            if (closeAfterDraw && drawing == 0) {
                OwnedResources rest = new OwnedResources();
                rest.own(close::run);
                rest.closeAfter(e);
            }
            throw e;
        }
        if (closeAfterDraw && drawing == 0) close.run();
        return drew;
    }

    /**
     * 終了の手順（{@code steps} はビューの段。論理の側の外から呼ぶこと: ビューが確かめる）。描画の側の仕事・通知の中（{@code rendering} か、
     * {@link #notifyRender} が配っている購読）から呼び、別のスレッドがもう閉じている最中なら、待たずに戻る（閉じる側がこちらの終わるのを待つ。
     * 続きは閉じる側が行う。BX-374）。描いている途中（{@link #draw} の中）なら、文書を外すところまで進めて戻り、解放は描き終えてから行う。
     */
    void close(boolean rendering, Steps steps) {
        if (!rendering && !delivering.isHeldByCurrentThread()) lock.lock();
        else if (!lock.tryLock()) return;
        try {
            if (released) return;
            if (teardown == null) {
                if (closed.get()) return; // 同じスレッドの onClosed の中から閉じた（外側の close が続ける）
                closed.set(true);
                CloseFailures f = new CloseFailures();
                failures = f;
                for (ViewLifecycleListener l : listeners) f.attempt(l::onClosed);
                teardown = steps.begin(f::add);
            }
            if (rendering && drawing > 0) {
                closeAfterDraw = true;
                return;
            }
            CloseFailures f = failures;
            try {
                steps.await(teardown, f::add);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("close() は論理の側の仕事が終わるのを待つ間に割り込まれた。閉じた印は立てたまま資源は"
                        + "解放していない。close() を呼び直すと続きを待って解放する", e);
            }
            f.addFrom(teardown);
            if (notifyFailure != null) f.add(notifyFailure); // 論理の側の通知の失敗（外し終えた後に読む）
            notifyFailure = null;
            listeners.clear(); // 閉じた後は知らせない
            delivering.lock(); // 配っている最中の 1 つが戻るのを待つ（残りへは出さない）
            delivering.unlock();
            try {
                steps.release(f);
            } finally {
                released = true;
                f.attempt(steps::unregister);
            }
            f.throwIfAny();
        } finally {
            lock.unlock();
        }
    }
}
