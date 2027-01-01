package io.github.bulixengine.benchmark.game_play;

import com.sun.management.ThreadMXBean;
import io.github.bulixengine.demo.voxel.VoxelGame;
import io.github.bulixengine.demo.voxel.VoxelReplay;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.OfficialExtensions;
import io.github.bulixengine.host.ResourceUsage;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

/**
 * BX-213L の計測器: ブロックのゲーム（{@code demo.voxel}）を決まった台本で遊び、描画のスレッド・論理の側・塊を組むスレッドの 1 フレームの時間と確保を測る。
 * 3D のある回と無い回（同じ頁・同じ入力で世界を映さない）を交互に回し、描画の差を 3D の費用とみなす。時間は記録で、判定には使わない。
 *
 * <p>論理の側はビューのワーカーで動かす（MOD と同じく描画のスレッドの外）。GL はホストの GLFW の文脈を共有して描く（Minecraft と同じ形）。</p>
 *
 * <pre>gradlew :core-desktop:voxelBench --args="gl|vulkan [回数 [半径 [幅 高さ [Hz]]]]"</pre>
 */
public final class VoxelBench {
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final String[] PHASES = {"読み込み", "歩く・壊す・置く", "持ち物", "メニュー", "看板", "また歩く"};
    private static final int[] FROM = {0, 60, VoxelReplay.BAG, VoxelReplay.MENU, VoxelReplay.SIGN, VoxelReplay.AGAIN};

    /** 1 フレームの値の列（ナノ秒・バイト）。 */
    private static final class Run {
        final long[] draw = new long[VoxelReplay.FRAMES], drawBytes = new long[VoxelReplay.FRAMES];
        final long[] logic = new long[VoxelReplay.FRAMES], logicBytes = new long[VoxelReplay.FRAMES];
        final long[] gpu = new long[VoxelReplay.FRAMES];
        final int[] commits = new int[VoxelReplay.FRAMES];
        String memory;
    }

    public static void main(String[] args) throws Exception {
        GpuApi api = args.length > 0 && args[0].equals("vulkan") ? GpuApi.VULKAN : GpuApi.GL;
        int rounds = number(args, 1, 3), radius = number(args, 2, 8), w = number(args, 3, 1280), h = number(args, 4, 720), hz = number(args, 5, 144);
        long window = 0;
        if (api == GpuApi.GL) {
            if (!GLFW.glfwInit()) throw new IllegalStateException("GLFW を使えない");
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            window = GLFW.glfwCreateWindow(64, 64, "voxel bench", 0, 0);
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            System.out.println("GL " + GL11.glGetString(GL11.GL_RENDERER));
        }
        System.out.printf(Locale.ROOT, "%s %dx%d 半径 %d %d Hz / 1 回 %d フレーム%n", api, w, h, radius, hz, VoxelReplay.FRAMES);
        play(api, window, radius, w, h, 0); // 暖機（待たずに回す）
        play(api, window, -1, w, h, 0);
        Run[] with = new Run[rounds], without = new Run[rounds];
        for (int i = 0; i < rounds; i++) {
            with[i] = play(api, window, radius, w, h, hz);
            without[i] = play(api, window, -1, w, h, hz);
        }
        for (int p = 0; p < PHASES.length; p++) {
            int from = FROM[p], to = p + 1 < FROM.length ? FROM[p + 1] : VoxelReplay.FRAMES;
            System.out.printf("%n[%s]%n", PHASES[p]);
            row("描画 3D あり", with, r -> r.draw, from, to, 1e6);
            row("描画 3D なし", without, r -> r.draw, from, to, 1e6);
            row("描画+GPU 待ち あり", with, r -> r.gpu, from, to, 1e6);
            row("論理 3D あり", with, r -> r.logic, from, to, 1e6);
            row("論理 3D なし", without, r -> r.logic, from, to, 1e6);
            row("描画の確保 KB あり", with, r -> r.drawBytes, from, to, 1024);
            row("描画の確保 KB なし", without, r -> r.drawBytes, from, to, 1024);
            row("論理の確保 KB あり", with, r -> r.logicBytes, from, to, 1024);
            row("論理の確保 KB なし", without, r -> r.logicBytes, from, to, 1024);
        }
        for (int i = 0; i < rounds; i++) worst(i, with[i]);
        System.out.println("\n形の取り込み " + with[0].commits[VoxelReplay.FRAMES - 1] + " 回（うち読み込み " + with[0].commits[59] + "）");
        System.out.println("あり " + with[rounds - 1].memory + "\nなし " + without[rounds - 1].memory);
        if (window != 0) GLFW.glfwDestroyWindow(window);
    }

    private static int number(String[] args, int i, int otherwise) { return args.length > i ? Integer.parseInt(args[i]) : otherwise; }

