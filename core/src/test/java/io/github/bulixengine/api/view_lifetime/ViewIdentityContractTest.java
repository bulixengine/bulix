package io.github.bulixengine.api.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.PointerEvent;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.input.PointerState;
import io.github.bulixengine.api.input.PointerType;
import io.github.bulixengine.spi.element.ElementBehavior;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 公開の {@code View} の「誰の・どれの」の契約（計画書 §2.5 の BX-374 の B）: 要素の持ち主・ハンドル・描画先・ポインター。 */
class ViewIdentityContractTest {

    private static final String RED = "width:50px;height:50px;background:red";
    private static final String TWO = "<body style='margin:0'><button id=a style='position:absolute;left:0;top:0;width:50px;height:50px'>a</button>"
            + "<button id=b style='position:absolute;left:100px;top:0;width:50px;height:50px'>b</button>";

    private static View view(String html) {
        return BulixEngine.html(html).size(200, 100).manualTime().build();
    }

    // ---- 要素の持ち主

    private static View counting(String name, List<String> log) {
        return BulixEngine.html("<div id=r></div>").size(50, 50).manualTime().extension(ctx -> ctx.behaviors().register("data-count", e -> {
            log.add(name + " new");
            return new ElementBehavior() {
                @Override public void connected() { log.add(name + " +"); }
                @Override public void attributeChanged(String n, String o, String v) { log.add(name + " " + v); }
                @Override public void disconnected() { log.add(name + " -"); }
            };
        })).build();
    }

    private static Element addCounter(View v) {
        Element[] e = new Element[1];
        v.post(w -> {
            e[0] = w.getDocument().createElement("div");
            e[0].setAttribute("data-count", "1");
            w.getDocument().getElementById("r").appendChild(e[0]);
        }).join();
        return e[0];
    }

    /** 別のビューへ移した要素には、移した先の拡張の振る舞いが付き、元の拡張はもう呼ばれない。 */
    @Test
    void anElementMovedToAnotherViewUsesThatViewsBehavior() {
        List<String> log = new ArrayList<>();
        try (View b = counting("B", log)) {
            View a = counting("A", log);
            Element e = addCounter(a);
            a.post(w -> e.remove()).join();
            log.add("move");
            b.post(w -> w.getDocument().getElementById("r").appendChild(e)).join();
            a.close();
            b.post(w -> e.setAttribute("data-count", "2")).join();
        }
        assertEquals(List.of("A new", "A +", "A -", "move", "B new", "B +", "B 2", "B -"), log);
    }

    /** 外さずに直に移しても、元の振る舞いは 1 度だけ切り離され、両方が同時に付くことはない。 */
    @Test
    void anElementMovedDirectlyIsDisconnectedFromTheFirstViewFirst() {
        List<String> log = new ArrayList<>();
        try (View a = counting("A", log); View b = counting("B", log)) {
            Element e = addCounter(a);
            b.post(w -> w.getDocument().getElementById("r").appendChild(e)).join();
            a.post(w -> { }).join();
            b.post(w -> e.setAttribute("data-count", "2")).join();
        }
        assertEquals(List.of("A new", "A +", "A -", "B new", "B +", "B 2", "B -"), log);
    }

    /** 同じ文書の中で外して入れ直した要素は、同じ振る舞いのまま。 */
    @Test
    void anElementReattachedInTheSameDocumentKeepsItsBehavior() {
        List<String> log = new ArrayList<>();
        try (View a = counting("A", log)) {
            Element e = addCounter(a);
            a.post(w -> e.remove()).join();
            a.post(w -> w.getDocument().getElementById("r").appendChild(e)).join();
        }
        assertEquals(List.of("A new", "A +", "A -", "A +", "A -"), log);
    }

