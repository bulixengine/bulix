package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * CPU の差分描画が、散った範囲を重ならない塊ごとに分けて描く（BX-313K。{@code DamageRegion#sealBlocks}）とき、毎フレーム全面を描き直す場合と全画素で
 * 同じ絵になり、塊の間の止まった画素を描き直さないこと。以前は範囲の外接矩形 1 つを描き直したので、離れた 2 つのボタンのホバーで間の画素まで描いた
 * （showcase のホバーで面の 26%）。
 *
 * <p>塊の間をまたぐ項目（文字・影・フィルター・混ぜ・背景のフィルター・不透明度の群・角丸の切り抜き）を置き、項目ごとに塗りを塊に収めても、
 * またぐ項目の両側が全面の絵と同じになるかを見る。保つ層のある頁（showcase）では、ホバーしたボタンが層として入り、並びの変化で同じフレームを
 * 描き直す経路も通る。</p>
 */
class SplitDamagePixelTest {
    private static final int W = 420, H = 320;

    private record Run(List<int[]> frames, List<Long> untouched, long partial) {}

    /** 四隅のボタンと、塊の間をまたぐ項目。{@code effects} なら効果の層（フィルター・混ぜ・背景のフィルター・不透明度）もまたがせる。 */
    private static String html(boolean effects) {
        String across = effects
                ? "#blur{position:absolute;left:30px;top:120px;width:360px;height:40px;background:#6a8;filter:blur(3px)}"
                + "#mix{position:absolute;left:60px;top:60px;width:300px;height:200px;background:#c63;mix-blend-mode:multiply;opacity:.8}"
                + "#glass{position:absolute;left:100px;top:180px;width:220px;height:60px;backdrop-filter:blur(4px);background:#fff3}"
                + "#group{position:absolute;left:0;top:280px;width:420px;height:30px;opacity:.6;background:#39c;border-radius:12px}"
                : "#blur{position:absolute;left:30px;top:120px;width:360px;height:40px;background:#6a8;box-shadow:0 4px 10px #0009}"
                + "#mix{position:absolute;left:60px;top:60px;width:300px;height:200px;background:#c636;border-radius:40px;overflow:hidden}"
                + "#glass{position:absolute;left:100px;top:180px;width:220px;height:60px;background:linear-gradient(90deg,#fff3,#0f08)}"
                + "#group{position:absolute;left:0;top:280px;width:420px;height:30px;background:#39c;border-radius:12px}";
        return "<style>body{margin:0;font-size:14px;background:#234;color:#fff}"
                + ".b{position:absolute;width:56px;height:24px;background:#456;border-radius:6px;transition:none}"
                + ".b:hover{background:#fc4;color:#000}"
                + "#tl{left:6px;top:6px}#tr{left:356px;top:6px}#bl{left:6px;top:290px}#br{left:356px;top:290px}"
                + across
                + "</style>"
                + "<div id=\"mix\"><p style=\"margin:20px;white-space:nowrap\">text that runs from one side of the page to the other</p></div>"
                + "<div id=\"blur\">blurred band across the page</div><div id=\"glass\"></div><div id=\"group\">group</div>"
                + "<div class=\"b\" id=\"tl\">tl</div><div class=\"b\" id=\"tr\">tr</div><div class=\"b\" id=\"bl\">bl</div><div class=\"b\" id=\"br\">br</div>";
    }

    private static final String[] CORNERS = {"tl", "tr", "bl", "br"};

    /** {@code seed} の手順を {@code steps} 手進める（ホバーの移動・離れた 2 つのボタンの文字を同じフレームで変える）。 */
    private static Run run(boolean effects, boolean damage, long seed, int steps) {
        StandaloneHost view = new StandaloneHost(html(effects), W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).partialRepaint(damage)) {
            List<int[]> frames = new ArrayList<>();
            List<Long> untouched = new ArrayList<>();
            Random rnd = new Random(seed);
            long now = 1000;
            view.frame(now, cpu, true);
            for (int step = 0; step < steps; step++) {
                if (rnd.nextInt(3) == 0) {
                    // 離れた 2 つのボタンの文字を同じフレームで変える
                    int a = rnd.nextInt(4), b = (a + 1 + rnd.nextInt(3)) % 4;
                    for (int c : new int[]{a, b}) {
                        HtmlNode n = view.root().getNodeById(CORNERS[c]);
                        if (n instanceof HtmlElement e) e.setTextContent(CORNERS[c] + rnd.nextInt(100));
                    }
                } else {
                    // 前のボタンのホバーが外れ、離れたボタンに付く（範囲は 2 つの離れた矩形）
                    view.ui().edits().hover(view.root().getNodeById(CORNERS[step % 4]));
                }
                now += 16;
                long before = cpu.untouchedPixels();
                view.frame(now, cpu, true);
                untouched.add(cpu.untouchedPixels() - before);
                frames.add(cpu.pixmap().pixels().clone());
            }
            return new Run(frames, untouched, cpu.partialFrames());
        } finally {
            view.close();
        }
    }

    private static void assertSame(boolean effects) {
        for (long seed = 1; seed <= 2; seed++) {
            Run expected = run(effects, false, seed, 24);
            Run actual = run(effects, true, seed, 24);
            assertEquals(0, expected.partial(), "比較の基準は毎フレーム全面で描く");
            assertTrue(actual.partial() > 0, "差分描画のフレームが無い");
            for (int i = 0; i < expected.frames().size(); i++) {
                assertArrayEquals(expected.frames().get(i), actual.frames().get(i), "effects=" + effects + " seed " + seed + " フレーム " + i);
            }
        }
    }

    @Test
    void splitBlocksMatchFullRepaint() {
        assertSame(false);
    }

    @Test
    void splitBlocksMatchFullRepaintUnderEffectLayers() {
        assertSame(true);
    }

    /**
     * 離れた 2 つのボタンだけが変わるフレームは、塊の間を描き直さない: 塗り直さない画素が面の 3/4 を超える（外接矩形 1 つで描くと、対角の
     * ボタンでは面のほぼ全部を描き直す）。
     */
    @Test
    void distantChangesDoNotRepaintTheGapBetweenThem() {
        Run actual = run(false, true, 3, 24);
        long screen = (long) W * H;
        int split = 0;
        for (int i = 1; i < actual.untouched().size(); i++) {
            long u = actual.untouched().get(i);
            assertTrue(u * 4 > screen * 3, "フレーム " + i + ": 塗り直さない画素 " + u + " / " + screen);
            split++;
        }
        assertTrue(split >= 20);
    }

    private static void buttons(HtmlNode n, List<HtmlNode> out) {
        if (out.size() >= 4) return;
        if ("button".equals(n.tag)) out.add(n);
        for (HtmlNode c : n.children()) buttons(c, out);
    }

    /**
     * 保つ層のある頁（showcase）で離れたボタンへホバーを移す: ホバーしたボタンが層として入り、層の並びの変化で同じフレームを描き直す（BX-313K）。
     * 描き直す走査の始めに、1 度目の走査が描いた画素を描いた範囲の外接矩形で消していたので、塊の間の前のフレームの絵が透明になった（画面の 3 割）。
     */
    @Test
    void retainedLayersEnteringOnDistantButtonsMatchFullRepaint() throws Exception {
        String html = TestDocuments.read("showcase.html").replace("\r\n", "\n");
        try (StandaloneHost a = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK);
             StandaloneHost b = new StandaloneHost(html, 800, 600, FontResolver.FALLBACK);
             SoftwareRenderBackend partial = new SoftwareRenderBackend(800, 600, 1f);
             SoftwareRenderBackend full = new SoftwareRenderBackend(800, 600, 1f).partialRepaint(false)) {
            long now = 10_000L;
            a.frame(now, partial, true);
            b.frame(now, full, true);
            List<HtmlNode> ka = new ArrayList<>(), kb = new ArrayList<>();
            buttons(a.root(), ka);
            buttons(b.root(), kb);
            assertEquals(4, ka.size());
            long untouched = partial.untouchedPixels();
            for (int round = 0; round < 2; round++) {
                for (int i = 0; i <= ka.size(); i++) {
                    a.ui().edits().hover(i < ka.size() ? ka.get(i) : null);
                    b.ui().edits().hover(i < kb.size() ? kb.get(i) : null);
                    now += 16;
                    a.frame(now, partial, true);
                    b.frame(now, full, true);
                    assertArrayEquals(full.pixmap().pixels(), partial.pixmap().pixels(), "周 " + round + " 手 " + i);
                }
            }
            assertTrue(partial.untouchedPixels() > untouched, "差分描画のフレームが無い");
        }
    }
}
