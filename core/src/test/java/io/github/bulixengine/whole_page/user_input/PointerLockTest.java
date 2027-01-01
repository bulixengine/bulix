package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.FakeWindowSystem;
import io.github.bulixengine.core.l5_host.native_window.WindowApp;
import io.github.bulixengine.host.PointerState;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.KeyboardEvent;
import io.github.bulixengine.web.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** BX-213J: ポインタの捕捉（W3C Pointer Lock）— 相対の移動とボタンが捕捉した要素へ届き、HTML の UI の操作と切り替わること。 */
class PointerLockTest {
    private static final String HTML = "<html><head><style>body{margin:0}#game{width:200px;height:60px}#b{width:100px;height:40px;background:#000}"
            + "#b:hover{background:#fff}</style></head><body><div id='game'></div><button id='b'>b</button><input id='t'></body></html>";

    private final List<String> log = new ArrayList<>();

    private StandaloneHost open() {
        StandaloneHost v = new StandaloneHost(HTML, 200, 160, FontResolver.FALLBACK);
        for (String id : List.of("game", "b")) {
            HtmlNode n = v.ui().findNode(id);
            for (String t : List.of("mousedown", "mouseup", "click", "wheel")) n.addEventListener(t, e -> log.add(id + " " + t));
            n.addEventListener("mousemove", e -> {
                MouseEvent m = (MouseEvent) e;
                log.add(id + " move " + (int) m.getMovementX() + "," + (int) m.getMovementY() + " at " + (int) m.getClientX() + "," + (int) m.getClientY());
            });
        }
        for (String t : List.of("pointerlockchange", "pointerlockerror")) {
            v.document().addEventListener(t, e -> log.add(t + " " + (v.document().getPointerLockElement() != null)));
        }
        v.document().addEventListener("keydown", e -> log.add("key " + ((KeyboardEvent) e).getKey()));
        return v;
    }

    private static Element game(StandaloneHost v) { return (Element) v.ui().findNode("game"); }

    /** コールバックの外で頼んだ捕捉の知らせ（マイクロタスク）を、フレームの初めと同じに動かす。 */
    private static void settle(StandaloneHost v) { v.post(() -> ((HtmlDocument) v.document()).window().performMicrotaskCheckpoint()); }

    private List<String> took() {
        List<String> out = List.copyOf(log);
        log.clear();
        return out;
    }

    @Test
    void movementGoesToTheElementAsDeltasUntilEscape() {
        try (StandaloneHost v = open()) {
            v.mouseMove(10, 10);
            took();
            v.post(() -> game(v).requestPointerLock());
            settle(v);
            assertSame(game(v), v.document().getPointerLockElement());
            assertEquals(List.of("pointerlockchange true"), took());
            v.mouseMove(100, 80); // ホストがカーソルを動かしたかもしれない最初の位置は 0 から数える
            v.mouseMove(105, 77);
            v.mouseMove(-500, 77); // 座標はビューの外へ続いてよい
            assertEquals(List.of("game move 0,0 at 10,10", "game move 5,-3 at 10,10", "game move -605,0 at 10,10"), took());
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            v.scroll(0, 1);
            assertEquals(List.of("game mousedown", "game mouseup", "game click", "game wheel"), took());
            v.dispatch(r -> r.keyDown('W', 0, "w", "KeyW", false), done -> { });
            assertEquals(List.of("key w"), took(), "キーは文書へ届く");
            v.keyDown(KeyCodes.ESCAPE, 0);
            settle(v);
            assertNull(v.document().getPointerLockElement());
            assertEquals(List.of("pointerlockchange false"), took(), "Esc は捕捉を放すだけで、頁へは届かない");

            v.mouseMove(20, 80);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertEquals(List.of("b move 0,0 at 20,80", "b mousedown", "b mouseup", "b click"), took(), "放した後は HTML の操作に戻る");
        }
    }

    /** 窓が相対の量だけを送る間に捕捉が終わったら、次の絶対の位置までの隔たりを移動量にしない（視点が一度に飛ぶ）。 */
    @Test
    void theFirstPositionAfterRelativeMotionIsNotAMove() {
        try (StandaloneHost v = open()) {
            v.mouseMove(10, 10);
            v.post(() -> game(v).requestPointerLock());
            v.dispatch(r -> r.mouseMoveBy(5, -3, PointerState.builder().build()), done -> { });
            v.post(() -> v.document().exitPointerLock());
            settle(v);
            took();
            v.mouseMove(20, 80);
            assertEquals(List.of("b move 0,0 at 20,80"), took());
        }
    }

    @Test
    void thePageStaysUntouchedWhileCaptured() {
        try (StandaloneHost v = open()) {
            v.post(() -> game(v).requestPointerLock());
            v.mouseMove(20, 80);
            v.mouseButton(true, 0);
            v.mouseButton(false, 0);
            assertNotEquals("b", v.focusedId());
            assertNull(v.ui().interactionState().hoveredNode(), "捕捉の間は文書のホバーへ渡さない");
            assertTrue(took().stream().noneMatch(s -> s.startsWith("b ")));
        }
    }

    @Test
    void aPressThatCapturesEndsInTheCapturedElement() {
        try (StandaloneHost v = open()) {
            v.ui().findNode("b").addEventListener("mousedown", e -> game(v).requestPointerLock());
            v.mouseMove(20, 80);
            v.mouseButton(true, 0);
            took();
            v.mouseButton(false, 0);
            assertEquals(List.of("game mouseup", "game click"), took());
            assertNull(v.ui().interactionState().activeNode(), "押した印は残らない");
            v.post(() -> v.document().exitPointerLock());
            v.mouseMove(30, 80);
            assertTrue(v.input().textEdit() != null && v.ui().inputState().dragging == null);
        }
    }

