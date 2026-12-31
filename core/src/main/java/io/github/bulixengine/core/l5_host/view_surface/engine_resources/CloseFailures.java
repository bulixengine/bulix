package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

/**
 * 閉じる処理の失敗を集める（計画書 §2.5 の BX-367A）: 解放の各段（寿命の通知・追加の出力・描画器・画像と動画と音の出口・書体・
 * 実行列・エンジンの一覧）を個別に試み、1 つが投げても後続を止めない。最初の失敗に後続の失敗を添えて、全て試した後に投げる。
 * 1 回の終了の中だけで使う（スレッドの間で共有しない）。
 */
public final class CloseFailures {
    private Throwable first;

    /** 失敗 {@code e} を足す（最初のものに後続を添える。同じ例外を 2 度は足さない）。 */
    public void add(Throwable e) {
        if (first == null) first = e;
        else if (first != e) first.addSuppressed(e);
    }

    /** 結果の出た {@code done} が失敗なら、その原因を足す。 */
    public void addFrom(java.util.concurrent.CompletableFuture<Void> done) {
        done.whenComplete((v, e) -> { // 結果は出ているので、このスレッドでその場で呼ぶ
            if (e != null) add(e instanceof java.util.concurrent.CompletionException c && c.getCause() != null ? c.getCause() : e);
        });
    }

    /** {@code step} を試み、投げたら足す（後続の段は続ける）。 */
    public void attempt(Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | Error e) {
            add(e);
        }
    }

    /** 集めた失敗があれば投げる（検査例外は {@code IllegalStateException} で包む）。 */
    public void throwIfAny() {
        Throwable e = first;
        if (e == null) return;
        if (e instanceof RuntimeException r) throw r;
        if (e instanceof Error err) throw err;
        throw new IllegalStateException(e);
    }

    /** 集めた失敗を {@code head} の後ろへ添えて投げる（終了が未完了のとき）。 */
    public void throwAfter(RuntimeException head) {
        if (first != null && first != head) head.addSuppressed(first);
        throw head;
    }
}
