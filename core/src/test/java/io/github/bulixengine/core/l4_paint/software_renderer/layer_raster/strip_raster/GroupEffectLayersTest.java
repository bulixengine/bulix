package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l4_paint.software_renderer.MotionPartialRepaintTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * グループの効果の内側で動くもの（BX-303。計画書 §3.5d）: 不透明度・フィルターを持つ祖先の内側で動く項目と保つ層。
 *
 * <ul>
 *   <li>フィルターのあるグループの中で動く項目は、根の全面でなく、項目の範囲をフィルターの届く幅だけ広げて描き直す。描き直す範囲の縁でも、
 *       グループの中身は範囲をフィルターの届く幅だけ広げて描いてからぼかすので、一から描いた絵と画素で一致する。</li>
 *   <li>グループの効果の内側の動く層も保つ（Chrome の render surface）: 層の中身は層の画素に保ち、グループの層へ描く順の所で写して重ねる
 *       （グループの効果はその後にかかる）。動いたフレームは層の範囲だけグループを描き直し、層の中身は描かない。</li>
 * </ul>
 */
class GroupEffectLayersTest {
    private static final int W = 400, H = 300;
    private static final String BASE = "<style>body{margin:0;background:#102;font:16px sans-serif}"
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(90px,30px)}}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(-160px)}}";

    /** ぼかしたグループの中で、保てない（{@code clip-path}）動く子: 根を全面にせず、絵は一から描いた絵と一致する。 */
    @Test
    void movingItemUnderABlurredGroupRepaintsAroundIt() {
        String html = BASE + "#g{position:absolute;left:20px;top:20px;width:300px;height:200px;filter:blur(6px)}"
                + "#g .big{height:150px;background:#36c}#g .s{position:absolute;left:150px;top:60px;width:60px;height:60px;background:#fe3}"
                + "#g i{display:block;position:absolute;left:30px;top:40px;width:40px;height:40px;background:#f93;"
                + "clip-path:inset(2px);animation:hop 1s linear infinite alternate}</style>"
                + "<div id=g><div class=big></div><div class=s></div><i></i></div>";
        assertPartialAndExact(html, 24);
    }

    /** ぼかしたグループの中の動く子（保てる）: グループの中で保つ層にし、根を全面にせず、絵は一から描いた絵と一致する。 */
    @Test
    void movingLayerUnderABlurredGroupIsRetained() {
        String html = BASE + "#g{position:absolute;left:20px;top:20px;width:300px;height:200px;filter:blur(6px)}"
                + "#g .big{height:150px;background:#36c}"
                + "#g i{display:block;position:absolute;left:30px;top:40px;width:40px;height:40px;background:#f93;"
                + "animation:hop 1s linear infinite alternate}</style>"
                + "<div id=g><div class=big></div><i></i></div>";
        assertPartialAndExact(html, 24);
        assertEquals(1, retainedCount(html), "ぼかしたグループの中の動く子を保っていない");
    }

    /** 動く文字のぼかした影（保てない幅の行。showcase の流れる文字と同じ形）: 根を全面にせず、絵は一から描いた絵と一致する。 */
    @Test
    void movingTextWithABlurredShadowRepaintsAroundIt() {
        String html = BASE + "#m{position:absolute;left:0;top:120px;width:" + W + "px;height:60px;overflow:hidden}"
                + "#m .run{position:absolute;top:8px;width:5000px;white-space:nowrap;font-size:32px;color:#2ef;"
                + "text-shadow:0 0 12px rgba(34,228,255,.8);animation:slide 2s linear infinite}</style>"
                + "<div id=m><div class=run>FLOW FLOW FLOW FLOW FLOW FLOW FLOW FLOW</div></div>";
        assertPartialAndExact(html, 24);
    }

    /**
     * 不透明度のグループ（傾けた帯）の中で動く子（showcase の帯と同じ形）: 子を保つ層にし、帯の背景と重なる所もグループの効果を 1 度だけかけた
     * 絵（一から描いた絵）と一致する。動いたフレームは子の中身を描かない。
     */
    @Test
    void movingLayerInsideAnOpacityGroupIsRetained() {
        String run = "<div class=run>" + "<b></b>".repeat(12) + "</div>";
        String html = BASE + ".tape{position:absolute;left:-20px;top:150px;width:440px;height:60px;background:#c3f;opacity:.8;"
                + "transform:rotate(-3deg)}.run{position:absolute;left:40px;top:10px;width:300px;height:40px;"
                + "animation:slide 2s linear infinite alternate}.run b{display:inline-block;width:20px;height:36px;margin-right:4px;"
                + "background:#0e6}</style><div class=tape>" + run + "</div>";
        assertPartialAndExact(html, 24);
        assertEquals(1, retainedCount(html), "不透明度のグループの中の動く子を保っていない");
        int kept = opsPerFrame(html, true), plain = opsPerFrame(html, false);
        assertTrue(kept + 8 <= plain, "動いたフレームで保つ層の中身を描いた: 保つ " + kept + " / 保たない " + plain);
    }

    /**
     * showcase（{@code backdrop-filter} を除く。BX-305 の前）: 動くフレームで根を全面で描かず、毎フレーム一から描いた絵と画素で一致する（ぼかした
     * 文字の影・不透明度の帯の中の流れる文字・費用で選んだ層）。
     */
    @Test
    void showcaseWithoutBackdropRepaintsOnlyWhatMoves() throws Exception {
        String html = java.nio.file.Files.readString(java.nio.file.Path.of("core/src/test/fixtures/resources/documents/demo-showcase.html"), java.nio.charset.StandardCharsets.UTF_8)
                .replace("</head>", "<style>*{backdrop-filter:none !important}</style></head>");
        try (MotionPartialRepaintTest.Twin twin = new MotionPartialRepaintTest.Twin()) {
            assertPartialAndExact(twin, html, 16);
        }
    }

    private static void assertPartialAndExact(String html, int frames) {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer()) {
            assertPartialAndExact(twin, html, frames);
        }
    }

    /** 毎フレーム一から描いた絵と画素で一致し、温まった後は根を全面で描かない。 */
    private static void assertPartialAndExact(MotionPartialRepaintTest.Twin twin, String html, int frames) {
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = new Clock.Manual(1_000_000_000L);
            v.clock(clock);
            long t = 1000, full = 0;
            for (int i = 0; i < frames; i++) {
                if (i == 4) full = twin.partial.fullFrames();
                clock.advanceMillis(16);
                v.frame(t += 16, twin, true);
            }
            if (!twin.report.isEmpty()) fail(twin.report.toString());
            assertEquals(0, twin.partial.fullFrames() - full, "動くフレームで根を全面で描き直した");
        }
    }

    /** 落ち着いた後に描画器が保つ層の数。 */
    private static int retainedCount(String html) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 4; i++) v.frame(t += 16, be, true);
            Layerization wanted = v.ui().propertyTrees().transform.layers();
            return be.retainer().afford(wanted).size();
        }
    }

    /** 落ち着いた後の 1 フレームに描く画素の命令の数（中央値。{@code retain} で層を保つか切り替える）。 */
    private static int opsPerFrame(String html, boolean retain) {
        int[] count = {0};
        java.util.List<Integer> ops = new java.util.ArrayList<>();
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false).retainLayers(retain);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            be.probe().attach(new RasterProbe.Sink() {
                @Override public void op(Op op) { count[0]++; }
                @Override public void layer(RasterProbe.Layer kind, int[] region) { }
            });
            long t = 1000;
            for (int i = 0; i < 12; i++) {
                count[0] = 0;
                v.frame(t += 16, be, true);
                if (i >= 4) ops.add(count[0]);
            }
        }
        ops.sort(Integer::compare);
        return ops.get(ops.size() / 2);
    }
}
