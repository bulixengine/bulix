package io.github.bulixengine.whole_page.scenes_3d;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import org.junit.jupiter.api.Test;

/** BX-213J: 3D の板の中身はふつうの箱として組み、2D には描かず当てない。窓の大きさ・位置・スクロールに依らない。 */
class ScenePanelLayoutTest {
    private static final String PAGE = "<body style='margin:0'><viewport-3d id='s' style='display:block;width:200px;height:100px;border:3px solid red;padding:7px'>"
            + "</viewport-3d><p id='after' style='margin:0'>after</p></body>";

    /** {@code html} の窓 {@code s} に、中身 {@code panels} の板（id は {@code a}・{@code b}…、style は {@code styles}）を映したビュー。 */
    private static EngineView view(String html, String[] styles, String... panels) {
        StandaloneHost host = new StandaloneHost(html, 640, 480, FontResolver.FALLBACK);
        Scene s = TestScenes.api(host).createScene();
        TestScenes.api(host).viewport("s").ifPresent(v -> v.setScene(s));
        for (int i = 0; i < panels.length; i++) {
            Panel3D p = s.createPanel();
            p.getElement().setId(String.valueOf((char) ('a' + i)));
            if (styles[i] != null) p.getElement().setAttribute("style", styles[i]);
            p.getElement().setInnerHTML(panels[i]);
            s.add(p);
        }
        host.ui().flushInvalidation();
        return host.ui();
    }

    private static SceneLocation at(EngineView v, String id) {
        SceneLocation l = v.locate(v.findNode(id));
        assertNotNull(l, id);
        return l;
    }

    @Test
    void panelLaysOutItsContentAtItsOwnSize() {
        EngineView v = view(PAGE, new String[] {"width:400px", null},
                "<div id='x' style='height:30px'></div><div id='y' style='height:500px;width:50%'></div>", "<div style='width:120px;height:40px'></div>");
        SceneLocation a = at(v, "a"), y = at(v, "y"), b = at(v, "b");
        assertEquals(400f, a.w());
        assertEquals(530f, a.h(), "高さは中身で決まり、窓やビューの高さで切らない");
        assertEquals(200f, y.w(), "% の基準は板");
        assertEquals(0f, a.x(), "文書の左上に置いて組む");
        assertEquals(30f, y.y());
        assertEquals(120f, b.w(), "幅の既定は中身の幅");
        assertEquals(0f, b.x());
        assertEquals(120f, at(v, "after").y(), "板は文書の並びを変えない");
    }

    @Test
    void fixedAndAbsoluteBoxesStayInsideThePanel() {
        EngineView v = view(PAGE, new String[] {"width:400px;height:300px;position:static;float:right;margin:50px;left:9px"},
                "<div id='f' style='position:fixed;right:0;bottom:0;width:20px;height:20px'></div>"
                        + "<div id='p' style='position:absolute;left:5px;top:6px;width:20px;height:20px'></div>");
        assertEquals(0f, at(v, "a").x(), "板の並びの指定は効かない");
        assertEquals(380f, at(v, "f").x());
        assertEquals(280f, at(v, "f").y());
        assertEquals(5f, at(v, "p").x());
    }

    @Test
    void panelIsNeitherPaintedNorHitIn2D() {
        EngineView v = view(PAGE, new String[] {"width:400px;height:3000px;background:#f00"}, "<button id='k'>press</button>");
        assertTrue(TestItems.of(v).stream().noneMatch(i -> i.id().equals("a") || i.id().startsWith("k")), "2D の項目に出ない");
        assertEquals("s", v.hitTest(210, 110).baseId());
        assertNull(v.hitTest(300, 250), "窓の外では板に当たらない");
        assertEquals(480f, v.scene().root.scrollHeight(), "文書のスクロールできる範囲も広げない");
    }

    /** 長い文書の下の窓でも、文書を送っても、板の中身は全て組まれ、位置も変わらない（2D の位置の窓で間引かない）。 */
    @Test
    void tallPanelBuildsAllOfItsContentWhereverThePageIs() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 400; i++) rows.append("<div id='r").append(i).append("' style='height:20px'>").append(i).append("</div>");
        EngineView v = view("<body style='margin:0'><div style='height:5000px'></div>" + PAGE.substring(PAGE.indexOf("<viewport-3d")), new String[] {null}, rows.toString());
        assertEquals(399 * 20f, at(v, "r399").y());
        ((io.github.bulixengine.web.Element) v.findNode("s")).scrollIntoView();
        v.flushInvalidation();
        assertEquals(399 * 20f, at(v, "r399").y(), "文書のスクロールは板に掛からない");
        assertEquals("s", v.hitTest(205, 480 - 60).baseId());
    }

    @Test
    void aPanelCannotBeWrittenInHtml() {
        EngineView v = view("<body><ui-panel-3d id='a'>text</ui-panel-3d><#panel-3d id='b'>text</body>", new String[0]);
        assertFalse(v.findNode("a").is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SCENE_PANEL));
        assertNull(v.findNode("b"), "< の後の # は文字");
    }
}