    /** 文書を読み込み直しても、前の文書の要素を入れれば新しい文書の振る舞いになる。 */
    @Test
    void anElementKeptAcrossALoadGetsAFreshBehavior() {
        List<String> log = new ArrayList<>();
        try (View a = counting("A", log)) {
            Element e = addCounter(a);
            a.post(w -> e.remove()).join();
            a.load("<div id=r></div>");
            a.post(w -> w.getDocument().getElementById("r").appendChild(e)).join();
        }
        assertEquals(List.of("A new", "A +", "A -", "A new", "A +", "A -"), log);
    }

    // ---- ハンドル

    /** 外した要素のハンドルを渡しても、同じ番号を使い回した新しい要素は消えない。 */
    @Test
    void hidingAStaleHandleDoesNotHideTheElementThatReusedItsNumber() {
        try (View v = view("<body style='margin:0'><div id=r></div>")) {
            ElementHandle[] old = new ElementHandle[1];
            v.post(w -> {
                w.getDocument().getElementById("r").setInnerHTML("<div style='" + RED + "'></div>");
                old[0] = v.elements().handle(w.getDocument().getElementById("r").getFirstElementChild());
            }).join();
            v.stepLogic(1);
            v.post(w -> w.getDocument().getElementById("r").setInnerHTML("")).join();
            v.stepLogic(2);
            ElementHandle[] now = new ElementHandle[1];
            v.post(w -> {
                w.getDocument().getElementById("r").setInnerHTML("<div style='" + RED + "'></div>");
                now[0] = v.elements().handle(w.getDocument().getElementById("r").getFirstElementChild());
            }).join();
            v.stepLogic(3);
            FrameSnapshot f = v.frames().committed().orElseThrow();
            v.render(f, 3, List.of(old[0]));
            assertEquals(0xffff0000, v.pixels()[5 * 200 + 5], "前の要素のハンドルは何も消さない");
            v.render(f, 3, List.of(old[0], now[0]));
            assertEquals(0, v.pixels()[5 * 200 + 5], "今の要素のハンドルは消す");
        }
    }

    // ---- 大きさの変化

    /** 大きさを変えた直後（論理の側が組み直す前）の {@code render} も、前に確定したフレームを描く。 */
    @Test
    void renderAfterResizeDrawsTheCommittedFrameAgain() {
        try (View v = view("<body style='margin:0;background:blue'>")) {
            v.stepLogic(0);
            FrameSnapshot f = v.frames().committed().orElseThrow();
            assertTrue(v.render(f, 0));
            v.resize(220, 120);
            assertTrue(v.render(f, 1), "新しい描画先には描いていない");
            assertEquals(0xff0000ff, v.pixels()[0]);
        }
    }

    /** 確定したフレームの写しは、確定し直すまで同じ値で、確定し直せば最初から作ったビューと同じ答えになる。 */
    @Test
    void theCommittedSnapshotFollowsTheCommittedFrame() {
        String wide = "<body style='margin:0'><div id=d style='width:80px;height:20px'></div>";
        try (View v = view(wide.replace("80px", "40px")); View fresh = view(wide)) {
            v.stepLogic(1);
            FrameSnapshot first = v.frames().committed().orElseThrow();
            v.stepLogic(2);
            org.junit.jupiter.api.Assertions.assertSame(first, v.frames().committed().orElseThrow());
            v.post(w -> w.getDocument().getElementById("d").setAttribute("style", "width:80px;height:20px")).join();
            v.stepLogic(3);
            fresh.stepLogic(3);
            assertEquals(boundsOfD(fresh), boundsOfD(v));
        }
    }

    private static io.github.bulixengine.api.dom.DOMRect boundsOfD(View v) {
        ElementHandle[] h = new ElementHandle[1];
        v.post(w -> h[0] = v.elements().handle(w.getDocument().getElementById("d"))).join();
        return v.frames().committed().orElseThrow().bounds(h[0]).orElseThrow();
    }

    // ---- ポインター

    private static PointerState touch(int id) {
        return PointerState.builder().type(PointerType.TOUCH).id(id).build();
    }

