package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-185: 段組の列で切り出した断片はシーンでは同じ要素の層が列の数だけあり、節から層を引く問いは 1 対多で答える。
 * 列の間の線（{@code column-rule}）はレイアウトが置いた矩形を、容器の層が自分の背景の上・子の下に描く。
 */
class MulticolSceneTest {
    private static final String CSS = "<style>html,body{margin:0;background:#fff;font:16px/20px monospace} p{margin:0}</style>";

    @Test
    void splitParagraphHasOneLayerPerColumnAndItsBoundingRectCoversThemAll() {
        String html = CSS + "<div id=m style='columns:2;column-gap:10px;width:210px'><p id=p>a1<br>a2<br>a3<br>a4<br>a5</p></div>";
        TestBoxes.Box root = TestBoxes.layout(html, 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "p");
        assertEquals(2, parts.size(), "列ごとの断片");
        assertTrue(parts.get(0).columnSlice() && parts.get(1).columnSlice());
        assertEquals(0, parts.get(0).x(), 0.01f);
        assertEquals(110, parts.get(1).x(), 0.01f);
        assertEquals(60, parts.get(0).h(), 0.01f, "前の列の断片は列の中の行の下端まで");
        assertEquals(40, parts.get(1).h(), 0.01f, "最後の断片は箱の下端まで");
        try (StandaloneHost v = new StandaloneHost(html, 400, 300, FontResolver.FALLBACK)) {
            v.ui().flushInvalidation();
            DOMRect r = ((HtmlElement) v.root().getNodeById("p")).getBoundingClientRect();
            assertEquals(0, r.getX(), 0.01f);
            assertEquals(0, r.getY(), 0.01f);
            assertEquals(210, r.getWidth(), 0.01f, "断片の全部を合わせた幅");
            assertEquals(60, r.getHeight(), 0.01f);
            DOMRect whole = ((HtmlElement) v.root().getNodeById("m")).getBoundingClientRect();
            assertEquals(60, whole.getHeight(), 0.01f);
        }
    }

    @Test
    void unsplitBlockKeepsASingleLayer() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=a style='height:20px'></div><div id=b style='height:20px'></div></div>", 400, 300);
        assertEquals(1, TestBoxes.findAll(root, "a").size());
        assertFalse(TestBoxes.find(root, "a").columnSlice());
        assertEquals(100, TestBoxes.find(root, "b").x(), 0.01f);
    }

    @Test
    void columnRuleIsPaintedBetweenColumnsWithContent() {
        String html = CSS + "<div style='columns:3;column-gap:20px;column-rule:4px solid rgb(255,0,0);width:340px'>"
                + "<div style='height:30px;break-inside:avoid'></div><div style='height:30px;break-inside:avoid'></div></div>"; // 分けない箱 2 つ: 中身は 2 列だけ
        int[] px = render(html, 400, 60);
        // 列の幅 100・間隔 20: 1 本目の線は間隔の中央 x = 110 を挟む 108..112（中身は 2 列だけなので 230 の 2 本目は無い）
        assertEquals(0xFFFF0000, px[10 * 400 + 110], "1 本目の線");
        assertEquals(0xFFFFFFFF, px[10 * 400 + 106], "線の外");
        assertEquals(0xFFFFFFFF, px[10 * 400 + 230], "中身の無い列の間には引かない");
        assertEquals(0xFFFFFFFF, px[40 * 400 + 110], "列の高さより下には引かない");
    }

    private static int[] render(String html, int w, int h) {
        StandaloneHost view = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), w * h);
        } finally {
            view.close();
        }
    }
}
