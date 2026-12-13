package com.nishiyu.enderframelib.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 1 つの {@link EngineView} が持つ {@code requestAnimationFrame} / {@code setTimeout} / {@code setInterval} の登録簿。
 * ID はプロセス全体で一意なので、{@code cancel*} は所有者が分からなくても登録簿ごとに試せる。
 * 文書（セッション）を閉じると {@link #clear()} で全登録が消える。
 *
 * <p>タイマーの時刻は持ち主のビューの時計（{@code EngineView#clock}。テストは {@code Clock.Manual}）で読む（M3b-4.25a）。実時間の時計を
 * 直に読むと、描くフレームが遅いほど毎フレームにタイマーが入り、テストで決まった時刻に再現できない。</p>
 */
public final class UiTimers {

    private static final Logger LOGGER = LoggerFactory.getLogger(UiTimers.class);

    public static final class RafCallback {
        public final int id;
        public final String sessionId;
        public final Consumer<Double> callback;

        public RafCallback(int id, String sessionId, Consumer<Double> callback) {
            this.id = id;
            this.sessionId = sessionId;
            this.callback = callback;
        }
    }

    public static final class TimerTask {
        public final int id;
        public final String sessionId;
        public final Runnable runnable;
        public final long intervalMs;
        public final boolean recurring;
        public long nextExecutionTime;

        /** {@code dueMs} は最初に実行する時刻（登録簿の時計のミリ秒）。 */
        public TimerTask(int id, String sessionId, Runnable runnable, long dueMs, long intervalMs, boolean recurring) {
            this.id = id;
            this.sessionId = sessionId;
            this.runnable = runnable;
            this.intervalMs = intervalMs;
            this.recurring = recurring;
            this.nextExecutionTime = dueMs;
        }
    }

    private final String sessionId;
    /** タイマーの時計（ミリ秒）。持ち主のビューの時計を読む。 */
    private final LongSupplier millis;
    private final Map<Integer, RafCallback> rafCallbacks = new ConcurrentHashMap<>();
    private final Map<Integer, TimerTask> timers = new ConcurrentHashMap<>();

    /** このビューのタイマー・{@code requestAnimationFrame} の番号（M4-2b でプロセス共有の数えからビューの欄にした。番号は文書ごとに一意であれば足りる）。 */
    private final AtomicInteger nextId = new AtomicInteger(1);

    /** {@code millis} はタイマーの時計（ミリ秒）。登録と {@link #runDueTimers} がこの時計で時刻を読む。 */
    public UiTimers(String sessionId, LongSupplier millis) {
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
     * いちばん早いタイマーの時刻（登録簿の時計のミリ秒。無ければ {@link Long#MAX_VALUE}）。M6a-1: タイマーがあるだけでは次のフレームを
     * 頼まず、この時刻に起きる（タイマーの数に比例。フレームごとではなく、論理の側が仕事を片付けたときに読む）。
     */
    public long nextDueMs() {
        long due = Long.MAX_VALUE;
        for (TimerTask t : timers.values()) due = Math.min(due, t.nextExecutionTime);
        return due;
    }

    /** 次の描画フレームの直前に 1 回だけ呼ばれるコールバックを登録する。 */
    public int requestAnimationFrame(Consumer<Double> callback) {
        if (callback == null) return -1;
        int id = nextId.getAndIncrement();
        rafCallbacks.put(id, new RafCallback(id, sessionId, callback));
        return id;
    }

    public boolean cancelAnimationFrame(int id) {
        return rafCallbacks.remove(id) != null;
    }

    public int setTimeout(Runnable runnable, long delayMs) {
        if (runnable == null) return -1;
        int id = nextId.getAndIncrement();
        timers.put(id, new TimerTask(id, sessionId, runnable, millis.getAsLong() + Math.max(0, delayMs), 0, false));
        return id;
    }

    public boolean clearTimeout(int id) {
        return timers.remove(id) != null;
    }

    public int setInterval(Runnable runnable, long intervalMs) {
        if (runnable == null) return -1;
        int id = nextId.getAndIncrement();
        long interval = Math.max(1, intervalMs);
        timers.put(id, new TimerTask(id, sessionId, runnable, millis.getAsLong() + interval, interval, true));
        return id;
    }

    public boolean clearInterval(int id) {
        return timers.remove(id) != null;
    }

    public void clear() {
        rafCallbacks.clear();
        timers.clear();
    }

    /** 溜まっている animation frame コールバックを取り出して空にする。 */
    public List<RafCallback> drainAnimationFrames() {
        if (rafCallbacks.isEmpty()) return List.of();
        List<RafCallback> batch = new ArrayList<>(rafCallbacks.values());
        rafCallbacks.clear();
        return batch;
    }

    /** 溜まっている animation frame コールバックを {@code timestampMs} で呼ぶ。 */
    public void runAnimationFrames(double timestampMs) {
        runBatch(drainAnimationFrames(), timestampMs);
    }

    /** 複数の登録簿の animation frame をまとめて 1 バッチにして呼ぶ（全登録簿を先に空にする）。 */
    public static void runAnimationFrames(Iterable<UiTimers> all, double timestampMs) {
        List<RafCallback> batch = new ArrayList<>();
        for (UiTimers t : all) batch.addAll(t.drainAnimationFrames());
        if (!batch.isEmpty()) runBatch(batch, timestampMs);
    }

    private static void runBatch(List<RafCallback> batch, double timestampMs) {
        for (RafCallback raf : batch) {
            try {
                raf.callback.accept(timestampMs);
            } catch (Throwable t) {
                LOGGER.error("requestAnimationFrame callback failed for session: {}", raf.sessionId, t);
            }
        }
    }

    /**
     * 時計の差し替え（{@code StandaloneHost#clock}）: 別の時計の時刻は比べられないので、待っているタイマーの時刻を {@code deltaMs} だけ
     * ずらし、残りの待ち時間を保つ。
     */
    public void shiftClock(long deltaMs) {
        for (TimerTask task : timers.values()) task.nextExecutionTime += deltaMs;
    }

    /** 時刻が来たタイマーを実行する（登録簿の時計で読む）。 */
    public void runDueTimers() {
        if (timers.isEmpty()) return;
        long now = millis.getAsLong();
        for (TimerTask task : new ArrayList<>(timers.values())) {
            if (now < task.nextExecutionTime) continue;
            if (!task.recurring) {
                timers.remove(task.id);
            } else {
                task.nextExecutionTime = now + task.intervalMs;
            }
            try {
                task.runnable.run();
            } catch (Throwable t) {
                LOGGER.error("Timer callback failed for session: {}", task.sessionId, t);
            }
        }
    }
}
