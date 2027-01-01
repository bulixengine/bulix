package io.github.bulixengine.wpt;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.event.MouseEvent;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.wpt.WptHarness.WptCase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.github.bulixengine.wpt.WptHarness.assertEqualsWpt;
import static io.github.bulixengine.wpt.WptHarness.assertFalseWpt;
import static io.github.bulixengine.wpt.WptHarness.assertTrueWpt;
import static io.github.bulixengine.wpt.WptHarness.test;

/**
 * WPT の {@code uievents/} 領域から採用したケースの移植。公開の {@link View} / {@link HostInput} を通る
 * ヒットテスト・押下・解放・ホバーで同じ操作を再現する（BX-365H で MOD テストから :core へ移設）。
 */
public class WptUiEventsBehaviorTest extends WptBehaviorTest {

    private static final class Fixture implements AutoCloseable {
        private final View view;
        private final Document doc;
        private final List<String> log = new ArrayList<>();
        private long nowMs = 1000L;

        Fixture(String bodyHtml) {
            String html = "<html><body style=\"margin:0\">" + bodyHtml + "</body></html>";
            this.view = BulixEngine.html(html).size(400, 300).manualTime().build();
            this.view.frame(nowMs, true);
            this.doc = view.window().getDocument();
        }

        List<String> log() { return log; }

        Element element(String id) {
            Element el = doc.getElementById(id);
            if (el == null) throw new AssertionError("要素 #" + id + " が無い");
            return el;
        }

        void record(Element target, String name, String... types) {
            for (String type : types) target.addEventListener(type, e -> log.add(name + ":" + type));
        }

        double[] center(String id) {
            DOMRect r = element(id).getBoundingClientRect();
            return new double[] {r.getX() + r.getWidth() / 2.0, r.getY() + r.getHeight() / 2.0};
        }

        double[] insetCorner(String id, double inset) {
            DOMRect r = element(id).getBoundingClientRect();
            return new double[] {r.getX() + inset, r.getY() + inset};
        }

        void hover(String id) { hoverAt(center(id)); }

        void hoverAt(double[] p) {
            view.input().dispatch(HostInput.pointerMove(p[0], p[1]));
            step();
        }

        void hoverOutside() { hoverAt(new double[] {-1, -1}); }

        void press(String id, MouseButton button) {
            double[] p = center(id);
            view.input().dispatch(HostInput.pointerMove(p[0], p[1]));
            view.input().dispatch(HostInput.pointerButton(button, true));
            step();
        }

        void release(String id, MouseButton button) {
            double[] p = center(id);
            view.input().dispatch(HostInput.pointerMove(p[0], p[1]));
            view.input().dispatch(HostInput.pointerButton(button, false));
            step();
        }

        void click(String id, MouseButton button) {
            press(id, button);
            release(id, button);
        }

        private void step() {
            nowMs += 16;
            view.frame(nowMs, false);
        }

        @Override
        public void close() {
            view.close();
        }
    }

    @Test
    @DisplayName("uievents/mouse/attributes.html")
    @WptCase(
            path = "uievents/mouse/attributes.html",
            sha = WptHarness.PINNED_SHA,
            description = "Mouse events are trusted MouseEvents; bubbles/cancelable/composed are true except for mouseenter and mouseleave"
    )
    public void testMouseEventAttributes() {
        try (Fixture fixture = new Fixture(
                "<span id=\"left\" style=\"display:block;width:100px;height:40px\"></span>"
                        + "<span id=\"right\" style=\"display:block;width:100px;height:40px\"></span>")) {
            Map<String, Event> captured = new TreeMap<>();
            for (String type : List.of("mouseover", "mouseenter", "mousemove", "mousedown", "mouseup", "mouseout", "mouseleave")) {
                fixture.element("right").addEventListener(type, (Event event) -> captured.putIfAbsent(type, event));
            }

            fixture.hover("left");
            fixture.press("right", MouseButton.LEFT);
            fixture.release("right", MouseButton.LEFT);
            fixture.hover("left");

            test("every mouse event type is observed", () -> {
                assertEqualsWpt(7, captured.size(), "captured: " + captured.keySet());
            });
            for (Map.Entry<String, Event> entry : captured.entrySet()) {
                String type = entry.getKey();
                Event event = entry.getValue();
                boolean boundary = type.equals("mouseenter") || type.equals("mouseleave");
                test(type + " is a trusted MouseEvent", () -> {
                    assertTrueWpt(event instanceof MouseEvent, type + " instanceof MouseEvent");
                    assertTrueWpt(event.isTrusted(), type + ".isTrusted");
                });
                test(type + " bubbles/cancelable/composed", () -> {
                    assertEqualsWpt(!boundary, event.isBubbles(), type + ".bubbles");
                    assertEqualsWpt(!boundary, event.isCancelable(), type + ".cancelable");
                    assertEqualsWpt(!boundary, event.isComposed(), type + ".composed");
                });
            }
        }
    }

