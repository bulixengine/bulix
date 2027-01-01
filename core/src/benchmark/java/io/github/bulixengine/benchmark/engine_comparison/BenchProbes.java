package io.github.bulixengine.benchmark.engine_comparison;

import com.sun.management.GarbageCollectionNotificationInfo;

import javax.management.NotificationEmitter;
import javax.management.NotificationListener;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * 計測の窓の間の CPU 時間・確保量・GC の停止を集める（計画書 BX-331）。1 つの窓に 1 つ作り、{@link #start} と {@link #stop} で挟む。
 * CPU 時間はプロセスの全スレッド（論理のワーカー・JIT・GC を含む）、確保量は呼び出しスレッドとプロセスの全スレッドの 2 つ。
 */
final class BenchProbes {
    private final com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private final com.sun.management.OperatingSystemMXBean os =
            (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
    private final List<double[]> pauses = new ArrayList<>();
    private final List<Runnable> unsubscribe = new ArrayList<>();
    private long cpu0;
    private long cpuNs;
    private long caller0;
    private long all0;
    private boolean on;

    void start() {
        synchronized (pauses) {
            pauses.clear();
        }
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            if (!(gc instanceof NotificationEmitter em)) continue;
            NotificationListener l = (n, hb) -> {
                if (!on || !GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(n.getType())) return;
                GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from((CompositeData) n.getUserData());
                // G1 の並行の周期（"end of concurrent GC cycle" 相当）は停止ではない。停止の通知だけを数える
                if (info.getGcAction().contains("concurrent") && !info.getGcAction().contains("pause")) return;
                synchronized (pauses) {
                    pauses.add(new double[]{info.getGcInfo().getDuration()});
                }
            };
            em.addNotificationListener(l, null, null);
            unsubscribe.add(() -> {
                try {
                    em.removeNotificationListener(l);
                } catch (javax.management.ListenerNotFoundException ignored) {
                    // 既に外れている
                }
            });
        }
        caller0 = threads.getCurrentThreadAllocatedBytes();
        all0 = allThreadsAllocated();
        cpu0 = os.getProcessCpuTime();
        on = true;
    }

    /** 窓を閉じ、{@code frames} で割った値を {@code r} へ書く。 */
    void stop(int frames, TrialRecord r) {
        long cpu1 = os.getProcessCpuTime();
        long caller1 = threads.getCurrentThreadAllocatedBytes();
        long all1 = allThreadsAllocated();
        on = false;
        for (Runnable u : unsubscribe) u.run();
        unsubscribe.clear();
        cpuNs = cpu1 - cpu0;
        TrialRecord.Alloc a = new TrialRecord.Alloc();
        a.callerBytesPerFrame = (caller1 - caller0) / Math.max(1, frames);
        a.allThreadsBytesPerFrame = Math.max(0, all1 - all0) / Math.max(1, frames);
        r.alloc = a;
        synchronized (pauses) {
            r.gc.count = pauses.size();
            for (double[] p : pauses) {
                r.gc.totalMs += p[0];
                r.gc.maxMs = Math.max(r.gc.maxMs, p[0]);
            }
        }
    }

    /** 窓のプロセスの CPU 時間 ÷ フレーム数（ミリ秒）。 */
    double cpuMsPerFrame(int frames) {
        return cpuNs / 1e6 / Math.max(1, frames);
    }

    /** 生きている全スレッドの確保量の和（窓の間に終わったスレッドの分は数えない）。 */
    private long allThreadsAllocated() {
        long[] ids = threads.getAllThreadIds();
        long sum = 0;
        for (long b : threads.getThreadAllocatedBytes(ids)) if (b > 0) sum += b;
        return sum;
    }
}
