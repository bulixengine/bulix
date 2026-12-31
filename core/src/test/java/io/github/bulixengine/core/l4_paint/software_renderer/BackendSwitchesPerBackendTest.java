package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.SceneRasterizer;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-241: CPU の描画器の比較の基準用の切り替え（画面外の項目の省略・同じフレームのクリップの共有・行ごとの近道の塗り・帯）は
 * 描画器を作るときに決める設定（{@link SceneRasterizer.Switches}）で、プロセス共有の表（以前の {@code Shortcut}）は無い。
 * 既定の描画器と全部を切った描画器を同じ JVM で交互に描いても、互いの切り替えは混ざらず、どのフレームも画素は同じ。
 */
class BackendSwitchesPerBackendTest {
    private static final int W = 320, H = 240;

    private static String html() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 120; i++) rows.append("<div class=row id=r").append(i).append(">row ").append(i).append("</div>");
        return "<style>@keyframes bob{0%{transform:translateY(0px)}50%{transform:translateY(-7px) rotate(2deg)}100%{transform:translateY(0px)}}"
                + "body{margin:0;font:12px sans-serif;background:#fafafa}"
                + ".win{width:200px;height:80px;overflow:hidden;border-radius:10px;background:#123;color:#fff;animation:bob 1.1s linear infinite}"
                + ".win div{height:14px;margin:2px;background:#6a9}"
                + ".row{height:20px;margin:2px;padding:1px 4px;background:#eef;border:1px solid #99a;box-shadow:0 1px 4px #000}"
                + ".still{width:200px;height:60px;overflow:hidden;border-radius:10px;background:#321;color:#fff}.still div{height:14px;margin:2px;background:#a96}</style>"
                + "<div class=win><div>a</div><div>b</div><div>c</div><div>d</div></div>" // 動く窓は保つ層（層の中はクリップを分け合わない）
                + "<div class=still><div>e</div><div>f</div><div>g</div></div>"
                // 行は変形の下に置く（走査は変形の下の層を範囲で飛ばせないので、画面外の行を描画器が省く。BX-322 ④ からは変形の無い画面外の層を
                // 走査が先に飛ばす）
                + "<div style='transform:translateX(1px)'>" + rows + "</div>";
    }

    @Test
    void switchesBelongToTheBackendAndDoNotLeakAcrossBackends() {
        SceneRasterizer.Switches off = new SceneRasterizer.Switches(false, false, false, false);
        StandaloneHost a = new StandaloneHost(html(), W, H, FontResolver.FALLBACK), b = new StandaloneHost(html(), W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend dflt = new SoftwareRenderBackend(W, H, 1f);
             SoftwareRenderBackend plain = new SoftwareRenderBackend(W, H, 1f, off)) {
            long now = 1000;
            boolean moved = false;
            int[] prev = null;
            for (int step = 0; step < 16; step++) {
                // 交互に描く（片方の設定が、作った後・描く途中にもう片方へ漏れないこと）
                a.frame(now, dflt, true);
                b.frame(now, plain, true);
                assertArrayEquals(plain.pixmap().pixels(), dflt.pixmap().pixels(), "フレーム " + step);
                if (prev != null && !java.util.Arrays.equals(prev, dflt.pixmap().pixels())) moved = true;
                prev = dflt.pixmap().pixels().clone();
                now += 53;
            }
            assertTrue(moved, "前提: アニメーションが進んでいる");
            assertTrue(dflt.culledItems() > 0, "既定の描画器は画面外の項目を省く: " + dflt.culledItems());
            assertEquals(0, plain.culledItems(), "省略を切った描画器は省かない");
            assertTrue(dflt.sharedClips() > 0, "既定の描画器はクリップを分け合う: " + dflt.sharedClips());
            assertEquals(0, plain.sharedClips(), "共有を切った描画器は分け合わない");
        } finally {
            a.close();
            b.close();
        }
    }

    @Test
    void defaultConstructorUsesTheDefaultSwitches() {
        SceneRasterizer.Switches d = SceneRasterizer.Switches.DEFAULT;
        assertTrue(d.cullOffscreen() && d.shareClips() && d.fastSolid() && d.strips(), "既定は全部入");
        SceneRasterizer.Switches s = d.withCullOffscreen(false).withShareClips(false).withFastSolid(false).withStrips(false);
        assertEquals(new SceneRasterizer.Switches(false, false, false, false), s);
        assertEquals(d, s.withCullOffscreen(true).withShareClips(true).withFastSolid(true).withStrips(true));
    }
}
