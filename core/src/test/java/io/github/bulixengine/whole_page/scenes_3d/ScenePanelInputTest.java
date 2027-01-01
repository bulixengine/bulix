package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.scene3d.Viewport3D;
import io.github.bulixengine.api.scene3d.Scene3D;
import io.github.bulixengine.api.scene3d.Scene;
import io.github.bulixengine.api.scene3d.Panel3D;
import io.github.bulixengine.api.scene3d.Camera;
import io.github.bulixengine.core.l5_host.user_input.InputFacts;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * BX-213J: 3D の板の中のフォームを、ページに置いた同じフォームと同じように操作できること。正面の板（正投影・100 px = 長さ 1・場面の中央）は、ページの
 * {@code (100, 50)} に置いた同じ HTML と 1 画素も違わない所に写るので、同じ操作の結果（値・選択・キャレットの位置・絵）を 2 つで比べる。
 */
class ScenePanelInputTest {
    private static final int W = 400, H = 300;
    private static final String STYLE = "<style>body{margin:0;background:#fff}viewport-3d{display:block;width:400px;height:300px}"
            + ".card{position:relative;width:200px;height:200px;background:#eee;font-size:16px}.card>*{position:absolute;box-sizing:border-box;margin:0}"
            + "#t{left:10px;top:10px;width:150px;height:26px}#e{left:10px;top:44px;width:180px;height:44px;background:#fff}"
            + "#r{left:10px;top:94px;width:100px;height:16px}#s{left:10px;top:116px;width:100px;height:24px}"
            + "#b{left:130px;top:116px;width:50px;height:24px;border:0;background:#c33}#b:hover{background:#3c3}"
            + "#o{left:10px;top:146px;width:180px;height:50px;overflow:auto;background:#fff}</style>";
    private static final String FORM = "<div class='card' id='card'><input id='t' value='hello world'><div id='e' contenteditable>first line<br>second</div>"
            + "<input id='r' type='range' min='0' max='100' value='0'><select id='s'><option value='a'>A</option><option value='b'>B</option></select>"
            + "<button id='b'></button><div id='o'><div style='height:300px'></div><p id='deep' style='margin:0;height:20px'>x</p><div style='height:200px'></div></div></div>";
    private static final class View implements AutoCloseable {
        final StandaloneHost host;
        final SoftwareRenderBackend canvas = new SoftwareRenderBackend(W, H);
        final Clock.Manual clock = new Clock.Manual(10_000_000_000L);
        double now = 10_000;

        View(String body) {
            host = new StandaloneHost("<html><head>" + STYLE + "</head><body>" + body + "</body></html>", W, H, FontResolver.FALLBACK);
            host.clock(clock);
        }

        Pixmap draw() {
            now += 16;
            clock.advanceMillis(16);
            host.frame(now, canvas, false);
            return canvas.pixmap();
        }

        void click(double x, double y) {
            host.mouseMove(x, y);
            host.mouseButton(true, 0);
            host.mouseButton(false, 0);
        }

        HtmlNode node(String id) { return host.ui().findNode(id); }

        @Override public void close() { host.close(); }
    }

    private static View panel() {
        return panel(0, 0, 0, s -> {
            Camera c = s.createOrthographicCamera(3, 0.1, 100);
            c.setPosition(0, 0, 10);
            return c;
        });
    }

    private static View panel(double x, double y, double z, java.util.function.Function<Scene, Camera> camera) {
        View v = new View("<viewport-3d id='scene'></viewport-3d>");
        Scene3D api = TestScenes.api(v.host);
        Scene s = api.createScene();
        Viewport3D window = api.viewport("scene").orElseThrow();
        window.setScene(s);
        window.setCamera(camera.apply(s));
        Panel3D p = s.createPanel();
        p.getElement().setId("p");
        p.getElement().setInnerHTML(FORM);
        p.setRotation(Math.toRadians(x), Math.toRadians(y), Math.toRadians(z));
        s.add(p);
        v.draw();
        v.draw();
        return v;
    }

    private static View page() {
        View v = new View("<div style='position:absolute;left:100px;top:50px'>" + FORM + "</div>");
        v.draw();
        v.draw();
        return v;
    }

    /** 同じ操作を板とページの両方にして、{@code check} の答えが同じことを確かめる。 */
    private static void same(Consumer<View> steps, java.util.function.Function<View, Object> check) {
        try (View a = panel(); View b = page()) {
            steps.accept(a);
            steps.accept(b);
            a.draw();
            b.draw();
            assertEquals(check.apply(b), check.apply(a));
            samePixels(b.draw(), a.draw());
        }
    }

