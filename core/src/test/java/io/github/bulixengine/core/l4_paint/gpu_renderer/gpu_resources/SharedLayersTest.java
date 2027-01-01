package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.gpu.FaultyGpuDevice;
import io.github.bulixengine.platform.gpu.HostTurn;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 作業用の層を、同じホストの場所の描画器が分け合う（BX-403。{@link GpuLayerPool}）。絵が 1 枚だけで描いたものと同じことは、GL と Vulkan の実物で
 * {@code SharedPlaceCheck} が見る。
 *
 * <p>何が無駄だったか: 命令は 1 本の列に並ぶのに、描画器ごとに層を持ち、同じ頁を 4 枚・12 枚並べると 20.8 MB が 82.1 MB・244.1 MB になった。</p>
 */
class SharedLayersTest {
    private static final int LIVE = 0, BYTES = 1, IN_USE = 2, CREATED = 5, EVICTED = 6;
    private static final int W = 160, H = 120;
    private static final String PAGE = "<body style='margin:0;background:#fff'><div id=a style='width:40px;height:20px;background:#369;filter:blur(3px)'></div>"
            + "<div style='width:40px;height:20px;background:#c34;mix-blend-mode:multiply;clip-path:circle(8px)'></div></body>";

    /** 1 つのホストの場所に並ぶ描画器。 */
    private static final class Bench implements AutoCloseable {
        final Faults faults;
        final Object group = new Object();
        final List<FaultyGpuDevice> devices = new ArrayList<>();
        final ResourcePool pool = ResourcePool.unlimited();
        final GpuShared shared = GpuShared.of(pool);
        final HostTurn turn = Runnable::run;
        final List<StandaloneHost> pages = new ArrayList<>();
        final List<GpuRenderBackend> backends = new ArrayList<>();
        final List<ResourceAccount> accounts = new ArrayList<>();
        double now = 1000;

        Bench(Faults faults) {
            this.faults = faults;
        }

        int open(String html, int w, int h) {
            StandaloneHost page = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
            pages.add(page);
            FaultyGpuDevice device = new FaultyGpuDevice(faults, group);
            devices.add(device);
            GpuRenderBackend b = new GpuRenderBackend(GpuBackends.lent(turn, () -> device), w, h, 1f, shared);
            ResourceAccount account = pool.open("view");
            b.account(account);
            accounts.add(account);
            backends.add(b);
            return backends.size() - 1;
        }

        /** {@code i} 枚目を描く（効果の中身を変えて、層を使わせる）。 */
        void draw(int i, int step) {
            var a = pages.get(i).document().getElementById("a");
            if (a != null) a.setAttribute("style", a.getAttribute("style").replaceAll("background:#\\w+", "background:#" + (100 + step)));
            idle(i);
        }

        void idle(int i) { pages.get(i).frame(now += 16, backends.get(i), true); }

        void assertIdle(String when) {
            for (FaultyGpuDevice d : devices) d.assertIdle(when);
        }

        long[] layers() { return shared.layers().stats(); }

        @Override
        public void close() {
            for (GpuRenderBackend b : backends) b.close();
            for (StandaloneHost p : pages) p.close();
            assertEquals(0, layers()[LIVE], "描画器を全て閉じたら層は残らない");
            shared.close();
            assertIdle("全て閉じた後");
            faults.assertNothingLeft("全て閉じた後");
        }
    }

    @Test
    void pagesOfOneSizeUseTheLayersOfOnePage() {
        long[] one = null;
        for (int n : new int[]{1, 4, 12}) {
            try (Bench b = new Bench(new Faults())) {
                for (int i = 0; i < n; i++) b.open(PAGE, W, H);
                for (int f = 0; f < 5; f++) for (int i = 0; i < n; i++) b.draw(i, f);
                long[] s = b.layers();
                if (one == null) one = s;
                assertTrue(s[LIVE] >= 3, "層を使う頁であること");
                assertEquals(one[LIVE], s[LIVE], n + " 枚の層の数");
                assertEquals(one[BYTES], s[BYTES], n + " 枚の層のバイト");
                assertEquals(one[CREATED], s[CREATED], n + " 枚で作った層の数");
                assertEquals(0, s[IN_USE]);
                assertEquals(one[BYTES], b.pool.usage().categories().get("gpu.work"), "予算には 1 度だけ数える");
            }
        }
    }

