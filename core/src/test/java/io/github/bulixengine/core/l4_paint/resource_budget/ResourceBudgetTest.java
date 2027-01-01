package io.github.bulixengine.core.l4_paint.resource_budget;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.api.View;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-313J: 面の予算を描画器につないだ形。複数の面で 1 つの予算を分け、上限の縮小・復旧・低メモリの知らせ・大きさの変更・閉じた後を、CPU は
 * 公開 API の面、GPU は RHI の記録のデバイスで見る。予算に依らず絵が同じこと（保つ層を減らしても描き直して同じ画素）も見る。
 */
class ResourceBudgetTest {
    /** 保つ層になる 6 つの箱（{@code filter} と {@code will-change}）。GPU ではぼかしが作業用の層を使う。 */
    static String layeredPage(int boxes) {
        StringBuilder sb = new StringBuilder("<html><body style='margin:0;background:#fff'>");
        for (int i = 0; i < boxes; i++) {
            sb.append("<div style='position:absolute;left:").append(20 + i * 60).append("px;top:").append(20 + i * 30)
                    .append("px;width:200px;height:150px;background:#3").append(i % 10).append("c;filter:blur(3px);will-change:transform'>box ")
                    .append(i).append("</div>");
        }
        return sb.append("</body></html>").toString();
    }

    /** {@code engine} の上の面（null なら専用のエンジン。予算はエンジンが持つ。BX-360）。 */
    private static View surface(BulixEngine engine) {
        View.Builder b = engine != null ? engine.createView().html(layeredPage(6)) : BulixEngine.html(layeredPage(6));
        return b.size(600, 400).systemFonts(false).manualTime().build();
    }

    private static long retained(ResourceUsage u) { return u.categories().get("cpu.retained"); }

    /** 描く必要が無くなるまで回す（描かない面も予算の求めを返す）。返した後は起こし続けない。 */
    private static void settle(View s, long[] t) {
        for (int i = 0; i < 4 && (s.untilNextFrameMs() == 0); i++) s.frame(t[0] += 16, false);
        assertFalse((s.untilNextFrameMs() == 0), "返した後に起こし続けない");
    }

    /**
     * 2 つの面が 1 つの CPU の予算を分ける: 上限を画面 2 枚 + 保つ層 3 面分（実測。置き場は上からの見積もりで決めるので、層 6 枚の見積もりには
     * 足りない）にすると、両方の面が取り分の中で層を保ち、後の面の画面が入った次の巡からは合計が上限を超えず、
     * 絵は上限の無い面と同じ。縮めると
     * 描かない面も {@code needsFrame} で起き、描かずに保つ層を返す（画面だけが残る）。戻すと保ち直し、低メモリの知らせでまた返す。閉じると 0。
     */
    @Test
    void twoSurfacesShareTheCpuBudgetWithoutChangingThePixels() {
        long[] t = {0};
        int[] ref;
        long full, fixed;
        try (View r = surface(null)) {
            for (int f = 0; f < 3; f++) r.frame(t[0] += 16, true);
            ref = r.pixels().clone();
            ResourceUsage u = r.resourceUsage();
            full = retained(u);
            fixed = u.cpuBytes() - full;
        }
        assertTrue(full > 0, "上限の無い面は層を保つ");
        BulixEngine engine = BulixEngine.builder().resourceBudget(2 * fixed + 3 * full, ResourceBudget.UNLIMITED).build();
        ResourceBudget budget = engine.budget();
        View a = surface(engine), b = surface(engine);
        try {
            for (int f = 0; f < 6; f++) { // 初めの 1 巡は後の面の画面（返せない）が先の面の取った空きに入る。先の面は次のフレームで返す
                a.frame(t[0] += 16, true);
                b.frame(t[0] += 16, true);
                if (f >= 1) assertTrue(budget.usage().cpuBytes() <= budget.cpuLimit(), f + " 巡目の合計 " + budget.usage() + " / 上限 " + budget.cpuLimit());
            }
            long ra = retained(a.resourceUsage()), rb = retained(b.resourceUsage());
            assertTrue(ra > 0 && rb > 0, "どちらの面も上限の中で層を保つ: " + budget.usage());
            assertTrue(ra < full || rb < full, "予算が効いて保つ層が減る（見積もりは上からの値）: " + budget.usage());
            assertArrayEquals(ref, a.pixels(), "予算で層を減らしても絵は同じ");
            assertArrayEquals(ref, b.pixels());

            budget.limits(2 * fixed, ResourceBudget.UNLIMITED);
            assertTrue((a.untilNextFrameMs() == 0) || (b.untilNextFrameMs() == 0), "縮めた上限を超えた面は起きる");
            settle(a, t);
            settle(b, t);
            assertEquals(0, retained(a.resourceUsage()) + retained(b.resourceUsage()), "保つ層を返した: " + budget.usage());
            assertTrue(budget.usage().cpuBytes() <= budget.cpuLimit());
            assertTrue(budget.usage().reclaimedBytes() > 0);
            a.frame(t[0] += 16, true);
            assertArrayEquals(ref, a.pixels(), "保たずに描いても絵は同じ");

            budget.limits(ResourceBudget.UNLIMITED, ResourceBudget.UNLIMITED);
            for (int f = 0; f < 4; f++) { // 層を作り直した初めの 2 フレームは段のタイルを画面全体に持ち、3 フレーム目で動かないタイルを放す（BX-301）
                a.frame(t[0] += 16, true);
                b.frame(t[0] += 16, true);
            }
            assertEquals(full, retained(a.resourceUsage()), "戻すと保ち直す");
            assertEquals(full, retained(b.resourceUsage()));
            long reclaimed = budget.usage().reclaimedBytes();

            budget.trim();
            settle(a, t);
            settle(b, t);
            assertEquals(0, retained(a.resourceUsage()) + retained(b.resourceUsage()), "低メモリの知らせで返した");
            assertEquals(reclaimed + 2 * full, budget.usage().reclaimedBytes());
            assertEquals(2, budget.usage().views());
        } finally {
            a.close();
            b.close();
        }
        ResourceUsage end = budget.usage();
        assertEquals(0, end.cpuBytes() + end.gpuBytes(), "閉じた後に何も残らない: " + end);
        assertEquals(0, end.views());
        engine.close();
    }

