package io.github.bulixengine.core.l5_host.live_view.loop_and_timers;

import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * 1 つの {@code EngineView} が持つ {@code requestAnimationFrame} / {@code setTimeout} / {@code setInterval} の登録簿。
 * ID はプロセス全体で一意なので、{@code cancel*} は所有者が分からなくても登録簿ごとに試せる。
 * 文書（セッション）を閉じると {@link #clear()} で全登録が消える。
 *
 * <p>タイマーの時刻は持ち主のビューの時計（{@code EngineView#clock}。テストは {@code Clock.Manual}）で読む（BX-235A）。実時間の時計を
 * 直に読むと、描くフレームが遅いほど毎フレームにタイマーが入り、テストで決まった時刻に再現できない。</p>
 */
public final class UiTimers {


    public static final class RafCallback {
        public final int id;
        public final String sessionId;
        public final Consumer<Double> callback;
        /** 同じフレームの先のコールバックが取り消した（取り出した後の {@code cancelAnimationFrame}。HTML §8.10 の cancelled）。 */
        boolean cancelled;

        public RafCallback(int id, String sessionId, Consumer<Double> callback) {
            this.id = id;
            this.sessionId = sessionId;
            this.callback = callback;
        }
    }

    /** 予約 1 つ。並びは期限の早い順で、同じ期限は登録の順（番号は登録の順に増える）。 */
    public static final class TimerTask implements Comparable<TimerTask> {
        public final int id;
        public final String sessionId;
        public final Runnable runnable;
        public final double intervalMs;
        public final boolean recurring;
        public double nextExecutionTime;

        /** {@code dueMs} は最初に実行する時刻（登録簿の時計のミリ秒）。 */
        public TimerTask(int id, String sessionId, Runnable runnable, double dueMs, double intervalMs, boolean recurring) {
            this.id = id;
            this.sessionId = sessionId;
            this.runnable = runnable;
            this.intervalMs = intervalMs;
            this.recurring = recurring;
            this.nextExecutionTime = dueMs;
        }

        @Override
        public int compareTo(TimerTask o) {
            int byTime = Double.compare(nextExecutionTime, o.nextExecutionTime);
            return byTime != 0 ? byTime : Integer.compare(id, o.id);
        }
    }

    private final String sessionId;
    /** タイマーの時計（ミリ秒）。持ち主のビューの時計を読む。 */
    private final DoubleSupplier millis;
    private final java.util.function.Supplier<UserErrors> errors;
    private final Map<Integer, RafCallback> rafCallbacks = new ConcurrentHashMap<>();
    private final Map<Integer, TimerTask> timers = new ConcurrentHashMap<>();
    /** タイマーを最後に動かした時刻（登録簿の時計のミリ秒。まだ動かしていなければ {@code Double#NEGATIVE_INFINITY}）。 */
    private double lastRunMs = Double.NEGATIVE_INFINITY;
    /** 今呼んでいるフレームの animation frame コールバック（呼んでいない間は null。論理の側だけが読み書きする）。 */
    private List<RafCallback> running;

    /**
     * タイマー・{@code requestAnimationFrame} の番号の出所（ビューが文書をまたいで渡すので、前の文書の番号で次の文書のタイマーは消えない）。
     */
    private final AtomicInteger nextId;

    /** {@code millis} はタイマーの時計（ミリ秒）。登録と {@link #runDueTimers} がこの時計で時刻を読む。{@code errors} はコールバックの例外の受け口。 */
    public UiTimers(String sessionId, AtomicInteger ids, DoubleSupplier millis, java.util.function.Supplier<UserErrors> errors) {
        this.nextId = java.util.Objects.requireNonNull(ids, "ids");
        this.errors = java.util.Objects.requireNonNull(errors, "errors");
        this.sessionId = sessionId != null ? sessionId : "";
        this.millis = java.util.Objects.requireNonNull(millis, "millis");
    }

    public Map<Integer, RafCallback> rafCallbacks() {
        return rafCallbacks;
    }

    public Map<Integer, TimerTask> timers() {
        return timers;
    }

    public boolean isEmpty() {
        return rafCallbacks.isEmpty() && timers.isEmpty();
    }

    /** 次の描画フレームを待つ {@code requestAnimationFrame} があるか（あれば次のフレームが要る）。 */
    public boolean hasAnimationFrames() {
        return !rafCallbacks.isEmpty();
    }

    /**
     * いちばん早いタイマーの時刻（登録簿の時計のミリ秒。無ければ {@code Double#POSITIVE_INFINITY}）。BX-338: タイマーがあるだけでは次のフレームを
     * 頼まず、この時刻に起きる（タイマーの数に比例。フレームごとではなく、論理の側が仕事を片付けたときに読む）。前に動かした時から {@code gapMs} は
     * 空ける（見えないビューの間引き。0 なら空けない。BX-376）。
     */
    public double nextDueMs(double gapMs) {
        double due = Double.POSITIVE_INFINITY;
        for (TimerTask t : timers.values()) due = Math.min(due, t.nextExecutionTime);
        return gapMs > 0 ? Math.max(due, lastRunMs + gapMs) : due;
    }

    /** 次の描画フレームの直前に 1 回だけ呼ばれるコールバックを登録する。 */
    public int requestAnimationFrame(Consumer<Double> callback) {
        if (callback == null) return -1;
        int id = nextId.getAndIncrement();
        rafCallbacks.put(id, new RafCallback(id, sessionId, callback));
        return id;
    }

    public boolean cancelAnimationFrame(int id) {
        if (rafCallbacks.remove(id) != null) return true;
        List<RafCallback> batch = running;
        if (batch == null) return false;
        for (RafCallback raf : batch) { // 今のフレームで取り出した分（後のコールバックは動かさない）
            if (raf.id == id && !raf.cancelled) {
                raf.cancelled = true;
                return true;
            }
        }
        return false;
    }

    public int setTimeout(Runnable runnable, double delayMs) {
        if (runnable == null) return -1;
        int id = nextId.getAndIncrement();
        timers.put(id, new TimerTask(id, sessionId, runnable, millis.getAsDouble() + Math.max(0, delayMs), 0, false));
        return id;
    }

    public boolean clearTimeout(int id) {
        return timers.remove(id) != null;
    }

    public int setInterval(Runnable runnable, double intervalMs) {
        if (runnable == null) return -1;
        int id = nextId.getAndIncrement();
        double interval = Math.max(1, intervalMs);
        timers.put(id, new TimerTask(id, sessionId, runnable, millis.getAsDouble() + interval, interval, true));
        return id;
    }

    public boolean clearInterval(int id) {
        return timers.remove(id) != null;
    }

    /** 溜まっている animation frame コールバックを、頼んだ順（番号の順）に取り出して空にする。 */
    public List<RafCallback> drainAnimationFrames() {
        if (rafCallbacks.isEmpty()) return List.of();
        List<RafCallback> batch = new ArrayList<>(rafCallbacks.values());
        rafCallbacks.clear();
        if (batch.size() > 1) batch.sort(java.util.Comparator.comparingInt(r -> r.id)); // 表の並びは番号の順とは限らない
        return batch;
    }

    /**
     * 溜まっている animation frame コールバックを {@code timestampMs} で、頼んだ順に呼ぶ（HTML §8.10 run the animation frame callbacks）。
     * 中で頼んだ分は次のフレーム、中で取り消した同じフレームの後のコールバックは呼ばない。
     */
    public void runAnimationFrames(double timestampMs) {
        runDrained(drainAnimationFrames(), timestampMs);
    }

    /** 複数の登録簿の animation frame をまとめて 1 バッチにして呼ぶ（全登録簿を先に空にする）。 */
    public static void runAnimationFrames(Iterable<UiTimers> all, double timestampMs) {
        List<UiTimers> owners = new ArrayList<>();
        List<List<RafCallback>> batches = new ArrayList<>();
        for (UiTimers t : all) {
            List<RafCallback> batch = t.drainAnimationFrames();
            if (batch.isEmpty()) continue;
            owners.add(t);
            batches.add(batch);
        }
        for (int i = 0; i < owners.size(); i++) owners.get(i).runDrained(batches.get(i), timestampMs);
    }

    private void runDrained(List<RafCallback> batch, double timestampMs) {
        if (batch.isEmpty()) return;
        running = batch;
        try {
            runBatch(batch, timestampMs);
        } finally {
            running = null;
        }
    }

    private void runBatch(List<RafCallback> batch, double timestampMs) {
        for (RafCallback raf : batch) {
            if (raf.cancelled) continue;
            try {
                raf.callback.accept(timestampMs);
            } catch (Throwable t) {
                errors.get().report(io.github.bulixengine.host.ErrorReport.Source.ANIMATION_FRAME, "", t);
            }
        }
    }

    /**
     * 時計の差し替え（{@code StandaloneHost#clock}）: 別の時計の時刻は比べられないので、待っているタイマーの時刻を {@code deltaMs} だけ
     * ずらし、残りの待ち時間を保つ。
     */
    public void shiftClock(double deltaMs) {
        for (TimerTask task : timers.values()) task.nextExecutionTime += deltaMs;
        lastRunMs += deltaMs;
    }

    /**
     * 時刻が来たタイマーを、期限の早い順（同じ期限は登録の順）に 1 つずつ実行する（登録簿の時計で読む。HTML §8.6 の timer initialization
     * steps: 期限の早いタスクが先に入る）。先に動いたタイマーが消したタイマーは、期限を迎えていても動かさない。前に動かした時から
     * {@code gapMs} が経っていなければ、まだ動かさない（{@link #nextDueMs}）。
     */
    public void runDueTimers(double gapMs) {
        if (timers.isEmpty()) return;
        double now = millis.getAsDouble();
        if (gapMs > 0 && now < lastRunMs + gapMs) return;
        List<TimerTask> due = new ArrayList<>();
        for (TimerTask task : timers.values()) if (now >= task.nextExecutionTime) due.add(task);
        if (due.isEmpty()) return;
        lastRunMs = now;
        if (due.size() > 1) due.sort(null);
        for (TimerTask task : due) {
            if (timers.get(task.id) != task) continue; // 先に動いたタイマーが消した
            if (!task.recurring) {
                timers.remove(task.id);
            } else {
                task.nextExecutionTime = now + task.intervalMs;
            }
            try {
                task.runnable.run();
            } catch (Throwable t) {
                errors.get().report(io.github.bulixengine.host.ErrorReport.Source.TIMER, "", t);
            }
        }
    }
}