    private static void samePixels(Pixmap want, Pixmap got) {
        int far = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int p = want.getStraight(x, y), q = got.getStraight(x, y);
                for (int s = 0; s < 24; s += 8) if (Math.abs((p >> s & 255) - (q >> s & 255)) > 6) { far++; break; }
            }
        }
        assertTrue(far < 40, "ページと同じ絵: 違う画素 " + far);
    }

    private static InputFacts facts(View v) { return InputFacts.of(v.host.ui(), v.host.router()); }

    private static String caret(View v) {
        float[] r = v.host.imeCursorRect();
        return r == null ? "none" : Math.round(r[0]) + "," + Math.round(r[1]) + "," + Math.round(r[2]) + "," + Math.round(r[3]);
    }

    @Test
    void textFieldsAreEditedInThePanel() {
        same(v -> {
            v.click(100 + 40, 50 + 22);
            "XY".codePoints().forEach(v.host::charTyped);
            v.host.keyDown(KeyCodes.BACKSPACE, 0);
        }, v -> v.node("t").getAttribute("value") + " " + v.host.focusedId() + " " + caret(v));
    }

    @Test
    void draggingSelectsText() {
        same(v -> {
            v.host.mouseMove(100 + 20, 50 + 22);
            v.host.mouseButton(true, 0);
            v.host.mouseMove(100 + 70, 50 + 22);
            v.host.mouseButton(false, 0);
        }, v -> {
            var s = facts(v);
            assertTrue(s.selectionEnd() > s.selectionStart());
            return s.selectionStart() + "-" + s.selectionEnd();
        });
    }

    @Test
    void imeCompositionShowsAtTheProjectedCaret() {
        same(v -> {
            v.click(100 + 150, 50 + 22);
            v.host.compositionStart();
            v.host.compositionUpdate("\u304b\u306a", 2);
        }, v -> caret(v) + facts(v).composition());
        same(v -> {
            v.click(100 + 150, 50 + 22);
            v.host.compositionStart();
            v.host.compositionUpdate("\u304b", 1);
            v.host.compositionEnd("\u4eee");
        }, v -> v.node("t").getAttribute("value") + caret(v));
    }

    @Test
    void contentEditableTakesCaretAndText() {
        same(v -> {
            v.click(100 + 40, 50 + 74);
            "Z".codePoints().forEach(v.host::charTyped);
            v.host.keyDown(KeyCodes.UP, 0);
            "Q".codePoints().forEach(v.host::charTyped);
        }, v -> v.node("e").getTextContent() + caret(v));
    }

    @Test
    void rangeSelectAndHoverFollowThePointer() {
        same(v -> {
            v.host.mouseMove(100 + 20, 50 + 102);
            v.host.mouseButton(true, 0);
            v.host.mouseMove(100 + 80, 50 + 102);
            v.host.mouseButton(false, 0);
        }, v -> v.node("r").getAttribute("value"));
        same(v -> v.host.mouseMove(100 + 150, 50 + 126), v -> v.host.ui().interactionState().hoveredNode().key());
        same(v -> v.click(100 + 40, 50 + 126), v -> v.host.input().select().openSelectId());
        same(v -> {
            v.click(100 + 40, 50 + 126);
            v.click(100 + 40, 50 + 116 + 24 + 2 + 18 + 8);
        }, v -> v.node("s").getAttribute("value"));
    }

    @Test
    void scrollingReachesTheBoxInThePanel() {
        same(v -> {
            v.host.mouseMove(100 + 60, 50 + 170);
            v.host.scroll(0, -2);
            for (int i = 0; i < 60; i++) v.draw();
        }, v -> {
            float y = v.host.ui().scrollState().getScrollY(v.node("o"));
            assertTrue(y > 60);
            return y;
        });
        same(v -> {
            v.host.mouseMove(100 + 10 + 180 - 4, 50 + 150);
            v.host.mouseButton(true, 0);
            v.host.mouseMove(100 + 10 + 180 - 4, 50 + 180);
            v.host.mouseButton(false, 0);
        }, v -> {
            float y = v.host.ui().scrollState().getScrollY(v.node("o"));
            assertTrue(y > 60, "つまみのドラッグ: " + y);
            return Math.round(y * 100);
        });
        same(v -> {
            ((Element) v.node("deep")).scrollIntoView();
            v.draw();
        }, v -> v.host.ui().scrollState().getScrollY(v.node("o")));
    }

    /** 論理の側を進めずに描画だけを進めても、板の中のスクロールと欄のキャレットは、同じ時刻を組み直した絵と同じ（BX-371 ①）。 */
    @Test
    void theScrollInThePanelGoesOnWhileTheLogicIsStill() {
        try (View a = panel(); View b = panel()) {
            for (View v : List.of(a, b)) {
                HtmlMarkup.replaceInner(v.node("o"), "<div style='height:20px;background:#cde'></div><input id='f' value='abc' style='display:block;width:90px;height:20px'>"
                        + "<div style='height:300px;background:linear-gradient(#fff,#36c)'></div>");
                v.draw();
                v.host.ui().edits().focus(v.node("f"), false);
                v.host.mouseMove(100 + 60, 50 + 150);
                v.host.scroll(0, -1);
                v.draw();
            }
            float before = v3dScroll(a);
            for (double t = a.now + 16; t < a.now + 160; t += 16) {
                b.host.frame(t, b.canvas, false);
                a.host.draw(a.canvas, t, false);
                samePixels(b.canvas.pixmap(), a.canvas.pixmap());
            }
            assertEquals(before, a.host.ui().scrollState().getScrollY(a.node("o")), "論理の側は進めていない");
            assertTrue(v3dScroll(a) > before + 10, "描いた量は進んだ: " + before + " → " + v3dScroll(a));
        }
    }

    private static float v3dScroll(View v) {
        return v.host.ui().drawnFrame().scene().properties().scroll.offsets().getScrollY(v.node("o"));
    }

    @Test
    void eventsBubbleFromThePanelToTheDocument() {
        try (View v = panel()) {
            List<String> seen = new ArrayList<>();
            for (String id : List.of("b", "p", "scene")) { // 窓の要素は板の祖先でない
                v.node(id).addEventListener("click", e -> seen.add(id + "@" + ((MouseEvent) e).getClientX() + ":" + ((HtmlNode) e.getTarget()).key()));
            }
            v.host.document().getDocumentElement().addEventListener("click", e -> seen.add("html@" + ((MouseEvent) e).getClientX() + ":" + ((HtmlNode) e.getTarget()).key()));
            v.click(250, 176);
            assertEquals(List.of("b@250.0:b", "p@250.0:b", "html@250.0:b"), seen);
        }
    }

    @Test
    void boundingRectsAndFocusMovesUseTheScreen() {
        same(v -> { }, v -> {
            DOMRect r = ((Element) v.node("b")).getBoundingClientRect();
            return Math.round(r.getX()) + "," + Math.round(r.getY()) + "," + Math.round(r.getWidth()) + "," + Math.round(r.getHeight());
        });
        same(v -> {
            v.click(100 + 40, 50 + 22);
            v.host.keyDown(KeyCodes.TAB, 0);
            v.host.keyDown(KeyCodes.TAB, 0);
        }, v -> v.host.focusedId());
        same(v -> {
            v.host.router().setInspectorEnabled(true);
            v.host.mouseMove(100 + 150, 50 + 126);
        }, v -> Math.round(v.host.router().inspected().x()) + "," + Math.round(v.host.router().inspected().y()));
    }

    @Test
    void aTurnedPanelStillTypesWhereItIsPressed() {
        try (View v = panel(20, 40, 10, s -> {
            Camera c = s.createPerspectiveCamera(17, 0.1, 100);
            c.setPosition(0, 0, 10);
            return c;
        })) {
            v.draw();
            v.draw();
            for (int at : new int[]{0, 5, 11}) {
                ((io.github.bulixengine.api.form.HTMLInputElement) v.node("t")).setSelectionRange(at, at);
                v.host.ui().edits().focus(v.node("t"), false);
                v.draw();
                float[] c = v.host.imeCursorRect();
                assertTrue(c[0] > 80 && c[0] < 320 && c[3] > 8, "キャレットは画面の板の上");
                v.click(200, 290);
                v.click(c[0] + c[2] / 2, c[1] + c[3] / 2);
                assertEquals("t", v.host.focusedId());
                assertEquals(at, facts(v).selectionStart(), "キャレットの見える所を押すと同じ位置");
            }
        }
    }

    @Test
    void theCaretBlinksOnlyInThePanelPicture() {
        try (View v = panel()) {
            v.click(100 + 150, 50 + 22);
            v.draw();
            var f = v.host.committedFrame();
            assertEquals(0, f.overlays().count(), "ページの重ね描きには足さない");
            assertNotEquals(0, f.panelOverlays(v.node("p").nodeId()).count());
            v.click(5, 5);
            v.draw();
            assertEquals("", v.host.focusedId());
            assertNull(v.host.committedFrame().inPanel());
        }
    }

    /** HTML のドラッグ＆ドロップ: 板の中の物を板の中の的へ落とす（ページに置いた同じ HTML と同じイベント）。 */
    @Test
    void htmlDragAndDropWorksInsideThePanel() {
        List<String> logs = new ArrayList<>();
        for (boolean in3d : new boolean[]{true, false}) {
            try (View v = in3d ? panel() : page()) {
                StringBuilder log = new StringBuilder();
                v.node("b").setAttribute("draggable", "true");
                v.node("b").addEventListener("dragstart", e -> {
                    ((io.github.bulixengine.api.transfer.DragEvent) e).getDataTransfer().setData("text/plain", "card");
                    log.append("start ");
                });
                v.node("o").addEventListener("dragover", io.github.bulixengine.api.event.Event::preventDefault);
                v.node("o").addEventListener("drop", e -> {
                    var d = (io.github.bulixengine.api.transfer.DragEvent) e;
                    log.append("drop ").append(d.getDataTransfer().getData("text/plain")).append(" at ").append(Math.round(d.getClientX())).append(' ');
                });
                v.node("b").addEventListener("dragend", e -> log.append("end"));
                v.draw();
                v.host.mouseMove(100 + 140, 50 + 125);
                v.host.mouseButton(true, 0);
                for (int x = 130; x >= 60; x -= 10) {
                    v.host.mouseMove(100 + x, 50 + 170);
                    v.draw();
                }
                v.host.mouseButton(false, 0);
                logs.add(log.toString());
            }
        }
        assertEquals("start drop card at 160 end", logs.get(1));
        assertEquals(logs.get(1), logs.get(0));
    }
}
