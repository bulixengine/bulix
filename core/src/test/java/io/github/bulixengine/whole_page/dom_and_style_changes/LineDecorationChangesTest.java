package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.html.HTMLElement;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * 行の箱の飾り（BX-345 ㉓）を書き換えた後の絵は、書き換えた後の文書から最初に作った絵と同じ: 効果を持つインラインの箱の中の原子・
 * {@code ::first-line}・引用符・マーカー。置き場所と色は {@code InlineChromeParityTest} の表が Chrome と比べる。
 */
class LineDecorationChangesTest {
    private static final int W = 200, H = 120;
    private static final FontResolver AHEM = new SystemFonts(List.of(new SystemFonts.Face(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"), 0,
            Set.of("ahem"), "Ahem", 400, false, 5)), Locale.ROOT);
    private static final String HEAD = "<!DOCTYPE html><style>html{background:#fff}body{margin:0;font:10px/20px Ahem;color:#444}i{display:inline-block;width:20px;height:10px;background:red}"
            + ".l::first-line{background:linear-gradient(90deg,lime,blue);color:#fff}.f{float:left;width:30px;height:15px;background:orange}ol,ul{margin:0;padding:0 0 0 40px}</style>";

    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).fonts(AHEM);
        long t = 1000;

        Page(String body) {
            view = new StandaloneHost(HEAD + body, W, H, AHEM);
            draw();
        }

        int[] draw() {
            view.frame(t += 16, cpu, true);
            return Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }

        HTMLElement get(String id) {
            return (HTMLElement) view.document().getElementById(id);
        }

        @Override
        public void close() {
            cpu.close();
            view.close();
        }
    }

    /** 書き換えを 1 つずつ重ね、毎回、同じ中身から作った面と比べる。 */
    @SafeVarargs
    private static void sameAsFresh(String body, Consumer<Page>... steps) {
        try (Page p = new Page(body)) {
            int[] before = p.draw();
            for (int i = 0; i < steps.length; i++) {
                steps[i].accept(p);
                int[] now = p.draw();
                assertFalse(Arrays.equals(before, now), i + " 番目の書き換えが絵に出ない: " + body);
                String html = p.view.document().getBody().getInnerHTML();
                try (Page fresh = new Page(html)) {
                    assertArrayEquals(fresh.draw(), now, i + " 番目の書き換えの後: " + html);
                }
                before = now;
            }
        }
    }

    private static Consumer<Page> style(String id, String name, String value) {
        return p -> p.get(id).getStyle().setProperty(name, value);
    }

    @Test
    void atomsInsideInlineEffectsFollowTheirBox() {
        for (String effect : new String[] {"opacity:.5", "position:relative;left:7px;top:3px", "position:relative;z-index:1;opacity:.6", "filter:invert(1)", "mix-blend-mode:multiply"}) {
            sameAsFresh("<div>aa <span id=s style=\"" + effect + "\">b<i id=i></i><i><u id=u>c</u></i></span> dd <i id=j></i></div>",
                    style("i", "width", "35px"), style("i", "background", "blue"), style("u", "color", "lime"), p -> p.get("u").setTextContent("cc"),
                    style("s", "opacity", ".25"), style("j", "width", "5px"), p -> p.get("i").remove(), style("s", "opacity", "1"));
        }
    }

    /** 効果のある箱の中の原子にも、ずらした位置で当たる。 */
    @Test
    void atomsInsideInlineEffectsAreHitWhereTheyArePainted() {
        try (Page p = new Page("<div>aa <span id=s style=\"position:relative;left:50px;opacity:.5\"><i id=i></i></span></div>")) {
            assertEquals(30 + 50, p.get("i").getBoundingClientRect().getLeft(), 0.01);
            SceneHit hit = p.view.ui().hitTest(85, 10);
            assertTrue(hit != null && hit.node() == (Object) p.get("i"), "描いた位置で当たる: " + hit);
            SceneHit old = p.view.ui().hitTest(35, 10);
            assertTrue(old == null || old.node() != (Object) p.get("i"), "元の位置では当たらない: " + old);
        }
    }

    @Test
    void theFirstLineFollowsTheLinesBelowIt() {
        sameAsFresh("<div id=d class=l style=\"width:120px\"><b id=f class=f></b>aaa bbb ccc <span id=s>ddd</span> eee</div>",
                style("f", "width", "60px"), style("d", "width", "90px"), p -> p.get("f").remove(), style("s", "font-size", "20px"), style("d", "width", "160px"),
                p -> p.get("d").setClassName(""), p -> p.get("d").setClassName("l"));
    }

    @Test
    void quotesAndMarkersFollowTheDocument() {
        sameAsFresh("<ol id=o><li id=a>aa</li><li id=b>bb</li><li id=c>cc</li></ol>", style("a", "list-style", "none"),
                style("b", "list-style", "linear-gradient(red,blue) inside"), style("b", "font-size", "30px"), style("b", "list-style", "linear-gradient(red,blue) outside"),
                p -> p.get("a").remove(), style("c", "list-style-type", "'xx'"));
    }

    /** 2 行の字のある所（10px おきの升。字の真ん中の高さ）。 */
    private static String covered(int[] px) {
        StringBuilder b = new StringBuilder();
        for (int y : new int[] {8, 28}) {
            for (int x = 5; x < 100; x += 10) b.append(px[y * W + x] != px[70 * W + x] ? '#' : ' ');
            b.append(y == 8 ? "/" : "");
        }
        return b.toString();
    }

    /** 書いている途中の文字も欄の幅で折り返し、欄の値は変わらない（BX-345 ⑳）。 */
    @Test
    void theCompositionWrapsLikeTheValueItWillBecome() {
        String area = "<textarea id=a style=\"display:block;box-sizing:border-box;margin:0;width:80px;height:80px;padding:0;border:0;resize:none;outline:0;font:10px/20px Ahem\">%s</textarea>";
        try (Page p = new Page(area.formatted("aaaa ")); Page whole = new Page(area.formatted("aaaa bbbbbb"))) {
            for (Page x : new Page[] {p, whole}) x.get("a").focus();
            ((io.github.bulixengine.api.form.HTMLTextAreaElement) p.get("a")).setSelectionRange(5, 5);
            p.view.compositionStart();
            p.view.compositionUpdate("bbbbbb", 6);
            int[] now = p.draw(), want = whole.draw();
            assertEquals("####      /######    ", covered(want), "確定した値の字");
            assertEquals(covered(want), covered(now), "書いている途中の字（色は違ってよい）");
            assertEquals("aaaa ", ((io.github.bulixengine.api.form.HTMLTextAreaElement) p.get("a")).getValue());
        }
    }
}
