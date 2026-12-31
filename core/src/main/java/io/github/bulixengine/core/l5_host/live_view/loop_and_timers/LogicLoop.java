package io.github.bulixengine.core.l5_host.live_view.loop_and_timers;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l1_base.primitives.Clock;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 1 つのビューの論理のスレッド（BX-273。計画書 §3.5c ①②・§1.17 の後の決定 CE）: DOM と {@code signal} の変更・イベントのハンドラ・タイマー・
 * 入力の振り分け・再スタイルとレイアウトとシーンの組み立て・同期のレイアウトの問いは、全てここに入れた仕事として 1 つずつ順に動く
 * （Web のメインスレッドに当たる）。仕事を動かすのはホストが渡す実行器で、窓のホストはワーカーのスレッド（{@link #worker}）を、テストと
 * 埋め込みは呼び手のスレッドで回す実行器（{@link #CALLER}）を渡す。経路はどちらも同じで、違うのは仕事がどのスレッドで動くかだけ。
 *
 * <p>入れた仕事は入れた順に、前の仕事が終わってから動く（実行器がスレッドを並べても重ならない）。仕事の中から入れた仕事は、今の仕事が
 * 終わった後に動く（入れ子にしない）。呼び手のスレッドで回すときは、入れた呼び手がそのまま全部を片付けてから戻る。仕事はビューを作った
 * ときの文脈（{@link EngineContext#current()}）の中で動く。</p>
 *
 * <p>状態は持たない（ビューの状態はビューに閉じる。static の可変の欄を持たない）。</p>
 *
 * <p><b>照会は仕事を作らない（BX-338。決定 DK）</b>: 片付けていない仕事の数（{@link #pendingWork}）はフレームの頼み
 * （{@link #postFrame}）を数えず、答えだけを読む口（{@link #read}）は仕事を入れない。仕事を片付け終えるたびに（どちらの実行器でも）
 * {@link #afterDrain} の口を呼び、ホストはそこで「まだ組むものがあるか」と次の期限を公開する。キューの長さ・待ち時間・処理時間は
 * {@link #stats} で読む。</p>
 *
 * <p><b>描く側は、ほかのスレッドの仕事を引き受けない（BX-408）</b>: 呼び手のスレッドで回すとき、列に仕事を入れたスレッドは、その時に列にある全部を
 * 片付ける。だから描く側は仕事を入れず、知らせを置くだけにする（{@link #leave}。論理の側が、次に動く初めに読む: {@link #takeNotices}）。答えを読む
 * 間（{@link #read}）に入った仕事は、入れたスレッドが、読み終わるのを待って自分で動かす。仕事を入れる 2 つのスレッドが重なったときだけ、先に動かして
 * いる側が後の分も動かす。</p>
 */
public final class LogicLoop {
    /** 呼び手のスレッドで仕事を動かす実行器（テスト・埋め込み。入れた呼び手が論理のスレッドになる）。 */
    public static final Executor CALLER = Runnable::run;

    private final Executor executor;
    private final EngineContext context;
    /** 自分で作ったワーカー（閉じるときに止める）。ホストが渡した実行器なら null。 */
    private final ExecutorService owned;
    /**
     * 入れた仕事と、入れた時刻（待ち時間を測る。測らなければ -1）・仕事か（フレームの頼みは {@link #pendingWork} に数えない）。呼び手の
     * スレッドで回すときの仕事は包まずに入れる（入れた呼び手がすぐ動かすので待ち時間は無い。仕事ごとに確保しない）。
     */
    private record Entry(Runnable task, long at, boolean work) {}

    /** {@link Entry} か、包んでいない仕事（{@code Runnable}）。 */
    private final ConcurrentLinkedQueue<Object> queue = new ConcurrentLinkedQueue<>();
    /** 入れてまだ終わっていない仕事の数（フレームの頼みを除く。動いている最中を含む）。 */
    private final AtomicInteger pendingWork = new AtomicInteger();
    /** 動いている仕事をまだ {@link #pendingWork} に数えているか（論理のスレッドだけが触る。{@link #finishTask}）。 */
    private boolean counting;
    /** 入れてまだ動き始めていない数（フレームの頼みを含む）と、その最大。 */
    private final AtomicInteger queued = new AtomicInteger();
    private final AtomicInteger maxQueued = new AtomicInteger();
    private final AtomicLong processed = new AtomicLong();
    private final AtomicLong maxWaitNs = new AtomicLong();
    private final AtomicLong busyNs = new AtomicLong();
    private final Clock clock = Clock.SYSTEM;
    /** 論理の側の使われ方: 空いている・仕事を片付けている（実行器に頼んだ時から。新しく頼まない）・呼び手が答えを読んでいる（{@link #read}）。 */
    private enum Use { FREE, RUNS, READS }

    private final AtomicReference<Use> use = new AtomicReference<>(Use.FREE);
    /** 答えを読む途中で、読んでいるスレッドが自分で仕事を入れたか（そのスレッドだけが触る。読み終えたら片付ける）。 */
    private boolean postedInRead;
    /** 置かれた知らせ（{@link #leave}。種類ごとに最後の 1 つ。この表の錠の中で触る）と、あるか。 */
    private final Map<Object, Runnable> notices = new LinkedHashMap<>();
    private volatile boolean noticed;
    /** 今仕事を動かしているスレッド（論理のスレッド。動いていなければ null）。 */
    private volatile Thread running;
    /** ワーカーで動いた仕事が投げた例外の受け手（既定はログ。呼び手のスレッドで動いた仕事の例外は、入れた呼び手へ投げ直す）。 */
    private final UserErrors errors;
    /** 仕事を片付け終えるたびに論理のスレッドで呼ぶ（ホストが「まだ組むものがあるか」と次の期限を描画の側へ公開する。どちらの実行器でも呼ぶ）。 */
    private volatile Runnable afterDrain = () -> { };
    /** 結果を待っている呼び手の数（{@link #await}。0 なら片付け終えても知らせない）と、待つ合図の錠。 */
    private final AtomicInteger awaiting = new AtomicInteger();
    private final Object idle = new Object();

    public LogicLoop(Executor executor) {
        this(executor, UserErrors.LOG);
    }

    /** {@link #LogicLoop(Executor)} で、入れた呼び手へ投げ直せない例外を {@code errors} へ報告する形。 */
    public LogicLoop(Executor executor, UserErrors errors) {
        this(executor, null, errors);
    }

    private LogicLoop(Executor executor, ExecutorService owned, UserErrors errors) {
        this.executor = Objects.requireNonNull(executor, "executor");
        this.owned = owned;
        this.context = EngineContext.current();
        this.errors = errors;
    }

    /** 名前 {@code name} のデーモンのワーカーのスレッド 1 本で動く論理のスレッド（{@link #close} で止める）。 */
    public static LogicLoop worker(String name) {
        return worker(name, UserErrors.LOG);
    }

    /** {@link #worker(String)} で、仕事が投げた例外を {@code errors} へ報告する形。 */
    public static LogicLoop worker(String name, UserErrors errors) {
        ExecutorService ex = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
        return new LogicLoop(ex, ex, errors);
    }

    /** 仕事を片付け終えるたびに（論理のスレッドで）呼ぶ口を替える。 */
    public void afterDrain(Runnable hook) {
        afterDrain = Objects.requireNonNull(hook, "hook");
    }

    /** 呼び手のスレッドで仕事を動かすか（{@link #CALLER}。論理の側の答えは {@link #read} がその場で読めるので、公開しなくてよい）。 */
    public boolean runsOnCaller() {
        return executor == CALLER;
    }

    /** 今のスレッドが論理のスレッドとして仕事を動かしている最中か。 */
    public boolean onLogicThread() {
        return running == Thread.currentThread();
    }

    /**
     * 今のスレッドが論理の側として DOM を触ってよいか（BX-360）: 論理のスレッドとして仕事を動かしている最中か、呼び手のスレッドで回す実行列で
     * ほかのスレッドが仕事を動かしていない（呼び手がそのまま論理の側）。
     */
    public boolean mayTouchLogic() {
        Thread r = running;
        return r == Thread.currentThread() || executor == CALLER && r == null;
    }

    /**
     * 片付けていない仕事・フレームの頼みがあるか（動いている最中を含む）。偽なら、呼ぶ前に入れた仕事は全て済んでいる: 列を先に読むので、空に見えた
     * 仕事はもう取り出されていて、取り出したスレッドは済ませるまで印を下ろさない（逆に読むと、2 つを読む間に取り出された仕事を見落とす。BX-390）。
     */
    public boolean busy() {
        return !queue.isEmpty() || use.get() != Use.FREE;
    }

    /** 入れてまだ終わっていない仕事の数（入力・ほかのスレッドからの仕事。動いている最中を含む。{@link #postFrame} のフレームの頼みは数えない）。 */
    public int pendingWork() {
        return pendingWork.get();
    }

    /**
     * 動いている仕事を、もう {@link #pendingWork} に数えない（論理のスレッドで、仕事の結果を渡す直前に呼ぶ。2 度目からは何もしない）: 結果を
     * 受け取ったスレッドに、済んだ仕事が「まだ片付けていない」と見えないようにする。
     */
    public void finishTask() {
        if (!counting || !onLogicThread()) return;
        counting = false;
        pendingWork.decrementAndGet();
    }

    /** 仕事を入れる（どのスレッドからでもよい。入れた順に動く）。終わるまで {@link #pendingWork} に数える。 */
    public void post(Runnable task) {
        enqueue(task, true);
    }

    /**
     * フレームの頼み（ホストの 1 フレームの論理の側）を入れる（{@link #post} と同じ順に動く）。{@link #pendingWork} に数えない: フレームの
     * 頼みそのものは「次のフレームが要る」理由にならない（数えると、頼みが頼みを呼んで静止した画面を起こし続ける）。
     */
    public void postFrame(Runnable task) {
        enqueue(task, false);
    }

    private void enqueue(Runnable task, boolean work) {
        Objects.requireNonNull(task, "task");
        if (work) pendingWork.incrementAndGet();
        boolean caller = executor == CALLER;
        queue.add(caller && work ? task : new Entry(task, caller ? -1 : clock.nanos(), work));
        maxQueued.accumulateAndGet(queued.incrementAndGet(), Math::max);
        schedule();
    }

    /**
     * 描く側（とどのスレッドからでもよい口）から論理の側への知らせ（BX-408）: 呼び手のスレッドで回すときは、{@code apply} を動かさずに置く。論理の側が
     * 次に動く初めに、置いた順に読む（{@link #takeNotices}）。同じ {@code kind} の知らせは、後のものが前のものに代わる。論理のスレッドの上からと、
     * ワーカーで回すときは、描くスレッドが仕事を引き受けることは無いので、入れた順に動く仕事にする。
     *
     * @return 置いただけか（ホストは、論理の側が次に動く時を作る）
     */
    public boolean leave(Object kind, Runnable apply) {
        if (executor != CALLER || onLogicThread()) {
            post(apply);
            return false;
        }
        synchronized (notices) {
            notices.put(kind, apply);
            noticed = true;
        }
        return true;
    }

    /** まだ読んでいない知らせがあるか。 */
    public boolean noticed() {
        return noticed;
    }

    /** 置かれた知らせを読む（論理の側で、仕事と、組み立てと、組んだ形への問いの前に）。失敗は、知らせと関わらない呼び手へ投げずに報告する。 */
    public void takeNotices() {
        if (!noticed) return;
        List<Runnable> all;
        synchronized (notices) {
            all = List.copyOf(notices.values());
            notices.clear();
            noticed = false;
        }
        for (Runnable apply : all) {
            try {
                run(apply);
            } catch (Throwable e) {
                errors.report(io.github.bulixengine.host.ErrorReport.Source.TASK, "", e);
            }
        }
    }

    /**
     * 論理の側の値を読むだけの問い（BX-338。決定 DK。仕事を入れない）: 論理のスレッドの上から呼んだか、呼び手のスレッドで回す論理のスレッドが
     * 空いていれば {@code logic} を（呼び手がそのまま論理のスレッドになって）、そうでなければ {@code published}（論理の側が仕事を片付けるたびに
     * 公開した値）を返す。読む間にほかのスレッドが入れた仕事は、引き受けない（入れたスレッドが、読み終わるのを待って動かす: {@link #schedule}）。
     */
    public <T> T read(Supplier<T> logic, Supplier<T> published) {
        if (onLogicThread()) return logic.get();
        if (executor == CALLER && queue.isEmpty() && use.compareAndSet(Use.FREE, Use.READS)) return readHeld(logic);
        return published.get();
    }

    /**
     * 呼び手のスレッドで回す論理のスレッドが空くのを待って、{@code logic} を {@link #read} と同じに読む（画素を読む口のように、今の答えが要る描く側。
     * ほかのスレッドの仕事が終わるのは待つが、引き受けはしない）。
     */
    public <T> T readWhenFree(Supplier<T> logic) {
        if (executor != CALLER) throw new IllegalStateException("ワーカーの答えは、公開した値から読む");
        if (onLogicThread()) return logic.get();
        while (!use.compareAndSet(Use.FREE, Use.READS)) awaitEnd(use.get());
        return readHeld(logic);
    }

    /** 論理のスレッドの代わりになって {@code logic} を読む（{@link Use#READS} を取った後）。 */
    private <T> T readHeld(Supplier<T> logic) {
        running = Thread.currentThread();
        try {
            return EngineContext.current() == context ? logic.get() : inContext(logic);
        } finally {
            boolean mine = postedInRead;
            postedInRead = false;
            running = null;
            use.set(Use.FREE);
            wakeAwaiters();
            if (mine) schedule();
        }
    }

    /**
     * キューの測り（BX-338。計画書 §3.6 BX-338 ③）。
     *
     * @param pendingWork  入れてまだ終わっていない仕事（フレームの頼みを除く）
     * @param queued       入れてまだ動き始めていない数（フレームの頼みを含む）
     * @param maxQueued    {@code queued} の最大
     * @param processed    動かした数（フレームの頼みを含む）
     * @param oldestWaitNs 今いちばん長く待っている仕事の待ち時間（無ければ 0）
     * @param maxWaitNs    入れてから動き始めるまでの待ち時間の最大
     * @param busyNs       仕事を動かした時間の合計
     */
    public record Stats(int pendingWork, int queued, int maxQueued, long processed, long oldestWaitNs, long maxWaitNs, long busyNs) {}

    /** 今のキューの測り（どのスレッドから読んでもよい。仕事を入れない）。 */
    public Stats stats() {
        long oldest = queue.peek() instanceof Entry head && head.at() >= 0 ? Math.max(0, clock.nanos() - head.at()) : 0;
        return new Stats(pendingWork.get(), queued.get(), maxQueued.get(), processed.get(), oldest, maxWaitNs.get(), busyNs.get());
    }

    /**
     * 論理のスレッドの答えを待たずに聞く（決定 CE の ②）: 仕事 {@code logic} を入れ、呼び手が戻るまでに済んだ（論理のスレッドの上から呼んだ・
     * 呼び手のスレッドで回す実行器）ならその答えを、済んでいなければ {@code fromFrame}（ホストが描いている確定したフレームから答える）を返す。
     * 描画のスレッドは論理の側を待たない。
     */
    public <T> T answer(Supplier<T> logic, Supplier<T> fromFrame) {
        if (onLogicThread()) return logic.get();
        if (executor == CALLER && queue.isEmpty() && use.compareAndSet(Use.FREE, Use.RUNS)) {
            // 呼び手のスレッドで回す論理のスレッドが空いている: 呼び手がそのまま論理のスレッドになって答える（包みを作らない。順は入れたのと同じ）
            running = Thread.currentThread();
            T out;
            try {
                takeNotices();
                out = EngineContext.current() == context ? logic.get() : inContext(logic);
            } finally {
                running = null;
                use.set(Use.FREE);
                wakeAwaiters(); // 答えが投げて、入った仕事を誰も片付けないまま戻るときも、待つ呼び手が片付ける
            }
            if (!queue.isEmpty()) schedule(); // 答えの中から入れた仕事
            return out;
        }
        CompletableFuture<T> f = new CompletableFuture<>();
        post(() -> { // 答えの要る入力（スクロール・文字・錨へ寄せる）。値を読むだけの問いは {@link #read}
            try {
                f.complete(logic.get());
            } catch (RuntimeException | Error e) {
                f.completeExceptionally(e);
                throw e;
            }
        });
        return f.isDone() ? f.join() : fromFrame.get();
    }

    private void schedule() { schedule(Thread.currentThread()); }

    /**
     * 列の仕事を片付け始める。動かしているスレッドが居れば、そのスレッドが続けて片付ける。答えを読んでいるだけのスレッド（{@link #read}）は片付けないので、
     * 読み終わるのを待って、このスレッドが片付ける。
     *
     * @param caller 失敗を投げ直す相手（仕事を入れたスレッド。片付けの続きを自分で頼むワーカーには居ないので null）
     */
    private void schedule(Thread caller) {
        while (!use.compareAndSet(Use.FREE, Use.RUNS)) {
            Use now = use.get();
            if (now == Use.RUNS) return;
            if (now == Use.READS && onLogicThread()) {
                postedInRead = true;
                return;
            }
            awaitEnd(Use.READS);
        }
        try {
            if (executor == CALLER) drain(caller); // 呼び手のスレッドで回す: 包みを作らずに片付ける
            else executor.execute(() -> drain(caller));
        } catch (RuntimeException e) {
            use.set(Use.FREE);
            wakeAwaiters();
            throw e;
        }
    }

    /** ほかのスレッドの {@code held} が終わるまで待つ（列に仕事があれば次の {@link #read} は始まらないので、仕事を入れた側が待つのは 1 回の問いの間だけ）。 */
    private void awaitEnd(Use held) {
        if (held == Use.FREE) return;
        boolean interrupted = false;
        awaiting.incrementAndGet();
        synchronized (idle) {
            while (use.get() == held) {
                try {
                    idle.wait();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        awaiting.decrementAndGet();
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void drain(Thread caller) {
        boolean inline = Thread.currentThread() == caller;
        running = Thread.currentThread();
        Throwable failed = null;
        try {
            Object item;
            while ((item = queue.poll()) != null) {
                queued.decrementAndGet();
                Entry e0 = item instanceof Entry e ? e : null;
                Runnable task = e0 != null ? e0.task() : (Runnable) item;
                boolean work = e0 == null || e0.work();
                counting = work;
                long start = clock.nanos();
                if (e0 != null && e0.at() >= 0) maxWaitNs.accumulateAndGet(start - e0.at(), Math::max);
                takeNotices();
                try {
                    run(task);
                } catch (Throwable e) {
                    if (inline) { // 呼び手のスレッドで動いた: 入れた呼び手へ投げ直す（残りの仕事は次に入れたときに動く）
                        failed = e;
                        break;
                    }
                    errors.report(io.github.bulixengine.host.ErrorReport.Source.TASK, "", e);
                } finally {
                    finishTask();
                    processed.incrementAndGet();
                    busyNs.addAndGet(clock.nanos() - start);
                }
            }
            if (failed == null) afterDrain.run();
        } finally {
            running = null;
            use.set(Use.FREE);
            wakeAwaiters(); // 呼び手のスレッドの片付けが仕事の失敗で途中で戻ったら、残りは待つ呼び手が片付ける
        }
        if (failed != null) {
            if (failed instanceof RuntimeException r) throw r;
            if (failed instanceof Error err) throw err;
            throw new IllegalStateException(failed);
        }
        if (!queue.isEmpty()) schedule(inline ? caller : null); // 片付け終えてから印を下ろすまでの間に入った仕事
    }

    /**
     * 論理のスレッドの外から、入れた仕事の結果 {@code done} が出るまで待つ（BX-367A。ビューの終了が文書を外し終えるのを待つ）。呼び手の
     * スレッドで回す実行列で片付けるスレッドが居ない（前の片付けが仕事の失敗で途中で戻った）なら、待つ呼び手が論理のスレッドになって残りを
     * 片付ける。そのとき仕事が投げた例外は {@code failures} へ渡して待ち続ける。時間の上限は持たない（実時計を読まない）。
     *
     * @param interruptible 割り込まれたら待つのをやめて {@code InterruptedException} を投げるか（false なら待ち続け、戻る前に割り込みの印を戻す）
     * @throws java.lang.IllegalStateException 論理のスレッドの上から呼んだ（自分の仕事を待つと終わらない）
     */
    public void await(CompletableFuture<?> done, Consumer<Throwable> failures, boolean interruptible) throws InterruptedException {
        if (onLogicThread()) throw new IllegalStateException("論理の側の仕事の中からは、論理の側の仕事を待たない");
        awaiting.incrementAndGet();
        boolean interrupted = false;
        try {
            done.whenComplete((v, e) -> wakeAwaiters());
            while (!done.isDone()) {
                boolean help;
                synchronized (idle) {
                    if (done.isDone()) break;
                    help = use.get() == Use.FREE && !queue.isEmpty();
                    if (!help) {
                        try {
                            idle.wait();
                        } catch (InterruptedException e) {
                            if (interruptible) throw e;
                            interrupted = true;
                        }
                    }
                }
                if (help) {
                    try {
                        schedule();
                    } catch (java.util.concurrent.RejectedExecutionException e) {
                        throw new IllegalStateException("論理の実行列は止まっていて、待つ仕事を動かせない", e);
                    } catch (RuntimeException | Error e) {
                        failures.accept(e); // 呼び手のスレッドで片付けた別の仕事の失敗（待つ仕事はまだ残る）
                    }
                }
            }
        } finally {
            awaiting.decrementAndGet();
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    /**
     * 呼び手のスレッドで回す実行列で、ここまでに入れた仕事が済むまで待つ: ほかのスレッドが論理の側を動かしている間に入れた仕事は、その
     * スレッドが動かす。入れた呼び手がその場で片付けたとき・論理の側の上・ワーカーで回す実行列では待たない。
     */
    public void awaitCaller() {
        if (executor != CALLER || onLogicThread() || !busy()) return;
        CompletableFuture<Void> done = new CompletableFuture<>();
        Throwable[] failed = {null};
        postFrame(() -> done.complete(null));
        try {
            await(done, e -> failed[0] = failed[0] == null ? e : failed[0], false);
        } catch (InterruptedException e) {
            throw new AssertionError(e); // 割り込まれても待ち続ける呼び方
        }
        if (failed[0] instanceof RuntimeException e) throw e; // 待つ間に、このスレッドが片付けた仕事の失敗
        if (failed[0] instanceof Error e) throw e;
    }

    /** 待っている呼び手（{@link #await}）を起こす（片付けを終えた・待つ結果が出た）。待つ呼び手が居なければ錠を取らない。 */
    private void wakeAwaiters() {
        if (awaiting.get() == 0) return;
        synchronized (idle) {
            idle.notifyAll();
        }
    }

    private <T> T inContext(Supplier<T> logic) {
        Object[] out = new Object[1];
        EngineContext.runWith(context, () -> out[0] = logic.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private void run(Runnable t) {
        if (EngineContext.current() == context) t.run();
        else EngineContext.runWith(context, t);
    }

    /**
     * 自分で作ったワーカーなら、入っている仕事を片付けてから止める（最大 {@code waitMs} ミリ秒待つ）。ホストが渡した実行器は止めない。
     */
    public void close(long waitMs) {
        if (owned == null) return;
        owned.shutdown();
        try {
            if (!owned.awaitTermination(waitMs, TimeUnit.MILLISECONDS)) owned.shutdownNow();
        } catch (InterruptedException e) {
            owned.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