    private static List<String> record(View v, String... types) {
        List<String> log = new ArrayList<>();
        v.post(w -> {
            for (String id : List.of("a", "b")) {
                for (String t : types) {
                    w.getDocument().getElementById(id).addEventListener(t, 
                            e -> log.add(id + " " + t + (e instanceof PointerEvent p ? " " + p.getPointerId() : "")));
                }
            }
        }).join();
        return log;
    }

    /** 押下・ホイールは、その識別子のポインターの最後の位置で起きる。 */
    @Test
    void aPressHappensWhereThatPointerIs() {
        try (View v = view(TWO)) {
            v.frame(1, true);
            List<String> log = record(v, "pointerdown", "pointerup", "click");
            v.input().dispatch(HostInput.pointerMove(10, 10, touch(4)));
            v.input().dispatch(HostInput.pointerMove(110, 10, touch(5)));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, touch(4)));
            v.input().dispatch(HostInput.pointerMove(112, 12, touch(5))); // 押している間の別の指は、押している指を動かさない
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false, touch(4)));
            assertEquals(List.of("a pointerdown 4", "a pointerup 4", "a click"), log);
            log.clear();
            v.input().dispatch(HostInput.pointerLeave(touch(4)));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, touch(5)));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false, touch(5)));
            assertEquals(List.of("b pointerdown 5", "b pointerup 5", "b click"), log);
        }
    }

    /** 別の指が離れても、今の指の下の {@code :hover} は残る。押したまま離れた指は、ほかの指を止め続けない。 */
    @Test
    void anotherPointerLeavingDoesNotAffectTheCurrentOne() {
        try (View v = view(TWO)) {
            v.frame(1, true);
            v.input().dispatch(HostInput.pointerMove(110, 10, touch(5)));
            v.input().dispatch(HostInput.pointerMove(10, 10, touch(4)));
            v.input().dispatch(HostInput.pointerLeave(touch(5)));
            v.post(w -> assertTrue(w.getDocument().getElementById("a").matches(":hover"))).join();
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, touch(4)));
            v.input().dispatch(HostInput.pointerLeave(touch(4)));
            List<String> log = record(v, "pointermove");
            v.input().dispatch(HostInput.pointerMove(110, 10, touch(6)));
            assertEquals(List.of("b pointermove 6"), log);
        }
    }

    /** 動かしたことの無い識別子の押下は、今のポインターの位置で起きる（移動には状態を添えないホスト）。 */
    @Test
    void aPointerThatNeverMovedPressesAtTheCurrentPosition() {
        try (View v = view(TWO)) {
            v.frame(1, true);
            List<String> log = record(v, "pointerdown", "click");
            v.input().dispatch(HostInput.pointerMove(110, 10));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true, touch(7)));
            v.input().dispatch(HostInput.pointerMove(111, 11));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false, touch(7)));
            assertEquals(List.of("b pointerdown 7", "b click"), log);
        }
    }

    /** 左右の同じ修飾キーは、両方を離すまで押している。 */
    @Test
    void aModifierStaysDownUntilBothSidesAreReleased() {
        try (View v = view(TWO)) {
            v.frame(1, true);
            List<Boolean> shift = new ArrayList<>();
            v.post(w -> w.getDocument().getElementById("a").addEventListener("pointermove", e -> shift.add(((PointerEvent) e).isShiftKey()))).join();
            v.input().dispatch(HostInput.keyDown("Shift", "ShiftLeft", KeyMods.SHIFT));
            v.input().dispatch(HostInput.keyDown("Shift", "ShiftRight", KeyMods.SHIFT));
            v.input().dispatch(HostInput.keyUp("Shift", "ShiftRight", KeyMods.SHIFT));
            v.input().dispatch(HostInput.pointerMove(10, 10));
            v.input().dispatch(HostInput.keyUp("Shift", "ShiftLeft", 0));
            v.stepLogic(100); // 同じ要素の上の移動は間引かれる
            v.input().dispatch(HostInput.pointerMove(11, 11));
            assertArrayEquals(new Object[]{true, false}, shift.toArray());
        }
    }
}