    @Test
    void removingTheElementOrTheDocumentEndsTheCapture() {
        try (StandaloneHost v = open()) {
            Document d = v.document();
            v.post(() -> game(v).requestPointerLock());
            Element g = game(v);
            settle(v);
            took();
            v.post(g::remove);
            assertNull(v.inputFacts().pointerLock());
            assertNull(d.getPointerLockElement());
            settle(v);
            assertEquals(List.of("pointerlockchange false"), took());
            Element loose = d.createElement("div");
            v.post(loose::requestPointerLock);
            settle(v);
            assertEquals(List.of("pointerlockerror false"), took(), "文書に無い要素は捕捉できない");
        }
    }

    /** 捕捉した要素が外れたら、すぐ次のフレームの前に戻しても・親ごと移しても・別のビューへ移しても、捕捉は終わる（BX-386）。 */
    @Test
    void theCaptureEndsWhenTheElementLeavesEvenIfItComesBack() {
        for (String way : List.of("remove", "back", "with its parent", "to another view")) {
            log.clear();
            try (StandaloneHost v = open(); StandaloneHost other = new StandaloneHost("<body style='margin:0'><div id='c'></div></body>", 200, 160, FontResolver.FALLBACK)) {
                Document d = v.document();
                Element g = game(v), body = d.getBody();
                other.document().addEventListener("click", e -> log.add("other click"));
                v.post(g::requestPointerLock);
                settle(v);
                assertSame(g, d.getPointerLockElement());
                took();
                v.post(() -> {
                    Element box = d.createElement("div");
                    if (way.equals("with its parent")) {
                        body.appendChild(box);
                        box.appendChild(g); // もう 1 度捕捉してから、親ごと移す
                        g.requestPointerLock();
                        box.remove();
                        body.appendChild(box);
                    } else {
                        g.remove();
                        if (way.equals("back")) body.insertBefore(g, body.getFirstChild());
                        if (way.equals("to another view")) other.document().getElementById("c").appendChild(g);
                    }
                });
                assertNull(d.getPointerLockElement(), way);
                assertNull(other.document().getPointerLockElement(), way);
                assertNull(v.inputFacts().pointerLock(), way);
                settle(v);
                assertTrue(took().contains("pointerlockchange false"), way + ": 知らせは元の文書へ");
                v.mouseMove(20, 150);
                v.mouseButton(true, 0);
                v.mouseButton(false, 0);
                assertEquals(List.of(), took(), way + ": 元のビューの入力は、捕捉していた要素へ届かない");
            }
        }
    }

    @Test
    void theWindowHidesTheCursorAndSendsRelativeMotion() {
        Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        FakeWindowSystem system = new FakeWindowSystem(clock);
        system.screenScale = 2f;
        try (WindowApp app = new WindowApp(system, clock); StandaloneHost v = open()) {
            app.open(WindowSpec.of("lock", 200, 160).render(WindowSpec.Render.SOFTWARE), v, null);
            FakeWindowSystem.FakeWindow w = system.opened.get(0);
            app.step();
            w.move(40, 40);
            system.pollEvents();
            v.post(() -> game(v).requestPointerLock());
            app.step();
            assertTrue(w.locked());
            took();
            int shapes = w.cursorCalls();
            w.moveBy(10, -6);
            system.pollEvents();
            assertEquals(List.of("game move 5,-3 at 20,20"), took(), "窓の画素は倍率で割って CSS px に");
            assertEquals(shapes, w.cursorCalls(), "捕捉の間は形を渡さない");
            w.osFocus(false);
            system.pollEvents();
            app.step();
            assertFalse(w.locked(), "窓が前面でなくなったら放す");
            assertEquals(List.of("pointerlockchange false"), took());
            w.move(40, 170);
            system.pollEvents();
            assertEquals(CursorShape.DEFAULT, w.cursor(), "放した後は形を渡し直す");

            v.post(() -> game(v).requestPointerLock());
            app.step();
            assertTrue(w.locked());
            took();
            w.loseLock();
            system.pollEvents();
            app.step();
            settle(v);
            assertFalse(w.locked());
            assertEquals(List.of("pointerlockchange false"), took(), "窓の系が捕捉を解いたら、頁の捕捉も終わる");

            w.canLock(false);
            took();
            v.post(() -> game(v).requestPointerLock());
            app.step();
            settle(v);
            assertFalse(w.locked());
            assertEquals(List.of("pointerlockchange true", "pointerlockerror false"), took(), "捕捉できない窓は頁へ返す");
            assertNull(v.document().getPointerLockElement());
        }
    }

    @Test
    void unlockedMovesReportTheMotionBetweenEvents() {
        try (StandaloneHost v = open()) {
            v.mouseMove(10, 10);
            took();
            v.mouseMove(12, 11); // 同じ要素の上の移動のイベントは間隔をおいて送る: 送らなかった量は次に足す
            v.mouseMove(15, 13);
            v.mouseMove(20, 80);
            int x = 0;
            for (String s : took()) if (s.contains(" move ")) x += Integer.parseInt(s.split(" ")[2].split(",")[0]);
            assertEquals(10, x);
        }
    }
}