    /** 使わない層は、並ぶ描画器の数によらず同じ周の数で閉じる（1 つの描画器のフレームごとに数えると、12 枚並べたとき 1 周の途中で閉じて作り直す）。 */
    @Test
    void anIdleLayerLivesForRoundsNotFrames() {
        try (Bench b = new Bench(new Faults())) {
            for (int i = 0; i < 12; i++) b.open(PAGE, i == 0 ? 2 * W : W, i == 0 ? 2 * H : H); // 1 枚目だけが大きい層を使う
            for (int f = 0; f < 6; f++) for (int i = 0; i < 12; i++) b.draw(i, f);
            assertEquals(0, b.layers()[EVICTED], "毎周使う層は閉じない");
            long[] all = b.layers();
            for (int f = 0; f < GpuLayerPool.IDLE_ROUNDS - 1; f++) for (int i = 1; i < 12; i++) b.draw(i, f);
            assertEquals(all[LIVE], b.layers()[LIVE], "まだ閉じない");
            for (int f = 0; f < 3; f++) for (int i = 1; i < 12; i++) b.draw(i, f);
            assertTrue(b.layers()[BYTES] < all[BYTES], "使わなくなった大きい層を閉じた");
        }
    }

    /** 低メモリの知らせと、狭い予算の後: 返し終えた描画器は、もう返すものを求められない（描くものが無いのに描き続けない）。 */
    @Test
    void askingForMemoryBackSettles() {
        try (Bench b = new Bench(new Faults())) {
            for (int i = 0; i < 3; i++) b.open(PAGE, W, H);
            for (int f = 0; f < 3; f++) for (int i = 0; i < 3; i++) b.draw(i, f);
            b.pool.trim();
            for (int i = 0; i < 3; i++) assertTrue(account(b, i).pending(), "知らせ");
            for (int i = 0; i < 3; i++) b.idle(i);
            for (int i = 0; i < 3; i++) assertFalse(account(b, i).pending(), "返し終えた " + i);
            for (long limit : new long[]{0, 4L * W * H, 3 * 4L * W * H, 5 * 4L * W * H}) {
                b.pool.limits(ResourcePool.UNLIMITED, limit);
                for (int f = 0; f < 4; f++) {
                    for (int i = 0; i < 3; i++) b.draw(i, 10 + f);
                    for (int i = 0; i < 3; i++) assertFalse(account(b, i).pending(), "予算 " + limit + " の " + i);
                }
            }
        }
    }

    private static ResourceAccount account(Bench b, int i) { return b.accounts.get(i); }

    /** 2 つの描画器が交互に描き、片方が大きさを変え、先に閉じ、予算が狭まる間の、どの呼び出しが失敗しても、もう片方は描け、何も残らない。 */
    private static final class Pair extends Faults.Scene {
        final Bench bench = new Bench(faults);

        @Override
        protected void live() {
            for (int i = 0; i < 2; i++) bench.open(PAGE, W, H);
            bench.draw(0, 0);
            bench.draw(1, 0);
            bench.backends.get(0).resize(W + 90, H, 1f);
            bench.pages.get(0).resize(W + 90, H);
            bench.draw(0, 1);
            bench.draw(1, 1);
            bench.pool.limits(ResourcePool.UNLIMITED, 2 * 4L * W * H);
            bench.draw(0, 2);
            bench.draw(1, 2);
            bench.pool.limits(ResourcePool.UNLIMITED, ResourcePool.UNLIMITED);
            bench.draw(0, 3);
            bench.backends.get(0).close();
            bench.draw(1, 3);
        }

        @Override
        protected void after(String when) {
            faults.failAt = 0;
            bench.assertIdle(when);
            if (bench.backends.size() == 2) {
                bench.backends.get(1).invalidate();
                bench.draw(1, 8);
                bench.draw(1, 9);
                assertEquals(0, bench.layers()[IN_USE], when);
            }
            bench.close();
        }
    }

    @Test
    void everyCallOfTwoRenderersMayFail() {
        Faults.failEveryCall(Pair::new);
    }
}
