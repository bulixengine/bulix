package com.nishiyu.enderframelib.core.paint.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 不透明でない背景を読んだ CPU の置き場が層を保つのをやめる範囲（M9-1 ⑤）: やめるのは、その背景を読んだ層割りの形（保つ層の節の鍵の列）と
 * 塗りの色の組の間だけ（{@link CpuLayerStore}。GPU の置き場が受け取れない形の層割りを保たないのと同じ鍵）。以前は 1 度でも読めば、描画器が
 * 生きている間ずっと、背景を読む全てのシーンで層を保たなかった（{@code translucentRead} の印）。
 *
 * <ul>
 *   <li>塗りの色が不透明になれば（背景は塗りの色の上で読むので不透明になる）、同じ形でもまた層を保つ。</li>
 *   <li>層割りの形が変われば（別の文書・層の出入り）また試し、不透明な背景なら層を保つ。</li>
 *   <li>同じ形と塗りの色の間は試し直さない（毎フレーム 2 度走査して全面で描き直さない）。</li>
 * </ul>
 */
class TranslucentBackdropRefusalTest {
    private static final int W = 400, H = 300;
    /** 動く箱（保てる層）と、その上の曇りガラスの板。{@code body} の背景は {@code %s}。 */
    private static final String FROSTED = "<style>body{margin:0;%sfont:16px sans-serif}"
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(220px,40px)}}"
            + ".m{position:absolute;left:20px;top:60px;width:60px;height:60px;background:#fe3;animation:hop 1s linear infinite alternate}"
            + ".card{position:absolute;left:120px;top:40px;width:160px;height:120px;border-radius:18px;background:rgba(255,255,255,.08);"
            + "backdrop-filter:blur(8px)}%s</style><div class=m></div><div class=card>glass</div>%s";
    /** 背景が透明なページ（既定の塗りの色も透明なので、板は不透明でない背景を読む）。 */
    private static final String CLEAR = FROSTED.formatted("", "", "");
    /** 同じ形の、背景が不透明なページ。 */
    private static final String OPAQUE = FROSTED.formatted("background:#102;", "", "");
    /** 動く箱がもう 1 つある（層割りの形が違う）、背景が不透明なページ。 */
    private static final String OPAQUE_TWO = FROSTED.formatted("background:#102;",
            ".n{position:absolute;left:300px;top:200px;width:40px;height:40px;background:#3ef;animation:hop 1s linear infinite alternate-reverse}",
            "<div class=n></div>");

    /** 透明な背景を読んだ後でも、塗りの色を不透明にすれば同じ文書の層をまた保ち、一から描いた絵と画素で一致する。 */
    @Test
    void anOpaqueCanvasColorRetainsLayersAgain() {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(CLEAR, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = clock(v);
            long t = run(v, be, clock, 1000, 6);
            assertEquals(0, retained(v, be), "透明な背景を読んだのに層を保つ");
            be.clearColor(0xFF102030);
            t = run(v, be, clock, t, 6);
            assertEquals(1, retained(v, be), "塗りの色を不透明にしても層を保たない（前に読んだ透明な背景の印が残る）");
            assertSameAsFresh(v, be, clock, t, 0xFF102030);
        }
    }

    /** 別の形の層割り（別の文書）では、前の描画器が透明な背景を読んでいても層を保つ。 */
    @Test
    void anotherLayerShapeIsTriedAgain() {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false)) {
            try (StandaloneHost v = new StandaloneHost(CLEAR, W, H, FontResolver.FALLBACK)) {
                run(v, be, clock(v), 1000, 6);
                assertEquals(0, retained(v, be), "透明な背景を読んだのに層を保つ");
            }
            try (StandaloneHost v = new StandaloneHost(OPAQUE_TWO, W, H, FontResolver.FALLBACK)) {
                Clock.Manual clock = clock(v);
                long t = run(v, be, clock, 1000, 6);
                assertEquals(2, retained(v, be), "別の文書の層を保たない（前の文書の透明な背景の印が残る）");
                assertSameAsFresh(v, be, clock, t, 0);
            }
        }
    }

    /** 不透明な背景のページはずっと層を保つ（試す前に拒まない）。 */
    @Test
    void anOpaqueBackdropKeepsLayers() {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false);
             StandaloneHost v = new StandaloneHost(OPAQUE, W, H, FontResolver.FALLBACK)) {
            run(v, be, clock(v), 1000, 8);
            assertEquals(1, retained(v, be));
        }
    }

    /**
     * 同じ形と塗りの色の間は試し直さない: 透明な背景を読んだ後の動くフレームは、層を保たない差分のフレームで描き（全面のフレームが増えない）、
     * 毎フレーム一から描いた絵と画素で一致する。
     */
    @Test
    void theRefusedShapeIsNotRetriedEveryFrame() {
        try (MotionPartialRepaintTest.Twin twin = MotionPartialRepaintTest.Twin.everyLayer();
             StandaloneHost v = new StandaloneHost(CLEAR, W, H, FontResolver.FALLBACK)) {
            Clock.Manual clock = clock(v);
            long t = run(v, twin, clock, 1000, 6);
            long full = twin.partial.fullFrames(), partial = twin.partial.partialFrames();
            run(v, twin, clock, t, 12);
            assertEquals(0, twin.partial.fullFrames() - full, "拒んだ形を毎フレーム試し直して全面で描き直した");
            assertEquals(12, twin.partial.partialFrames() - partial, "動くフレームを差分で描いていない");
            assertTrue(twin.report.isEmpty(), twin.report.toString());
            assertFalse(twin.partial.retainer().afford(v.ui().propertyTrees().transform.layers()).size() > 0, "透明な背景を読んだのに層を保つ");
        }
    }

    // ---- 補助 ----

    private static Clock.Manual clock(StandaloneHost v) {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        v.clock(clock);
        return clock;
    }

    /** {@code frames} フレームを 16 ms ずつ描き、最後の時刻を返す。 */
    private static long run(StandaloneHost v, RenderBackend be, Clock.Manual clock, long t, int frames) {
        for (int i = 0; i < frames; i++) {
            clock.advanceMillis(16);
            v.frame(t += 16, be, true);
        }
        return t;
    }

    /** 今の層割りのうち保つ層の数。 */
    private static int retained(StandaloneHost v, SoftwareRenderBackend be) {
        return be.retainer().afford(v.ui().propertyTrees().transform.layers()).size();
    }

    /** 次の 1 フレームを {@code be} で描き、同じフレームを新しい描画器で一から描いた絵と画素で一致することを確かめる（塗りの色 {@code clear}）。 */
    private static void assertSameAsFresh(StandaloneHost v, SoftwareRenderBackend be, Clock.Manual clock, long t, int clear) {
        int[] diff = {-1};
        RenderBackend check = new RenderBackend() {
            @Override public PreparedFrame prepare(RenderFrame f) { return be.prepare(f); }

            @Override
            public void render(PreparedFrame p) {
                be.render(p);
                try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f).promoteByCost(false).clearColor(clear)) {
                    fresh.render(fresh.prepare(p.frame()));
                    int[] a = be.pixmap().pixels(), b = fresh.pixmap().pixels();
                    int d = 0;
                    for (int i = 0; i < a.length; i++) if (a[i] != b[i]) d++;
                    diff[0] = d;
                }
            }

            @Override public Pixmap pixmap() { return be.pixmap(); }
            @Override public float devicePixelRatio() { return 1f; }
            @Override public void close() { }
        };
        run(v, check, clock, t, 1);
        assertEquals(0, diff[0], "層を保った絵が一から描いた絵と違う");
    }
}