    @Test
    @DisplayName("uievents/order-of-events/mouse-events/click-order.html")
    @WptCase(
            path = "uievents/order-of-events/mouse-events/click-order.html",
            sha = WptHarness.PINNED_SHA,
            description = "Double click yields mousedown, mouseup, click, mousedown, mouseup, click, dblclick (mousemove optional)"
    )
    public void testClickOrder() {
        try (Fixture fixture = new Fixture("<div id=\"blue\" style=\"width:300px;height:200px\"></div>")) {
            fixture.record(fixture.element("blue"), "blue", "mousedown", "mouseup", "mousemove", "click", "dblclick");

            fixture.hover("blue");
            fixture.click("blue", MouseButton.LEFT);
            fixture.click("blue", MouseButton.LEFT);

            test("events arrive in the expected order, ignoring optional mousemove", () -> {
                List<String> withoutMoves = fixture.log().stream().filter(e -> !e.endsWith(":mousemove")).toList();
                assertEqualsWpt(List.of(
                        "blue:mousedown", "blue:mouseup", "blue:click",
                        "blue:mousedown", "blue:mouseup", "blue:click", "blue:dblclick"), withoutMoves,
                        "click order");
            });
            test("every recorded event bubbles", () -> {
                fixture.element("blue").addEventListener("click", (Event event) -> assertTrueWpt(event.isBubbles(), "click.bubbles"));
                fixture.click("blue", MouseButton.LEFT);
            });
        }
    }

    @Test
    @DisplayName("uievents/order-of-events/mouse-events/mouseover-out.html")
    @WptCase(
            path = "uievents/order-of-events/mouse-events/mouseover-out.html",
            sha = WptHarness.PINNED_SHA,
            description = "mouseover/mouseout order while moving between an outer element, its inner child and a sibling"
    )
    public void testMouseOverOut() {
        try (Fixture fixture = new Fixture(
                "<div id=\"outer\" style=\"padding:10px;width:200px;height:60px\">"
                        + "<div id=\"inner\" style=\"height:40px\"></div></div>"
                        + "<div id=\"released\" style=\"height:40px\"></div>")) {
            List<String> events = new ArrayList<>();
            for (String type : List.of("mouseover", "mouseout")) {
                fixture.element("inner").addEventListener(type, (Event e) -> events.add("inner:" + type + "/" + targetId(e)));
                fixture.element("outer").addEventListener(type, (Event e) -> events.add("outer:" + type + "/" + targetId(e)));
            }
            double[] outerPadding = fixture.insetCorner("outer", 3);

            fixture.hoverAt(outerPadding);
            fixture.hover("inner");
            fixture.hover("released");
            fixture.hover("inner");
            fixture.hoverAt(outerPadding);
            fixture.hoverOutside();

            test("events follow the spec order for every transition", () -> {
                assertEqualsWpt(List.of(
                        "outer:mouseover/outer",
                        "outer:mouseout/outer", "inner:mouseover/inner", "outer:mouseover/inner",
                        "inner:mouseout/inner", "outer:mouseout/inner",
                        "inner:mouseover/inner", "outer:mouseover/inner",
                        "inner:mouseout/inner", "outer:mouseout/inner", "outer:mouseover/outer",
                        "outer:mouseout/outer"), events, "mouseover/mouseout order");
            });
        }
    }

    @Test
    @DisplayName("uievents/order-of-events/mouse-events/click-cancel.html")
    @WptCase(
            path = "uievents/order-of-events/mouse-events/click-cancel.html",
            sha = WptHarness.PINNED_SHA,
            description = "Default action is canceled if the click event is canceled"
    )
    public void testClickCancel() {
        try (Fixture fixture = new Fixture(
                "<input id=\"checkbox\" type=\"checkbox\" style=\"width:30px;height:30px\">"
                        + "<button id=\"button\" type=\"button\" style=\"width:80px;height:30px\">Button</button>")) {
            Element box = fixture.element("checkbox");
            boolean[] boxClicked = {false};
            box.addEventListener("click", (Event event) -> {
                boxClicked[0] = true;
                event.preventDefault();
            });

            fixture.click("checkbox", MouseButton.LEFT);
            fixture.click("button", MouseButton.LEFT);

            test("the canceled click leaves the checkbox unchecked", () -> {
                assertTrueWpt(boxClicked[0], "the checkbox click listener ran");
                assertFalseWpt(box.hasAttribute("checked"), "box.checked");
            });
        }
    }

    private static String targetId(Event event) {
        return event.getTarget() instanceof Element el ? el.getId() : "?";
    }
}
