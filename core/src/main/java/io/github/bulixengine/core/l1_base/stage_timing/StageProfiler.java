package io.github.bulixengine.core.l1_base.stage_timing;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 描画パイプラインの段ごとの所要時間（と、望めば割り当て量）を集める、切り替え式の計測器。
 *
 * <p><b>持ち主</b>: 1 つのビュー（{@code EngineView}）が 1 つ持つ（BX-362C。前はプロセスに 1 つの static で、ビューを並べると混ざった）。
 * 公開の口は {@code Inspector.of(view).profile(true)}・{@code stages()}。ホストが複数のビューを 1 つの表で見たいときは、同じ実体を
 * それぞれのビューに渡す（MOD の {@code InGameProfiler}）。
 *
 * <p><b>無効のときの費用</b>: {@link #begin} は volatile の読みが 1 回だけで 0 を返し、{@link #end} は {@code t0 == 0} を見て戻る
 * （時計も配列も触らない。標本の輪は最初に記録したときに作る）。既定は無効で、{@link #enable} で有効にする。
 * 有効なときも画面の出力・描画結果には一切影響しない（時間を記録するだけ）。
 *
 * <p><b>使い方</b>:
 * <pre>{@code
 * long t0 = profiler.begin(PipelineStage.PAINT_TREE);
 * try { ... } finally { profiler.end(PipelineStage.PAINT_TREE, t0); }
 * }</pre>
 * 同じ段を入れ子にせず、1 つの段は 1 つのスレッドで測る（割り当て量の始点を段ごとに 1 つしか覚えない）。違う段の入れ子はよい。
 *
 * <p>各段は直近 {@value #RING} 回の標本を輪にして持ち、{@link #snapshot} が中央値・95 パーセンタイル・最大を出す
 * （平均だけでは GC や JIT の外れ値が見えないため）。記録は段ごとの同期で、スレッドから呼んでよい。
 */
public final class StageProfiler {

    /** 1 段ぶんの集計。時間はミリ秒、{@code allocKb} は 1 回あたりの割り当て（計測していなければ -1）。 */
    public record StageStats(PipelineStage stage, long count, double totalMs, double meanMs, double p50Ms, double p95Ms,
                             double maxMs, double lastMs, double allocKb) { }

    private static final int RING = 1024;

    private volatile boolean enabled;
    private volatile boolean trackAllocations;

    private final Stats[] stats = new Stats[PipelineStage.values().length];
    /** 段ごとの「開始時の割り当て済みバイト」（段は入れ子にせず、1 つの段は 1 つのスレッドで測る）。 */
    private final long[] allocStart = new long[PipelineStage.values().length];

    /** 何も記録しない計測器（ビューに属さない描画の既定。有効にできない）。 */
    public static final StageProfiler OFF = new StageProfiler(true);

    /** 有効にできない（{@link #OFF}）。 */
    private final boolean fixedOff;

    public StageProfiler() {
        this(false);
    }

    private StageProfiler(boolean fixedOff) {
        this.fixedOff = fixedOff;
        for (int i = 0; i < stats.length; i++) stats[i] = new Stats();
    }

    private static final class Stats {
        long[] ring;
        long count;
        long totalNs;
        long maxNs;
        long lastNs;
        long allocBytes;
        long allocCount;

        synchronized void add(long ns, long alloc) {
            if (ring == null) ring = new long[RING];
            ring[(int) (count % RING)] = ns;
            count++;
            totalNs += ns;
            lastNs = ns;
            if (ns > maxNs) maxNs = ns;
            if (alloc >= 0) {
                allocBytes += alloc;
                allocCount++;
            }
        }

        synchronized void clear() {
            count = totalNs = maxNs = lastNs = allocBytes = allocCount = 0;
            ring = null;
        }

        synchronized StageStats snapshot(PipelineStage stage) {
            int n = (int) Math.min(count, RING);
            if (n == 0 || ring == null) return new StageStats(stage, 0, 0, 0, 0, 0, 0, 0, -1);
            long[] sorted = Arrays.copyOf(ring, n);
            Arrays.sort(sorted);
            double mean = totalNs / (double) count;
            return new StageStats(stage, count, totalNs / 1e6, mean / 1e6,
                    sorted[(n - 1) / 2] / 1e6, sorted[(int) Math.min(n - 1, Math.ceil(n * 0.95) - 1)] / 1e6,
                    maxNs / 1e6, lastNs / 1e6, allocCount == 0 ? -1 : allocBytes / (double) allocCount / 1024.0);
        }
    }

    public boolean enabled() {
        return enabled;
    }

    /** 計測を有効/無効にする。無効にしても集計は残る（{@link #reset} で消す）。 */
    public void enable(boolean on) {
        if (on && fixedOff) throw new IllegalStateException("StageProfiler.OFF は有効にできない（ビューの計測器を使う）");
        enabled = on;
    }

    /** true なら {@link #begin}/{@link #end} が呼び出しスレッドの割り当て量も記録する（有効なときだけ。やや費用がある）。 */
    public void trackAllocations(boolean on) {
        trackAllocations = on;
    }

    /** 段の開始。無効なら 0 を返す（{@link #end} はそれを見て何もしない）。 */
    public long begin(PipelineStage stage) {
        if (!enabled) return 0L;
        if (trackAllocations) allocStart[stage.ordinal()] = threadAllocatedBytes();
        long t = Clock.SYSTEM.nanos();
        return t == 0L ? 1L : t; // 0 は「無効」の印なので、まず起きないが 0 を避ける
    }

    /** {@link #begin} の対。 */
    public void end(PipelineStage stage, long t0) {
        if (t0 == 0L) return;
        long ns = Clock.SYSTEM.nanos() - t0;
        long alloc = trackAllocations ? threadAllocatedBytes() - allocStart[stage.ordinal()] : -1;
        stats[stage.ordinal()].add(ns, alloc);
    }

    /** 時間だけを直接記録する（すでに自前で測っている箇所用）。無効なら何もしない。 */
    public void record(PipelineStage stage, long nanos) {
        if (!enabled) return;
        stats[stage.ordinal()].add(Math.max(0, nanos), -1);
    }

    /** 段のこれまでの合計の時間（ナノ秒。ホストが 1 フレームの中の差を取る。集計を消すと 0 に戻る）。 */
    public long totalNanos(PipelineStage stage) {
        Stats s = stats[stage.ordinal()];
        synchronized (s) {
            return s.totalNs;
        }
    }

    /** 全段の集計を消す。 */
    public void reset() {
        for (Stats s : stats) s.clear();
    }

    /** 標本のある段の集計（宣言順）。 */
    public List<StageStats> snapshot() {
        List<StageStats> out = new ArrayList<>();
        for (PipelineStage s : PipelineStage.values()) {
            StageStats st = stats[s.ordinal()].snapshot(s);
            if (st.count() > 0) out.add(st);
        }
        return out;
    }

    /** 人が読む表。 */
    public String report() {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "%-16s %8s %9s %9s %9s %9s %9s %10s%n",
                "stage", "count", "mean ms", "p50 ms", "p95 ms", "max ms", "total ms", "alloc KB"));
        for (StageStats s : snapshot()) {
            sb.append(String.format(Locale.ROOT, "%-16s %8d %9.3f %9.3f %9.3f %9.3f %9.1f %10s%n",
                    s.stage().label(), s.count(), s.meanMs(), s.p50Ms(), s.p95Ms(), s.maxMs(), s.totalMs(),
                    s.allocKb() < 0 ? "-" : String.format(Locale.ROOT, "%.1f", s.allocKb())));
        }
        return sb.toString();
    }

    private static long threadAllocatedBytes() {
        if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean t) {
            return t.getThreadAllocatedBytes(Thread.currentThread().getId());
        }
        return 0L;
    }
}
