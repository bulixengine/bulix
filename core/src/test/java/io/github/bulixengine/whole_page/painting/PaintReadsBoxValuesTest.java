package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ②（決定 F・計画書 §1.5 ⑤）: 描画は select の表示の文字と inline の svg の中身を生きた DOM から辿らず、箱の木が写した値
 * （{@code DomValues#text}・{@code DomValues#svg}）を読む。DOM を変えた後の増分のフレームが、変えた後の文書を最初から開いたホストと同じ
 * 文字・画素になることで、写しが子孫の変化（選択肢の文字・svg の中の属性）と祖先の変化（svg に掛かる規則の class）で作り直されることを確かめる。
 *
 * <p>何が壊れていたか: 以前は描画が {@code HtmlMarkup.resolveSelectDisplayLabel} で select の子を辿り、svg は描くたびに部分木と文書の
 * {@code authorSheet} を読んで署名を取っていた（箱の木の外の値を描画が読む）。</p>
 */
class PaintReadsBoxValuesTest {
    private static final String SELECT = "<select id=s><option value=a>Apple</option><option value=b>Banana</option>"
            + "<option value=c></option></select>";

    @Test
    void selectLabelIsTheCopiedOptionTextAndFollowsChanges() {
        assertEquals("Apple ▾", selectText(SELECT, v -> { }), "値が無ければ最初の選択肢");
        assertEquals("Banana ▾", selectText(SELECT, v -> byId(v, "s").setAttribute("value", "b")));
        assertEquals("c ▾", selectText(SELECT, v -> byId(v, "s").setAttribute("value", "c")), "文字の無い選択肢は値");
        assertEquals("Blueberry ▾", selectText(SELECT, v -> {
            byId(v, "s").setAttribute("value", "b");
            ((HtmlNode) byId(v, "s").children().get(1)).setTextContent("Blueberry");
        }), "選択した選択肢の文字の変化（子孫の変化）も写し直す");
        assertEquals(selectText("<select id=s value=b><option value=a>Apple</option><option value=b>Blueberry</option></select>", v -> { }),
                selectText("<select id=s><option value=a>Apple</option><option value=b>Banana</option></select>", v -> {
                    byId(v, "s").setAttribute("value", "b");
                    ((HtmlNode) byId(v, "s").children().get(1)).setTextContent("Blueberry");
                }), "増分のフレームは変えた後の文書を最初から開いたのと同じ");
    }

    private static final String SVG = "<style>body{margin:0}.dark rect{fill:#0000ff}</style><div id=w>"
            + "<svg id=g width=20 height=20><rect id=r width=20 height=20 fill='#ff0000'/></svg></div>";

    @Test
    void inlineSvgIsPaintedFromTheCopiedSubtreeAndFollowsChanges() {
        assertEquals(0xFFFF0000, svgPixel(SVG, v -> { }));
        assertEquals(0xFF00FF00, svgPixel(SVG, v -> byId(v, "r").setAttribute("fill", "#00ff00")), "svg の中の属性（子孫の変化）");
        assertEquals(0xFF0000FF, svgPixel(SVG, v -> byId(v, "w").setAttribute("class", "dark")), "祖先の class で当たる規則（木の外の変化）");
        assertEquals(svgPixel(SVG.replace("<div id=w>", "<div id=w class=dark>"), v -> { }),
                svgPixel(SVG, v -> byId(v, "w").setAttribute("class", "dark")), "増分のフレームは最初から開いたのと同じ");
    }

    @Test
    void unchangedSvgKeepsItsCopy() {
        try (StandaloneHost v = new StandaloneHost(SVG + "<p id=p>x</p>", 64, 64, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(64, 64, 1f)) {
            v.frame(1000, sw, true);
            var before = svgBox(v);
            assertNotNull(before);
            byId(v, "p").setTextContent("y"); // svg の外の変化
            v.frame(1016, sw, true);
            assertSame(before, svgBox(v), "svg の内容と当たる規則が同じなら部分木を写し直さない");
            byId(v, "r").setAttribute("fill", "#ff0000"); // 同じ値を書き直す（台帳は触れるが内容は同じ）
            v.frame(1032, sw, true);
            assertSame(before, svgBox(v), "触れても署名が同じなら前回の写し");
            byId(v, "r").setAttribute("fill", "#00ff00");
            v.frame(1048, sw, true);
            assertNotSame(before, svgBox(v), "内容が変われば写し直す");
        }
    }

    /** svg の層の最新の箱が持つ写し。 */
    private static Object svgBox(StandaloneHost v) {
        var at = v.ui().locate(byId(v, "g"));
        return at == null ? null : at.layer().source().box.values.svg();
    }

    private static HtmlNode byId(StandaloneHost v, String id) {
        return (HtmlNode) ((HtmlDocument) v.root().nodeDocument()).getElementById(id);
    }

    private static String selectText(String html, Consumer<StandaloneHost> change) {
        try (StandaloneHost v = new StandaloneHost(html, 200, 80, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 80, 1f)) {
            v.frame(1000, sw, true);
            change.accept(v);
            v.frame(1016, sw, true);
            return TestItems.of(v).stream().filter(i -> i.isPart("_select")).findFirst().orElseThrow().text();
        }
    }

    private static int svgPixel(String html, Consumer<StandaloneHost> change) {
        try (StandaloneHost v = new StandaloneHost(html, 64, 64, FontResolver.FALLBACK);
             SoftwareRenderBackend sw = new SoftwareRenderBackend(64, 64, 1f).clearColor(0xFFFFFFFF)) {
            v.frame(1000, sw, true);
            change.accept(v);
            v.frame(1016, sw, true);
            return sw.pixmap().getStraight(10, 10);
        }
    }
}
