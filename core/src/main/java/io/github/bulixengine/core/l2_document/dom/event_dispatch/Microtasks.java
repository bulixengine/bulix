package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import java.util.function.Supplier;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 文書 1 つのマイクロタスクの列と checkpoint（HTML §8.1.7.3 perform a microtask checkpoint。BX-361B）。
 *
 * <p><b>いつ動くか</b>: エンジンが利用者のコールバック（イベントのリスナー・タイマー・{@code requestAnimationFrame}・観測者・
 * {@code View#post} の仕事）を呼ぶ口は {@link #runCallback} を通り、外側に利用者のコールバックが無くなった（入れ子の深さが 0 に戻った）
 * ところで checkpoint を行う（HTML §8.1.4.4 clean up after running script）。Java の利用者のコードが JavaScript の役で、コールバックの
 * 入れ子が実行文脈の積み重ねに当たる。ホストのスレッドから直に（コールバックの外で）入れた分は、次のコールバックの終わりか、フレームの
 * 初めの checkpoint（{@code EngineView#flushInvalidation}・{@code StandaloneHost} のフレーム）で動く。</p>
 *
 * <p>{@code MutationObserver} の通知もここに入る 1 つのマイクロタスク（DOM §4.3.2 queue a mutation observer microtask: 印が立って
 * いなければ立てて、通知のマイクロタスクを 1 つ入れる）。</p>
 *
 * <p><b>スクリプトの実行系と 1 本の列</b>（BX-361C）: 文書の {@code <script>} を動かす実行系（{@code host.ScriptHost}）が
 * {@link ScriptJobs} を渡すと、入れるマイクロタスクをまず実行系へ差し出す。実行系は自分のコードが動いている間に入った分を自分の
 * ジョブの列（JS の Promise のジョブと同じ列。V8 と Blink が 1 本の列を共有するのと同じ）へ入れて受け取り、受け取らなかった分はこの列に
 * 入る。Promise のジョブと変更の通知の順が仕様どおり 1 本の FIFO になる。</p>
 *
 * <p>論理の側だけが触る（ロックを持たない）。状態は文書に閉じる（プロセスに 1 つの状態を持たない）。</p>
 */
public final class Microtasks {
    /**
     * 1 回の checkpoint で動かす数の上限。ブラウザは上限を持たず、互いに入れ合うマイクロタスク（自分の通知の中で観測中の木を変え続ける
     * {@code MutationObserver} など）で止まる。ホストを止めないよう、残りは列に残して次の checkpoint で動かす。
     */
    static final int MAX_PER_CHECKPOINT = 10_000;

    /**
     * スクリプトの実行系が持つジョブの列（BX-361C。{@code ScriptHost#enqueueMicrotask} の内部の口）。HTML のマイクロタスクの列は 1 本で、
     * JavaScript の Promise のジョブと DOM のマイクロタスク（{@code queueMicrotask}・{@code MutationObserver} の通知）が入れた順に動く。
     * 実行系が受け取った（true）マイクロタスクは実行系がジョブと同じ列で動かし、受け取らなかった分は {@link Microtasks} が持つ。
     */
    public interface ScriptJobs {
        boolean enqueue(Runnable microtask);
    }

    /** 変更の通知を待つ観測者（{@code MutationObserver}）。 */
    public interface Delivery {
        /** Window の中で作った順（知らせる順）。 */
        int order();

        /** 溜まった記録を渡す。 */
        void deliver(UserErrors errors);
    }

    /** 入れたマイクロタスク（最初に入れるまで作らない。文書ごとに持つので、使わない文書で確保しない）。 */
    private ArrayDeque<Runnable> queue;
    /** 例外の報告先（文書の持ち主が替える）。 */
    private final Supplier<UserErrors> errors;
    /** 利用者のコールバックの入れ子の深さ（0 なら外側に利用者のコードが無い）。 */
    private int depth;
    /** checkpoint の最中（入れ子の checkpoint をしない。HTML の performing a microtask checkpoint）。 */
    private boolean performing;
    /** 変更の通知のマイクロタスクを入れたか（DOM の mutation observer microtask queued）。 */
    private boolean mutationNotifyQueued;
    /** 次の通知で渡す観測者（記録か、外れた部分木への登録を持つもの。DOM の pending mutation observers）。 */
    private final List<Delivery> mutationObservers = new ArrayList<>(0);

    public Microtasks(Supplier<UserErrors> errors) {
        this.errors = errors;
    }

    /** スクリプトの実行系のジョブの列（BX-361C。{@link ScriptJobs}）。受け取らなかった分はこの列に入れる。 */
    private ScriptJobs scriptJobs;

    public void scriptJobs(ScriptJobs jobs) {
        this.scriptJobs = jobs;
    }

    public void queue(Runnable callback) {
        ScriptJobs jobs = scriptJobs;
        if (jobs != null && jobs.enqueue(callback)) return;
        if (queue == null) queue = new ArrayDeque<>();
        queue.add(callback);
    }

    /** 観測者 {@code observer} に変更の記録が入った: 通知のマイクロタスクがまだ無ければ 1 つ入れる（DOM §4.3.2）。 */
    public void queueMutationObserver(Delivery observer) {
        if (!mutationObservers.contains(observer)) mutationObservers.add(observer);
        if (mutationNotifyQueued) return;
        mutationNotifyQueued = true;
        queue(this::notifyMutationObservers);
    }

    /** DOM §4.3.2 notify mutation observers: 印を下ろし、記録を持つ観測者へ、観測者を作った順に 1 回ずつ渡す。 */
    private void notifyMutationObservers() {
        mutationNotifyQueued = false;
        List<Delivery> now = new ArrayList<>(mutationObservers);
        mutationObservers.clear();
        now.sort(Comparator.comparingInt(Delivery::order));
        for (Delivery o : now) o.deliver(errors());
    }

    public boolean hasPending() {
        return queue != null && !queue.isEmpty();
    }

    /** 利用者のコールバックを呼ぶ。外側に利用者のコードが無くなったら checkpoint を行う（例外は checkpoint の後で呼び手へ投げ直す）。 */
    public void runCallback(Runnable callback) {
        enter();
        try {
            callback.run();
        } finally {
            exit();
        }
    }

    /** 利用者のコールバックに入る（{@link #exit} と対で呼ぶ。リスナーの配送は包みを作らずにこちらを使う）。 */
    void enter() {
        depth++;
    }

    /** 利用者のコールバックを出る。外側に利用者のコードが無くなったら checkpoint を行う。 */
    void exit() {
        if (--depth == 0) checkpoint();
    }

    /** checkpoint: 列が空になるまで（上限まで）入れた順に動かす。中で入れた分も動かす。例外は報告して次へ進む。 */
    public void checkpoint() {
        if (performing || !hasPending()) return;
        performing = true;
        try {
            for (int n = 0; n < MAX_PER_CHECKPOINT; n++) {
                Runnable task = queue.poll();
                if (task == null) break;
                try {
                    task.run();
                } catch (RuntimeException e) {
                    errors().report(io.github.bulixengine.host.ErrorReport.Source.MICROTASK, "", e);
                }
            }
        } finally {
            performing = false;
        }
    }

    /** 文書を閉じた: 残りを捨てる（閉じた後は動かさない）。 */
    public void clear() {
        if (queue != null) queue.clear();
        mutationNotifyQueued = false;
        mutationObservers.clear();
        scriptJobs = null;
    }

    /** この文書の利用者のコードの例外の受け口。 */
    public UserErrors errors() {
        return errors.get();
    }
}
