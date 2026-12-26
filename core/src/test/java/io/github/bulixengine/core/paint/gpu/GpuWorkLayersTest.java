package io.github.bulixengine.core.paint.gpu;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuCaps;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.core.kernel.gpu.RecordingGpuDevice;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.core.text.model.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M9-2H: GPU の作業用の層の置き場（{@link GpuWorkLayers}）。寸法ごとの再利用・予算・回収と、閉じ忘れ・二重に閉じるのが無いことを、RHI の記録の
 * デバイス（GL 不要）で見る。画素は {@code GlWorkLayerExtentTest}・{@code VkWorkLayerExtentTest}。
 *
 * <p>{@link GpuWorkLayers#stats} の並び: 0 生きている層の数・1 そのバイト・2 使用中・3 完了待ちの数・4 そのバイト・5 作った数・6 閉じた数・
 * 7 予算で断った数・8 予算を超えて渡した数・9 返し忘れを戻した数・10 作れなかった数。</p>
 */
class GpuWorkLayersTest {
    private static final int LIVE = 0, BYTES = 1, IN_USE = 2, RETIRING = 3, RETIRING_BYTES = 4, CREATED = 5, REFUSED = 7, RECLAIMED = 9, FAILED = 10;

    /** §4.5 の負荷: 高さ 110px の {@code filter:blur(3px)} を {@code will-change:transform} の層に置き、幅を変える。 */
    /**
     * 保つ層の中身（小さな箱 60 個）。GPU の描画器は画素の塗りの安い層を保たず項目の多い層を保つので（M9-2G）、保つ層の作業用の層を見る試験は
     * 中身に項目を持たせる。
     */
    private static final String ITEMS = "<i style='display:inline-block;width:6px;height:6px;margin:1px;background:#fff'></i>".repeat(60);

    private static String sweepPage(int width) {
        return "<html><body style='margin:0;background:#fff'><div id=b style='margin:20px;height:110px;width:" + width + "px;background:#36c;"
                + "filter:blur(3px);will-change:transform;overflow:hidden'>" + ITEMS + "</div></body></html>";
    }

    /** 幅の列 {@code widths} を 1 フレームずつ描き、各フレームの後の会計を返す。 */
    private static List<long[]> sweep(GpuRenderBackend be, StandaloneHost h, int[] widths, long[] t) {
        Element b = h.document().getElementById("b");
        List<long[]> out = new ArrayList<>();
        for (int w : widths) {
            b.setAttribute("style", b.getAttribute("style").replaceAll("width:\\d+px", "width:" + w + "px"));
            h.frame(t[0] += 16, be, true);
            out.add(be.workLayerStats());
        }
        return out;
    }

    private static int[] ramp(int from, int to) {
        int n = Math.abs(to - from) + 1, step = to >= from ? 1 : -1;
        int[] r = new int[n];
        for (int i = 0; i < n; i++) r[i] = from + i * step;
        return r;
    }

    private static int[] hold(int w, int frames) {
        int[] r = new int[frames];
        java.util.Arrays.fill(r, w);
        return r;
    }

    /**
     * 完了条件: 幅を 120〜151px へ 1px ずつ広げても、物理寸法の刻みで同じ層を使い回す（修正前は 32 フレームで 96 枚・8,897,280 バイト）。往復を
     * 3 回繰り返しても数とバイトは 1 回目を超えず、止めた後は規定のフレーム（{@link GpuWorkLayers#IDLE_FRAMES} と GPU の完了待ち）で今の寸法の
     * 層の 3 枚以下になる（止めた後の保つ層は中身を描き直さないので、作業用の層は使わずに全て閉じる）。どのフレームでも返し忘れ（使用中のまま
     * 次のフレーム）は無い。
     */
    @Test
    void aWidthSweepReusesThePhysicalSizesAndReclaimsAfterItStops() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        long[] t = {1000};
        try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 400, 300, 1f);
             StandaloneHost h = new StandaloneHost(sweepPage(120), 400, 300, FontResolver.FALLBACK)) {
            List<long[]> first = sweep(be, h, ramp(120, 151), t);
            long maxLive = first.stream().mapToLong(s -> s[LIVE]).max().orElseThrow();
            long maxBytes = first.stream().mapToLong(s -> s[BYTES]).max().orElseThrow();
            assertTrue(maxLive <= 6, "1 回目の掃引の層の数 " + maxLive + "（修正前は 96）");
            assertTrue(maxBytes < 1_000_000, "1 回目の掃引のバイト " + maxBytes + "（修正前は 8,897,280）");
            for (int round = 0; round < 3; round++) {
                for (long[] s : sweep(be, h, ramp(151, 120), t)) {
                    assertTrue(s[LIVE] <= maxLive && s[BYTES] <= maxBytes, "往復で増え続けない: " + s[LIVE] + " 枚 " + s[BYTES] + " B");
                }
                for (long[] s : sweep(be, h, ramp(120, 151), t)) {
                    assertTrue(s[LIVE] <= maxLive && s[BYTES] <= maxBytes, "往復で増え続けない: " + s[LIVE] + " 枚 " + s[BYTES] + " B");
                }
            }
            List<long[]> rest = sweep(be, h, hold(151, GpuWorkLayers.IDLE_FRAMES + rec.framesInFlight() + 2), t);
            long[] last = rest.get(rest.size() - 1);
            assertTrue(last[LIVE] <= 3, "止めた後は今の寸法の 3 枚（グループ・ぼかしの 2 段）以下: " + last[LIVE]);
            assertEquals(0, last[RETIRING], "完了待ちも会計から外れる");
            assertEquals(0, last[RECLAIMED], "返し忘れは無い");
            assertEquals(0, last[IN_USE], "フレームの外で使用中の層は無い");
        }
    }

    /**
     * 刻みの実測（{@link GpuWorkLayers#DEFAULT_GRAIN} の根拠）: 上の掃引で、刻みごとに作った作業用の層の数（1 つの寸法に 3 枚）とピークの
     * バイトを数える。刻み 1 は使う範囲どおり（修正前の形）。既定の刻みは作る数を寸法 2 つ分以下にし、ピークのバイトを刻み 1 以下に抑える。
     */
    @Test
    void theGrainKeepsFewPhysicalSizesWithoutMuchSlack() {
        StringBuilder report = new StringBuilder();
        long exactPeak = 0;
        for (int grain : new int[]{1, 16, 32, 64, 128}) {
            RecordingGpuDevice rec = new RecordingGpuDevice();
            long[] t = {1000};
            long peak = 0;
            try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 400, 300, 1f).workLayerGrain(grain);
                 StandaloneHost h = new StandaloneHost(sweepPage(120), 400, 300, FontResolver.FALLBACK)) {
                for (long[] s : sweep(be, h, ramp(120, 151), t)) peak = Math.max(peak, s[BYTES]);
                long created = be.workLayerStats()[CREATED];
                report.append("刻み ").append(grain).append(": 作った ").append(created).append(" 枚・ピーク ").append(peak).append(" B\n");
                if (grain == 1) exactPeak = peak;
                if (grain == GpuWorkLayers.DEFAULT_GRAIN) {
                    assertTrue(created <= 6, "既定の刻みで作った数 " + created + "\n" + report);
                    assertTrue(peak <= exactPeak, "既定の刻みのピーク " + peak + " / 刻み 1 の " + exactPeak + "\n" + report);
                }
            }
        }
        System.out.println("[M9-2H 刻みの実測]\n" + report);
    }

    /**
     * 予算が足りなければグループを開く前に断り（CPU の層で描く）、断った後も生きている層は予算を超えない。予算を戻すと GPU の層に戻る。
     * 効果を開いた後の途中で足りなくなることは無い（予算を超えて渡した数 0）。
     */
    @Test
    void aShortBudgetRefusesTheGroupBeforeItOpens() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        long[] t = {1000};
        String html = "<html><body style='margin:0;background:#fff'>"
                + "<div id=f style='margin:20px;width:200px;height:120px;background:#36c;filter:blur(4px) drop-shadow(3px 3px 2px #000);"
                + "clip-path:circle(50%)'></div><div style='width:100px;height:60px;background:#c63;mix-blend-mode:multiply'></div></body></html>";
        long layer = 4L * 400 * 300;
        try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 400, 300, 1f).workLayerBudget(3 * layer);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            for (int f = 0; f < 4; f++) {
                h.frame(t[0] += 16, be, true);
                long[] s = be.workLayerStats();
                assertTrue(s[BYTES] + s[RETIRING_BYTES] <= 3 * layer, "予算の中: " + s[BYTES] + " + " + s[RETIRING_BYTES]);
            }
            long[] s = be.workLayerStats();
            assertTrue(s[REFUSED] > 0, "多くの層の要る効果は断った");
            assertEquals(0, s[8], "開いた効果の途中で予算を超えない");
            be.workLayerBudget(GpuWorkLayers.DEFAULT_BUDGET);
            long refused = s[REFUSED];
            Element f = h.document().getElementById("f");
            f.setAttribute("style", f.getAttribute("style").replace("#36c", "#3c6")); // 効果の中身を描き直す
            h.frame(t[0] += 16, be, true);
            assertEquals(refused, be.workLayerStats()[REFUSED], "予算を戻せば断らない");
            assertTrue(be.workLayerStats()[LIVE] >= 5, "GPU の層で描く");
        }
        assertEquals(0, rec.liveTextures(), "閉じれば作ったテクスチャは残らない");
    }

    /**
     * 途中の失敗: デバイスが n 枚目からテクスチャを作れなくなっても、フレームは描き終え、借りた層は返り、閉じれば何も残らない（二重に閉じれば
     * 記録のデバイスが落ちる）。作れなかった数を数える。
     */
    @Test
    void aDeviceThatStopsCreatingTexturesLeavesNoLeakOrDoubleClose() {
        String html = "<html><body style='margin:0;background:#fff'>"
                + "<div style='margin:20px;width:200px;height:120px;background:#36c;filter:blur(30px) drop-shadow(3px 3px 2px #000) sepia(1)'></div>"
                + "<div style='width:100px;height:60px;background:#c63;opacity:.5;mix-blend-mode:screen'></div></body></html>";
        for (int limit = 0; limit < 14; limit++) {
            FailingDevice dev = new FailingDevice(new RecordingGpuDevice());
            long[] t = {1000};
            try (GpuRenderBackend be = new GpuRenderBackend(() -> dev, 400, 300, 1f);
                 StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
                dev.failAfter = dev.created + limit;
                for (int f = 0; f < 3; f++) {
                    h.frame(t[0] += 16, be, true);
                    assertEquals(0, be.workLayerStats()[IN_USE], "描き終えたら使用中の層は無い（limit " + limit + "）");
                    assertEquals(0, be.workLayerStats()[RECLAIMED], "借りた層は返す（limit " + limit + "）");
                }
                if (limit < 3) assertTrue(be.workLayerStats()[FAILED] > 0, "作れなかった数を数える（limit " + limit + "）");
            }
            assertEquals(0, dev.inner.liveTextures(), "閉じればテクスチャは残らない（limit " + limit + "）");
        }
    }

    /** 大きさを変えると層を全て閉じ（GPU の完了待ちとして数え、フレームを進めると外れる）、閉じれば何も残らない。混在した寸法も返す。 */
    @Test
    void resizeAndCloseReleaseEveryLayerOnce() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        long[] t = {1000};
        String html = "<html><body style='margin:0;background:#fff'>"
                + "<div style='margin:10px;width:150px;height:90px;background:#36c;filter:blur(2px)'></div>"
                + "<div id=b style='margin:10px;width:133px;height:71px;background:#c63;filter:blur(2px);will-change:transform;overflow:hidden'>" + ITEMS
                + "</div></body></html>";
        try (GpuRenderBackend be = new GpuRenderBackend(() -> rec, 400, 300, 1f);
             StandaloneHost h = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            h.frame(t[0] += 16, be, true);
            long[] before = be.workLayerStats();
            assertTrue(before[LIVE] >= 6, "主の大きさと保つ層の大きさの 2 種の層: " + before[LIVE]);
            assertEquals(0, before[RECLAIMED]);
            be.resize(420, 300, 1f);
            long[] after = be.workLayerStats();
            assertEquals(0, after[LIVE], "大きさを変えたら全て閉じる");
            assertEquals(before[BYTES], after[RETIRING_BYTES], "閉じた分は GPU の完了待ちとして数える");
            h.resize(420, 300);
            for (int f = 0; f <= rec.framesInFlight() + 1; f++) h.frame(t[0] += 16, be, true);
            assertEquals(0, be.workLayerStats()[RETIRING], "フレームを進めれば完了待ちは外れる");
        }
        assertEquals(0, rec.liveTextures(), "閉じればテクスチャは残らない");
    }

    /** 置き場の単体: 同じ使う範囲は同じ物理寸法を使い回し、使う範囲を層へ持たせる。二重に返すのと、置き場の外の層を返すのは誤り。 */
    @Test
    void theStoreReusesByPhysicalSizeAndRejectsDoubleReturns() {
        RecordingGpuDevice rec = new RecordingGpuDevice();
        List<GpuTexture> cleared = new ArrayList<>();
        GpuWorkLayers w = new GpuWorkLayers(rec, cleared::add);
        w.beginFrame();
        GpuTexture a = w.acquire(120, 110, 400, 300);
        assertEquals(128, a.width(), "刻みへ切り上げた物理寸法");
        assertEquals(128, a.height());
        assertEquals(120, a.usedWidth(), "使う範囲は層が持つ");
        w.release(a);
        GpuTexture b = w.acquire(127, 100, 400, 300);
        assertSame(a, b, "同じ物理寸法の空きを使い回す");
        assertEquals(127, b.usedWidth());
        GpuTexture main = w.acquire(400, 300, 400, 300);
        assertEquals(400, main.width(), "主の描画先と同じ大きさは切り上げない");
        assertEquals(300, main.height());
        assertEquals(2, cleared.size(), "作った層だけを 1 度消す");
        w.release(b);
        assertThrows(IllegalStateException.class, () -> w.release(b), "二重に返した");
        assertThrows(IllegalStateException.class, () -> w.release(rec.createTexture(TextureDesc.rgba8(4, 4, true))), "置き場の外の層");
        w.beginFrame();
        assertEquals(1, w.stats()[RECLAIMED], "返し忘れた主の大きさの層はフレームの初めに戻す（数える）");
        for (int i = 0; i < GpuWorkLayers.IDLE_FRAMES; i++) w.beginFrame();
        assertEquals(0, w.stats()[LIVE], "使わない空きの層は閉じる");
        w.close();
    }

    /** 作業用の層の形（双一次で読める描画先）のテクスチャを {@code failAfter} 枚目から作れなくなるデバイス（ほかは記録のデバイスへ渡す）。 */
    private static final class FailingDevice implements GpuDevice {
        final RecordingGpuDevice inner;
        int created;
        int failAfter = Integer.MAX_VALUE;

        FailingDevice(RecordingGpuDevice inner) { this.inner = inner; }

        @Override public GpuCaps caps() { return inner.caps(); }
        @Override public GpuBuffer createBuffer(BufferDesc desc) { return inner.createBuffer(desc); }
        @Override public GpuBuffer createBuffer(BufferDesc desc, java.nio.ByteBuffer memory) { return inner.createBuffer(desc, memory); }

        @Override
        public GpuTexture createTexture(TextureDesc desc) {
            if (desc.renderTarget() && desc.filter() == io.github.bulixengine.platform.gpu.FilterMode.LINEAR) {
                if (created >= failAfter) throw new IllegalStateException("作れない（試験）");
                created++;
            }
            return inner.createTexture(desc);
        }

        @Override public GpuTexture createImage(TextureDesc desc, java.nio.ByteBuffer pixels) { return inner.createImage(desc, pixels); }
        @Override public GpuTexture shareImage(GpuTexture image) { return inner.shareImage(image); }
        @Override public GpuTexture wrapExternal(long nativeHandle, int width, int height) { return inner.wrapExternal(nativeHandle, width, height); }
        @Override public GpuPipeline createPipeline(PipelineDesc desc) { return inner.createPipeline(desc); }
        @Override public GpuFrame beginFrame() { return inner.beginFrame(); }
        @Override public long nativeHandle(GpuTexture texture) { return inner.nativeHandle(texture); }
        @Override public int framesInFlight() { return inner.framesInFlight(); }
        @Override public void close() { inner.close(); }
    }
}