    /** 大きさを 20 回変えても、予算に残る勘定は 1 つで、使用量は同じ大きさで作った面と同じ（作り直した描画器の分が残らない）。 */
    @Test
    void repeatedResizesLeaveOneAccountBehind() {
        long[] t = {0};
        BulixEngine engine = BulixEngine.builder().build();
        ResourceBudget budget = engine.budget();
        long fresh;
        try (engine; View s = surface(engine)) {
            for (int i = 0; i < 20; i++) {
                s.resize(500 + (i % 5) * 20, 380 + (i % 3) * 10);
                s.frame(t[0] += 16, true);
            }
            s.resize(600, 400);
            for (int f = 0; f < 2; f++) s.frame(t[0] += 16, true);
            assertEquals(1, budget.usage().views());
            try (View other = surface(null)) {
                for (int f = 0; f < 2; f++) other.frame(t[0] += 16, true);
                fresh = other.resourceUsage().cpuBytes();
            }
            assertEquals(fresh, budget.usage().cpuBytes(), "作り直した描画器の分が残らない");
            s.close();
            assertEquals(0, budget.usage().cpuBytes());
        }
    }

    /**
     * GPU（記録のデバイス）: 2 つの描画器が 1 つの GPU の予算を分ける。縮めると描かずに空きの作業用の層と保つ層を返し（返す求めは消える）、
     * 縮めたまま描いても使用中の層を閉じない（閉じた層を使えば記録のデバイスが投げる）。戻すと保ち直し、閉じるとテクスチャが残らない。
     */
    @Test
    void gpuViewsReturnWorkLayersThenRetainedLayersAndCloseClean() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        ResourcePool pool = new ResourcePool(ResourcePool.UNLIMITED, ResourcePool.UNLIMITED);
        long[] t = {1000};
        String html = layeredPage(4);
        long fixedA;
        try (GpuRenderBackend a = new GpuRenderBackend(() -> rec, 400, 300, 1f);
             GpuRenderBackend b = new GpuRenderBackend(() -> rec, 400, 300, 1f);
             StandaloneHost ha = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK);
             StandaloneHost hb = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            a.account(pool.open("a"));
            b.account(pool.open("b"));
            for (int f = 0; f < 3; f++) {
                ha.frame(t[0] += 16, a, true);
                hb.frame(t[0] += 16, b, true);
            }
            ResourcePool.Usage ua = a.account().usage();
            long retainedA = ua.categories().get("gpu.retained"), workA = ua.categories().get("gpu.work");
            fixedA = ua.gpuBytes() - retainedA - workA;
            assertTrue(retainedA > 0 && workA > 0, "保つ層と作業用の層を持つ: " + ua);

            pool.limits(ResourcePool.UNLIMITED, 2 * fixedA);
            assertTrue(a.account().pending() && b.account().pending());
            a.reclaim(true);
            b.reclaim(true);
            assertFalse(a.account().pending() || b.account().pending(), "返した後は求めが消える: " + pool.usage());
            assertEquals(0, pool.usage().categories().get("gpu.work") + pool.usage().categories().get("gpu.retained"), pool.usage().toString());
            assertTrue(pool.usage().gpuBytes() <= pool.gpuLimit());

            for (int f = 0; f < 3; f++) { // 縮めたまま描く: 効果は CPU の層で、保つ層は拒む
                ha.frame(t[0] += 16, a, true);
                hb.frame(t[0] += 16, b, true);
                a.reclaim(true);
                b.reclaim(true);
                assertTrue(pool.usage().gpuBytes() <= pool.gpuLimit(), "描いて返した後の合計: " + pool.usage());
            }

            pool.limits(ResourcePool.UNLIMITED, ResourcePool.UNLIMITED);
            for (int f = 0; f < 3; f++) {
                ha.frame(t[0] += 16, a, true);
                hb.frame(t[0] += 16, b, true);
            }
            assertEquals(retainedA, a.account().usage().categories().get("gpu.retained"), "戻すと保ち直す");
            assertTrue(pool.usage().allocations() > 0);
        }
        assertEquals(0, pool.usage().gpuBytes(), "閉じた後の会計: " + pool.usage());
        assertEquals(0, rec.liveTextures(), "閉じた後に残ったテクスチャ");
    }
}