    private static Run play(GpuApi api, long window, int radius, int w, int h, int hz) throws Exception {
        Run run = new Run();
        ExecutorService builders = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "voxel-builder");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        View.Builder b = BulixEngine.html(Files.readString(Path.of("core-demo/src/main/resources/voxel/voxel.html"))).size(w, h).manualTime().workerThread()
                .target(BulixEngine.Target.GPU).gpu(api).extension(OfficialExtensions.scene3d());
        if (window != 0) b.hostDevice(HostGpu.openGl(Runnable::run)); // 計測のスレッドは、ホストの窓のコンテキストを現在にしたまま
        long me = Thread.currentThread().threadId();
        try (View v = b.build()) {
            VoxelGame[] game = new VoxelGame[1];
            v.post(x -> game[0] = VoxelGame.in(v, builders, 4, radius)).join();
            VoxelReplay replay = new VoxelReplay(w, h);
            long start = System.nanoTime(), period = hz == 0 ? 0 : 1_000_000_000L / hz;
            for (int n = 0; n < VoxelReplay.FRAMES; n++) {
                int at = n;
                while (System.nanoTime() < start + n * period) LockSupport.parkNanos(Math.max(1, (start + n * period - System.nanoTime()) / 2));
                long[] mark = new long[2];
                replay.at(n, v.input()::dispatch);
                v.post(x -> {
                    mark[1] = THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId());
                    mark[0] = System.nanoTime();
                });
                v.stepLogic(n * 1000.0 / 60);
                var done = v.post(x -> {
                    run.logic[at] = System.nanoTime() - mark[0];
                    run.logicBytes[at] = THREADS.getThreadAllocatedBytes(Thread.currentThread().threadId()) - mark[1];
                    run.commits[at] = game[0].commits();
                });
                done.join(); // 前のフレームと混ざらないように、論理の側が終わってから描く（時間は別々に測る）
                var frame = v.frames().committed().orElseThrow();
                long bytes = THREADS.getThreadAllocatedBytes(me), t0 = System.nanoTime();
                v.render(frame, n * 1000.0 / 60);
                run.draw[n] = System.nanoTime() - t0;
                run.drawBytes[n] = THREADS.getThreadAllocatedBytes(me) - bytes;
                if (window != 0) GL11.glFinish();
                run.gpu[n] = System.nanoTime() - t0;
            }
            run.memory = memory(v);
            String png = System.getProperty("voxel.png");
            if (png != null && radius >= 0) v.writePng(Path.of(png));
        } finally {
            builders.shutdownNow();
        }
        return run;
    }

    private static String memory(View v) {
        ResourceUsage u = v.resourceUsage();
        for (int i = 0; i < 3; i++) System.gc();
        Runtime r = Runtime.getRuntime();
        long direct = 0;
        for (BufferPoolMXBean p : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) if (p.getName().equals("direct")) direct = p.getMemoryUsed();
        return String.format(Locale.ROOT, "ヒープ %.1f MB・direct %.1f MB・GPU %.1f MB（最大 %.1f）・CPU の資源 %.1f MB %s", (r.totalMemory() - r.freeMemory()) / 1e6,
                direct / 1e6, u.gpuBytes() / 1e6, u.gpuPeak() / 1e6, u.cpuBytes() / 1e6, u.categories());
    }

    /** 描画の遅いフレーム（番号:描画 ms/その前に取り込んだ形の数/確保 KB）。 */
    private static void worst(int round, Run r) {
        Integer[] order = new Integer[VoxelReplay.FRAMES];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> Long.compare(r.draw[b], r.draw[a]));
        StringBuilder s = new StringBuilder("\n遅いフレーム（" + (round + 1) + " 回目）:");
        for (int i = 0; i < 10; i++) {
            int n = order[i];
            s.append(String.format(Locale.ROOT, " %d:%.1f/%d/%d", n, r.draw[n] / 1e6, r.commits[n] - (n == 0 ? 0 : r.commits[n - 1]), r.drawBytes[n] / 1024));
        }
        System.out.print(s);
    }

    private interface Values {
        long[] of(Run r);
    }

    /** 全部の回をまとめた p50・p95・p99・最大。 */
    private static void row(String name, Run[] runs, Values values, int from, int to, double unit) {
        long[] all = new long[(to - from) * runs.length];
        for (int i = 0; i < runs.length; i++) System.arraycopy(values.of(runs[i]), from, all, i * (to - from), to - from);
        Arrays.sort(all);
        StringBuilder s = new StringBuilder("  " + name + ":");
        for (double q : List.of(0.5, 0.95, 0.99, 1.0)) s.append(String.format(Locale.ROOT, " %8.3f", all[(int) Math.min(all.length - 1, all.length * q)] / unit));
        System.out.println(s);
    }
}
