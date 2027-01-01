package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.bench.AuditLoads;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes.Scene;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 背景を読む効果（{@code backdrop-filter}）の依存範囲を使った部分描画（BX-313I。計画書 §3.5）。以前は {@code backdrop-filter} がシーンのどこかに
 * あれば、シーンが変わるフレームを全面に描いた（{@code SceneDamage} の {@code "backdrop-filter"}）。今は変わった効果の新旧の読む範囲と、それに
 * 掛かる変わらない効果の読む範囲だけを描き直す。
 *
 * <ul>
 *   <li>{@link BackdropDamageScenes} の全場面で、差分で描いた画素が毎フレーム全面で描いた画素と一致し、温まった後に全面にしない（層を保たない
 *       描画器と、費用に依らず層を保つ描画器）。</li>
 *   <li>§4.5 の監査の負荷（800×600 の右下の 10×10 の色だけを変え、効果を左上か画面外に置く）で 160 回の全面描画が 0。</li>
 *   <li>離れた所の変化では効果を掛けず、消えた効果の読む範囲を後のフレームで描き直さない（走査器の記録を持ち越さない）。</li>
 * </ul>
 */
class BackdropDamageTest {
    private static final int W = BackdropDamageScenes.W, H = BackdropDamageScenes.H;

    @TestFactory
    Stream<DynamicTest> everySceneMatchesAFullRepaintWithoutRepaintingEverything() {
        return BackdropDamageScenes.all().stream().flatMap(s -> Stream.of(
                DynamicTest.dynamicTest(s.name() + " plain", () -> check(s, 1f, (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(false))),
                DynamicTest.dynamicTest(s.name() + " retained", () -> check(s, 1f, (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).promoteByCost(false))),
                DynamicTest.dynamicTest(s.name() + " dpr 1.5", () -> check(s, 1.5f, (w, h, dpr) -> new SoftwareRenderBackend(w, h, dpr).retainLayers(false)))));
    }

    private static void check(Scene s, float dpr, PartialRepaintCheck.Maker maker) {
        List<String> full = PartialRepaintCheck.script(s.html(), W, H, dpr, s.steps(), maker);
        assertEquals(List.of(), full, s.name() + ": 温まった後に全面で描いた");
    }

    /** §4.5 の交差しない 2 例（効果が左上・画面外）: 初回を除く 160 回の全面描画が 0（以前は 160 回）。 */
    @Test
    void theAuditLoadsDoNotRepaintEverything() {
        for (String where : List.of("topleft", "offscreen")) {
            AuditLoads.Observation o = AuditLoads.cpuDamage(where, 160);
            assertEquals(0.0, o.values().get("fullRepaints"), where + ": " + o.values());
            assertTrue(o.asExpected(), where + ": " + o.values());
        }
    }

    /** 離れた所の色だけが変わるシーンの違いでは、効果を掛けず、描き直す範囲は変わった箱の周りだけ。 */
    @Test
    void aChangeAwayFromTheEffectNeitherAppliesItNorWidensTheDamage() {
        Scene far = BackdropDamageScenes.all().stream().filter(s -> s.name().equals("far")).findFirst().orElseThrow();
        int[] backdrops = {0};
        try (Spy spy = new Spy(new SoftwareRenderBackend(W, H, 1f).retainLayers(false));
             StandaloneHost v = new StandaloneHost(far.html(), W, H, FontResolver.FALLBACK)) {
            ((SoftwareRenderBackend) spy.real).probe().attach(new RasterProbe.Sink() {
                @Override public void op(Op op) { }
                @Override public void layer(RasterProbe.Layer kind, int[] region) { if (kind == RasterProbe.Layer.BACKDROP) backdrops[0]++; }
            });
            long t = 1000;
            v.frame(t += 16, spy, true);
            v.frame(t += 16, spy, true);
            assertTrue(backdrops[0] > 0, "前提: 全面のフレームで効果を掛けた");
            backdrops[0] = 0;
            for (Consumer<StandaloneHost> step : far.steps()) {
                step.accept(v);
                v.frame(t += 16, spy, true);
                assertTrue(!spy.full, "全面にした: " + spy.reason);
                assertTrue(spy.bounds[0] >= 360 && spy.bounds[1] >= 260, "範囲が変わった箱（370,270 の 10×10）の外へ広がった: "
                        + java.util.Arrays.toString(spy.bounds));
            }
        }
        assertEquals(0, backdrops[0], "離れた所の色が変わるフレームで効果を掛けた");
    }

    /**
     * 消えた効果の読む範囲は、後のフレームで描き直す範囲を広げない（走査器の記録 {@code BackdropRecord} は、たどった範囲に掛かる記録を
     * 持ち越さない。以前の差分の走査はシーンが同じ間だけだったので、たどらなかった記録を全て持ち越した）。
     */
    @Test
    void aRemovedEffectNoLongerWidensLaterDamage() {
        String html = "<style>body{margin:0;background:#234}.b{position:absolute}</style>"
                + "<div id=u class=b style='left:20px;top:20px;width:10px;height:10px;background:#e21'></div>"
                + "<div id=c class=b style='left:100px;top:100px;width:100px;height:80px;backdrop-filter:blur(8px)'></div>"
                + "<div id=x class=b style='left:150px;top:150px;width:10px;height:10px;background:#e21'></div>";
        try (Spy spy = new Spy(new SoftwareRenderBackend(W, H, 1f).retainLayers(false));
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            v.frame(t += 16, spy, true);
            v.frame(t += 16, spy, true);
            // 効果がある間: 中の箱の変化は読む範囲ごと描き直す
            v.document().getElementById("x").setAttribute("style", "left:150px;top:150px;width:10px;height:10px;background:#0c4");
            v.frame(t += 16, spy, true);
            assertTrue(!spy.full && spy.bounds[0] <= 100 - 24 && spy.bounds[2] >= 200 + 24, "効果の読む範囲を描き直していない: "
                    + java.util.Arrays.toString(spy.bounds));
            // 離れた所の変化と一緒に効果を消す（消えた効果の古い読む範囲はシーンの違いが足す）
            v.document().getElementById("c").remove();
            v.frame(t += 16, spy, true);
            assertTrue(!spy.full, "効果を消すフレームを全面にした: " + spy.reason);
            v.document().getElementById("x").setAttribute("style", "left:150px;top:150px;width:10px;height:10px;background:#e21");
            v.frame(t += 16, spy, true);
            assertTrue(!spy.full && spy.bounds[0] >= 140 && spy.bounds[2] <= 170, "消えた効果の読む範囲を描き直した: "
                    + java.util.Arrays.toString(spy.bounds));
        }
    }

    /** 描き直した範囲（走査器が広げた後）の外接矩形を覚える受け手。 */
    private static final class Spy implements RenderBackend {
        final RenderBackend real;
        boolean full;
        String reason;
        float[] bounds;

        Spy(RenderBackend real) { this.real = real; }

        @Override public PreparedFrame prepare(RenderFrame f) { return real.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            real.render(p);
            SceneDamage.Rects d = p.damage();
            full = d == null || d.full();
            reason = d == null ? "full" : d.fullReason();
            bounds = full || d.isEmpty() ? new float[]{0, 0, 0, 0} : d.bounds();
        }

        @Override public Pixmap pixmap() { return real.pixmap(); }
        @Override public float devicePixelRatio() { return real.devicePixelRatio(); }
        @Override public void close() { real.close(); }
    }
}
