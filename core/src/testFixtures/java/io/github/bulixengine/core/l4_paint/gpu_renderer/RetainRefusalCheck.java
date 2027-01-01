package io.github.bulixengine.core.l4_paint.gpu_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.RetainedLayerScenes;

/**
 * BX-313E の番人（GPU。GL の {@code GlRetainRefusalTest}・Vulkan の {@code VkRetainRefusalTest} が同じ場面を使う）: 保つ層の置き場が層割りを
 * 保てなかった後、同じ鍵の層割りでも変形・切り抜き・倍率・文書が変われば試し直し、変わらなければ毎フレーム試し直さない。不透明度が 0 に
 * なる層は拒まない。どの場面も毎フレーム新しい描画器で全面に描いた画素と一致する。CPU の背景の不透明性は {@code TranslucentBackdropRefusalTest}。
 */
public final class RetainRefusalCheck {
    public static final int W = 400, H = 300;

    /** GPU の描画器（{@link GpuRenderBackend}）を、描画の口から取り出す。 */
    public interface Gpu {
        GpuRenderBackend of(RenderBackend backend);
    }

    /** 保つ値打ちのある重い層 {@code #a} が祖先 {@code #w} の中で動く。{@code %s} は {@code #w} と {@code #a} の追加の宣言。 */
    private static final String PAGE = "<style>body{margin:0;background:#eef;font:11px sans-serif}" + RetainedLayerScenes.HEAVY
            + "@keyframes hop{from{transform:translate(0,0)}to{transform:translate(110px,50px)}}"
            + "@keyframes grow{from{transform:translate(0,0) scale(1)}to{transform:translate(110px,50px) scale(1.5)}}"
            + "@keyframes fade{from{opacity:1}to{opacity:0}}"
            + "#w{position:absolute;left:20px;top:20px;width:340px;height:240px;%s}"
            + "#a{position:absolute;left:10px;top:10px;width:170px;padding:6px;background:#fff;animation:hop .8s linear infinite alternate%s}"
            + "</style><div id=w><div id=a>" + RetainedLayerScenes.ROWS + "</div></div>";
    /** 祖先が斜めの変形（写す形を受け取れない）。 */
    public static final String SKEWED = PAGE.formatted("transform:skewX(20deg)", "");
    /** 同じ形の、祖先が変形しない文書。 */
    public static final String PLAIN = PAGE.formatted("", "");
    /** 重い層が 0 まで薄れる（0 の時刻を描く: 50 ms 刻みで 200 ms の往復。不透明度だけを補間する層は写すときに不透明度を掛ける）。 */
    public static final String FADE = PAGE.formatted("", ";animation:fade .2s linear infinite alternate");

    private RetainRefusalCheck() {
    }

    /** 不透明度が 0 になるフレームでも層割りを拒まず、層を保って重ね続ける（以前は 0 で受け取れないとして、その形を以後保たなかった）。 */
    public static void aFadeToZeroKeepsRetaining(PartialRepaintCheck.Maker maker, Gpu gpu) {
        run(maker, gpu, FADE, (v, t, s) -> {
            s.frames(v, 24, 50);
            assertEquals(0, s.giveUps(), "不透明度 0 の層で層割りを拒んだ");
            assertTrue(s.composites() >= 18, "層を保って重ねていない: " + s.composites()); // 0 のフレームは写すものが無い
        });
    }

    /** 祖先の斜めの変形で拒んだ後、毎フレームは試し直さず、変形を外せば同じ鍵の層割りを保つ。 */
    public static void anotherAncestorTransformIsTriedAgain(PartialRepaintCheck.Maker maker, Gpu gpu) {
        run(maker, gpu, SKEWED, (v, t, s) -> {
            s.frames(v, 4, 29);
            long refused = s.giveUps();
            assertTrue(refused >= 1, "斜めの変形の層割りを拒んでいない");
            s.frames(v, 8, 29);
            assertEquals(refused, s.giveUps(), "シーンが変わらないのに毎フレーム試し直した");
            assertEquals(0, s.composites(), "受け取れない形の層を重ねた");
            style(v, "w", "transform:none");
            s.frames(v, 8, 29);
            assertEquals(refused, s.giveUps(), "変形を外した後も拒んだ");
            assertTrue(s.composites() >= 7, "変形を外しても層を保たない（鍵だけで拒み続けた）: " + s.composites());
        });
    }

    /** 拒む事情が残ったまま倍率だけ変われば 1 度だけ試し直し、その後は毎フレーム試し直さない。 */
    public static void anotherScaleIsTriedOnce(PartialRepaintCheck.Maker maker, Gpu gpu) {
        run(maker, gpu, SKEWED, (v, t, s) -> {
            s.frames(v, 6, 29);
            long refused = s.giveUps();
            style(v, "a", "animation:grow .8s linear infinite alternate");
            s.frames(v, 10, 29);
            assertEquals(refused + 1, s.giveUps(), "倍率の変わった層割りを 1 度だけ試し直していない");
            assertEquals(0, s.composites());
        });
    }

    /** 同じ描画器で別の文書（同じ鍵の層割り）へ切り替えれば試し直し、受け取れる形なら層を保つ。 */
    public static void anotherDocumentIsTriedAgain(PartialRepaintCheck.Maker maker, Gpu gpu) {
        try (PartialRepaintCheck.Twin twin = new PartialRepaintCheck.Twin(W, H, 1f, maker)) {
            Stats s = new Stats(twin, gpu.of(twin.partial));
            try (StandaloneHost v = new StandaloneHost(SKEWED, W, H, FontResolver.FALLBACK)) {
                s.frames(v, 6, 29);
            }
            assertTrue(s.giveUps() >= 1, "斜めの変形の層割りを拒んでいない");
            long refused = s.giveUps();
            try (StandaloneHost v = new StandaloneHost(PLAIN, W, H, FontResolver.FALLBACK)) {
                s.frames(v, 8, 29);
            }
            assertEquals(refused, s.giveUps());
            assertTrue(s.composites() >= 7, "別の文書の層を保たない（前の文書の拒否が残る）: " + s.composites());
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    // ---- 補助 ----

    private interface Script {
        void run(StandaloneHost v, long t, Stats s);
    }

    private static void run(PartialRepaintCheck.Maker maker, Gpu gpu, String html, Script script) {
        try (PartialRepaintCheck.Twin twin = new PartialRepaintCheck.Twin(W, H, 1f, maker);
             StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            Stats s = new Stats(twin, gpu.of(twin.partial));
            script.run(v, 0, s);
            if (!twin.report.isEmpty()) fail(twin.report.toString());
        }
    }

    /** {@code id} の要素の {@code style} 属性を {@code css} にする。 */
    private static void style(StandaloneHost v, String id, String css) {
        v.document().getElementById(id).setAttribute("style", css);
    }

    /** 範囲で描く描画器の数え（拒んだフレームと、層を重ねたフレーム）と時刻。 */
    private static final class Stats {
        final PartialRepaintCheck.Twin twin;
        final GpuRenderBackend gpu;
        long t = 10_000L;

        Stats(PartialRepaintCheck.Twin twin, GpuRenderBackend gpu) {
            this.twin = twin;
            this.gpu = gpu;
        }

        void frames(StandaloneHost v, int n, long step) {
            for (int i = 0; i < n; i++) v.frame(t += step, twin, true);
        }

        long giveUps() { return gpu.retained.giveUps(); }

        long composites() { return gpu.retainedComposites(); }
    }
}
