package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/**
 * 要素が名指す規則（{@code @keyframes}・{@code @position-try}）の中の値は、名指す要素の値で解く（BX-399B・不具合 40。{@code NamedRules}）: 変数・
 * {@code currentcolor}・根の行の高さ。解いた値は要素のスタイル（鍵）に入るので、変わったフレームも最初から作った頁と同じになる。
 */
class NamedRuleValuesTest {
    private static final String BOX = "<div id=p style='%s'><div id=t></div></div>", HALF = "#t{width:20px;height:20px;animation:k 1s linear -0.5s paused}";

    @Test
    void keyframeValuesUseTheElement() {
        same("from{width:0}to{width:100px}", "from{width:0}to{width:var(--w)}", "--w:100px");
        same("from{width:0}to{width:100px}", "from{width:0}to{width:calc(var(--w) + 2rlh)}", "--w:20px");
        same("from{width:0}to{width:60px}", "from{width:0}to{width:var(--none, 60px)}", "");
        same("from{background:red}to{background:#00f}", "from{background:red}to{background:currentcolor}", "color:#00f");
        same("from{background:red}to{background:#00f}", "from{background:red}to{background:var(--c)}", "color:#00f;--c:currentcolor");
        same("from{width:0;animation-timing-function:steps(4,end)}to{width:100px}", "from{width:0;animation-timing-function:var(--e)}to{width:100px}", "--e:steps(4,end)");
        same("from{height:0;width:auto}to{height:20px;width:auto}", "from{height:0;width:var(--none)}to{height:20px;width:var(--none)}", ""); // 解けない変数は unset
    }

    /** 変数・文字色が変わったら、走っている動きの値も変わる。 */
    @Test
    void aRunningAnimationFollowsTheElement() {
        for (String[] c : new String[][]{{"from{width:0}to{width:var(--w)}", "--w:100px", "--w:60px"}, {"from{background:red}to{background:currentcolor}", "color:#00f", "color:#0f0"}}) {
            String css = HALF + "#t{background:lime}@keyframes k{" + c[0] + "}";
            assertArrayEquals(pixels(css, BOX.formatted(c[2]), null), pixels(css, BOX.formatted(c[1]), c[2]), c[0]);
        }
    }

    /** {@code @position-try} の宣言（長い形・短縮形）の変数と単位。 */
    @Test
    void positionTryValuesUseTheElement() {
        String css = "#p{position:relative;width:200px;height:100px}#a{position:absolute;left:150px;top:0;width:20px;height:20px;anchor-name:--a}"
                + "#t{position:absolute;position-anchor:--a;left:anchor(right);top:0;width:80px;height:20px;background:red;position-try-fallbacks:--f}";
        String body = "<div id=p style='%s'><div id=a></div><div id=t></div></div>";
        for (String[] c : new String[][]{{"left:30px;top:40px", "left:var(--x);top:40px", "--x:30px"}, {"inset:40px auto auto 30px", "inset:var(--i)", "--i:40px auto auto 30px"},
                {"left:30px;top:80px", "left:30px;top:2rlh", ""}}) {
            assertArrayEquals(pixels(css + "@position-try --f{" + c[0] + "}", body.formatted(c[2]), null), pixels(css + "@position-try --f{" + c[1] + "}", body.formatted(c[2]), null), c[1]);
        }
        String moving = css + "@position-try --f{left:var(--x);top:40px}";
        assertArrayEquals(pixels(moving, body.formatted("--x:60px"), null), pixels(moving, body.formatted("--x:30px"), "--x:60px"), "変数が変わった");
    }

    private static void same(String expected, String frames, String style) {
        String css = HALF + "#t{background:lime}@keyframes k{";
        assertArrayEquals(pixels(css + expected + "}", BOX.formatted(style), null), pixels(css + frames + "}", BOX.formatted(style), null), frames);
    }

    private static int[] pixels(String css, String body, String change) {
        String page = "<html><head><style>html{line-height:40px}body{margin:0}" + css + "</style></head><body>" + body + "</body></html>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(240, 120, 1f); StandaloneHost host = new StandaloneHost(page, 240, 120, FontResolver.FALLBACK)) {
            host.clock(new Clock.Manual());
            host.frame(1000, sw, true);
            if (change != null) {
                ((HtmlElement) ((HtmlDocument) host.root().nodeDocument()).getElementById("p")).setAttribute("style", change);
                host.frame(1016, sw, true);
            }
            int[] out = new int[240 * 120];
            boolean drawn = false;
            for (int i = 0; i < out.length; i++) drawn |= (out[i] = sw.pixmap().get(i % 240, i / 240)) != out[out.length - 1];
            org.junit.jupiter.api.Assertions.assertTrue(drawn || out[0] != 0, "何も描いていない");
            return out;
        }
    }
}
