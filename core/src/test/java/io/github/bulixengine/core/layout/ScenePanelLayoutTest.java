package io.github.bulixengine.core.layout;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.common.host.TestItems;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

/** P6c: {@code <ui-panel-3d>} の中身はふつうの箱として組み、2D には描かず当てない。 */
class ScenePanelLayoutTest {
    private static EngineView view(String html) {
        StandaloneHost host = new StandaloneHost(html, 640, 480, FontResolver.FALLBACK);
        host.ui().flushInvalidation();
        return host.ui();
    }

    private static SceneLocation at(EngineView v, String id) {
        SceneLocation l = v.locate(v.findNode(id));
        assertNotNull(l, id);
        return l;
    }

    private static final String SCENE = "<body style='margin:0'><scene-3d id='s' style='display:block;width:200px;height:100px;border:3px solid red;padding:7px'>"
            + "<camera-3d position='0 0 5'></camera-3d>%s</scene-3d><p id='after' style='margin:0'>after</p></body>";

    @Test
    void panelLaysOutItsContentAtItsOwnSize() {
        EngineView v = view(SCENE.formatted("<ui-panel-3d id='a' style='width:400px'><div id='x' style='height:30px'></div>"
                + "<div id='y' style='height:500px;width:50%'></div></ui-panel-3d>"
                + "<group-3d><ui-panel-3d id='b'><div style='width:120px;height:40px'></div></ui-panel-3d></group-3d>"));
        SceneLocation a = at(v, "a"), y = at(v, "y"), b = at(v, "b");
        assertEquals(400f, a.w());
        assertEquals(530f, a.h(), "高さは中身で決まり、場面の高さで切らない");
        assertEquals(200f, y.w(), "% の基準は板");
        assertEquals(10f, a.x(), "文書の座標では場面の内容ボックスの左上");
        assertEquals(40f, y.y());
        assertEquals(120f, b.w(), "幅の既定は中身の幅（group-3d の中も同じ）");
        assertEquals(10f, b.x());
        assertEquals(120f, at(v, "after").y(), "板は場面の大きさも後ろの並びも変えない");
    }

    @Test
    void fixedAndAbsoluteBoxesStayInsideThePanel() {
        EngineView v = view(SCENE.formatted("<ui-panel-3d id='a' style='width:400px;height:300px;position:fixed;float:right;margin:50px'>"
                + "<div id='f' style='position:fixed;right:0;bottom:0;width:20px;height:20px'></div>"
                + "<div id='p' style='position:absolute;left:5px;top:6px;width:20px;height:20px'></div></ui-panel-3d>"));
        assertEquals(10f, at(v, "a").x(), "板の並びの指定は効かない");
        assertEquals(10f + 380f, at(v, "f").x());
        assertEquals(10f + 280f, at(v, "f").y());
        assertEquals(15f, at(v, "p").x());
    }

    @Test
    void panelIsNeitherPaintedNorHitIn2D() {
        EngineView v = view(SCENE.formatted("<ui-panel-3d id='a' style='width:400px;height:300px;background:#f00'><button id='k'>press</button></ui-panel-3d>"));
        assertTrue(TestItems.of(v).stream().noneMatch(i -> i.id().equals("a") || i.id().startsWith("k")), "2D の項目に出ない");
        assertEquals("s", v.hitTest(20, 20).baseId());
        assertNull(v.hitTest(300, 250), "場面の外へはみ出した板は当たらない");
        assertEquals(480f, v.scene().root.scrollHeight, "文書のスクロールできる範囲も広げない");
    }

    @Test
    void tallPanelBuildsAllOfItsContent() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 400; i++) rows.append("<div id='r").append(i).append("' style='height:20px'>").append(i).append("</div>");
        EngineView v = view("<body style='margin:0'><div style='height:100px;overflow:auto'>"
                + SCENE.substring(SCENE.indexOf("<scene-3d"), SCENE.indexOf("<p id")).formatted("<ui-panel-3d id='a'>" + rows + "</ui-panel-3d>") + "</div></body>");
        assertEquals(10f + 399 * 20f, at(v, "r399").y());
        assertFalse(v.scene().root.children.unbuiltBelow, "板の中は 2D の位置の窓で間引かない");
    }

    @Test
    void panelIsHiddenOutsideAScene() {
        EngineView v = view("<body><ui-panel-3d id='a'>text</ui-panel-3d></body>");
        assertNull(v.locate(v.findNode("a")));
    }
}
