package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.web.FocusEvent;
import io.github.bulixengine.core.l2_document.dom.html_parser.*;

import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

public class FocusManagementTest {

    @Test
    @DisplayName("フォーカス移動時のイベント発火順序 (focusout -> blur -> focusin -> focus)")
    public void testFocusTransitionEventSequence() {
        HtmlDocument document = new HtmlDocument();
        HtmlElement body = HtmlElement.create("body");
        HtmlElement input1 = HtmlElement.create("input");
        input1.setId("input1");
        HtmlElement input2 = HtmlElement.create("input");
        input2.setId("input2");

        document.appendChild(body);
        body.appendChild(input1);
        body.appendChild(input2);

        // 初期状態で input1 にフォーカス
        document.setFocusedElement(input1, false);
        assertSame(input1, document.getActiveElement());

        List<String> events = new ArrayList<>();

        input1.addEventListener("focusout", ev -> {
            FocusEvent fe = (FocusEvent) ev;
            events.add("input1:focusout:bubbles=" + ev.isBubbles() + ":related=" + ((Element) fe.getRelatedTarget()).getId());
        });
        input1.addEventListener("blur", ev -> {
            FocusEvent fe = (FocusEvent) ev;
            events.add("input1:blur:bubbles=" + ev.isBubbles() + ":related=" + ((Element) fe.getRelatedTarget()).getId());
        });

        input2.addEventListener("focusin", ev -> {
            FocusEvent fe = (FocusEvent) ev;
            events.add("input2:focusin:bubbles=" + ev.isBubbles() + ":related=" + ((Element) fe.getRelatedTarget()).getId());
        });
        input2.addEventListener("focus", ev -> {
            FocusEvent fe = (FocusEvent) ev;
            events.add("input2:focus:bubbles=" + ev.isBubbles() + ":related=" + ((Element) fe.getRelatedTarget()).getId());
        });

        // input2 へフォーカス移動
        input2.focus();

        assertSame(input2, document.getActiveElement(), "activeElement が input2 に更新されること");

        List<String> expected = List.of(
                "input1:focusout:bubbles=true:related=input2",
                "input1:blur:bubbles=false:related=input2",
                "input2:focusin:bubbles=true:related=input1",
                "input2:focus:bubbles=false:related=input1"
        );
        assertEquals(expected, events, "標準仕様通りのイベント順序と bubbles/relatedTarget であること");
    }

    @Test
    @DisplayName("blur() によるフォーカス解除と activeElement の初期化")
    public void testBlurClearsActiveElement() {
        HtmlDocument document = new HtmlDocument();
        HtmlElement body = HtmlElement.create("body");
        HtmlElement input = HtmlElement.create("input");
        document.appendChild(body);
        body.appendChild(input);

        input.focus();
        assertSame(input, document.getActiveElement());

        List<String> blurEvents = new ArrayList<>();
        input.addEventListener("blur", ev -> blurEvents.add("blurred"));

        input.blur();

        assertEquals(List.of("blurred"), blurEvents);
        assertSame(body, document.getActiveElement(), "フォーカス解除後は body が activeElement になること");
    }

    /** HTML の removing steps: 外した要素（かその祖先）にあったフォーカスは body へ戻り、イベントは出ない。戻しても付いてこない。 */
    @Test
    void removingTheFocusedElementReturnsFocusToTheBody() {
        HtmlDocument document = (HtmlDocument) HtmlParser.parseDocument("<body><div id=box><p id=p><input id=i></p></div></body>");
        HtmlElement body = (HtmlElement) document.getBody(), box = (HtmlElement) document.getElementById("box"), input = (HtmlElement) document.getElementById("i");
        for (HtmlElement removed : List.of(input, box)) {
            Node parent = removed.getParentNode();
            input.focus();
            assertSame(input, document.getActiveElement());
            List<String> events = new ArrayList<>();
            for (String type : List.of("blur", "focusout", "focus", "focusin")) document.addEventListener(type, e -> events.add(e.getType()), true);
            removed.remove();
            assertSame(body, document.getActiveElement());
            assertFalse(body.matches(":focus-within"));
            parent.appendChild(removed);
            assertSame(body, document.getActiveElement());
            assertFalse(input.matches(":focus") || box.matches(":focus-within"));
            assertEquals(List.of(), events);
        }
        input.focus();
        body.appendChild(box); // 移すのも、外して足すこと
        assertSame(body, document.getActiveElement());
    }

    /** ポインタの下と押下中の要素を外すと、残った祖先までが {@code :hover}・{@code :active} のまま。 */
    @Test
    void removingTheHoveredElementLeavesItsAncestorsHovered() {
        HtmlDocument document = (HtmlDocument) HtmlParser.parseDocument("<body><div id=box><p id=p><b id=b>x</b></p></div></body>");
        HtmlElement box = (HtmlElement) document.getElementById("box"), p = (HtmlElement) document.getElementById("p"), b = (HtmlElement) document.getElementById("b");
        InteractionState state = (InteractionState) document.interactionState();
        state.setHoveredNode(b);
        state.setActiveNode(b);
        p.remove();
        assertSame(box, state.hoveredNode());
        assertSame(box, state.activeNode());
        assertTrue(box.matches(":hover") && box.matches(":active"));
        box.appendChild(p);
        assertFalse(p.matches(":hover") || b.matches(":hover") || b.matches(":active"));
    }

    @Test
    @DisplayName("disabled 要素への focus() は無視されること")
    public void testDisabledElementCannotBeFocused() {
        HtmlDocument document = new HtmlDocument();
        HtmlElement body = HtmlElement.create("body");
        HtmlElement disabledInput = HtmlElement.create("input");
        disabledInput.setAttribute("disabled", "true");
        document.appendChild(body);
        body.appendChild(disabledInput);

        disabledInput.focus();
        assertNotSame(disabledInput, document.getActiveElement(), "disabled 要素はフォーカスされないこと");
    }
}
