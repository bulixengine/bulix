package io.github.bulixengine.whole_page.handler_interference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.SubmitEvent;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * フォームとフォーカスのイベントの受け手が、同じ操作を呼び直す・要素を移す・外すとき（BX-390。どれも Chrome で測った結果）。利用者の操作との組み合わせの全ては
 * {@link io.github.bulixengine.whole_page.handler_interference.HandlerChangeMatrixTest}。
 */
class HandlerReentranceTest {
    private static final String FORM = "<form id=f><input id=a name=a value=A><input id=b name=b value=B><button id=go name=go>go</button><button id=undo type=reset>undo</button></form><form id=g></form>";

    private final List<String> log = new ArrayList<>(), errors = new ArrayList<>();

    private View open(String body) {
        View v = BulixEngine.html("<!DOCTYPE html><body>" + body).size(400, 300).manualTime().onError(r -> errors.add(r.toString())).build();
        Document d = v.window().getDocument();
        for (String type : List.of("submit", "formdata", "reset", "invalid", "input", "change", "focusin", "focus", "focusout", "blur")) {
            d.addEventListener(type, e -> log.add(type + "@" + ((Element) e.getTarget()).getId()), true);
        }
        v.frame(0, true);
        return v;
    }

    private static HTMLInputElement input(Document d, String id) { return (HTMLInputElement) d.getElementById(id); }

    private static HTMLFormElement form(Document d) { return (HTMLFormElement) d.getElementById("f"); }

    private static void click(View v, Element e) {
        DOMRect r = e.getBoundingClientRect();
        v.input().dispatch(HostInput.pointerMove(r.getX() + 3, r.getY() + 3));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
    }

    /** 知らせの中でもう 1 度リセットしても、もう 1 度知らせない。知らせるのは {@code reset} だけ。 */
    @Test
    void aResetInsideAResetDoesNothing() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            input(d, "a").setValue("typed");
            d.addEventListener("reset", e -> form(d).reset());
            form(d).reset();
            assertEquals("[reset@f] A []", log + " " + input(d, "a").getValue() + " " + errors);
        }
    }

    /** 送信の途中（{@code submit}・{@code invalid}・{@code formdata}）でもう 1 度送信しても、何も起きない。 */
    @Test
    void aSubmitInsideASubmitDoesNothing() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            for (String type : List.of("submit", "formdata")) d.addEventListener(type, e -> form(d).requestSubmit());
            form(d).requestSubmit();
            assertEquals("[submit@f, formdata@f] []", log + " " + errors);
            log.clear();
            form(d).requestSubmit();
            assertEquals("[submit@f, formdata@f] []", log + " " + errors, "終われば、次は送れる");
        }
        log.clear();
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            input(d, "a").setAttribute("required", "");
            input(d, "a").setValue("");
            d.addEventListener("invalid", e -> form(d).requestSubmit(), true);
            form(d).requestSubmit();
            assertEquals("invalid@a", log.getFirst());
            assertEquals(1, log.stream().filter(s -> s.startsWith("invalid")).count());
            assertFalse(log.contains("submit@f"));
        }
    }

    /** 受け手が例外を投げても、次の送信とリセットは止まらない。 */
    @Test
    void aFailingHandlerDoesNotBlockTheNextOne() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            boolean[] fail = {true};
            for (String type : List.of("submit", "reset")) {
                d.addEventListener(type, e -> {
                    if (fail[0]) throw new IllegalStateException("page");
                });
            }
            form(d).requestSubmit();
            form(d).reset();
            fail[0] = false;
            log.clear();
            form(d).requestSubmit();
            form(d).reset();
            assertEquals("[submit@f, formdata@f, reset@f]", log.toString());
        }
    }

    /** 文書につながっていないフォームは送れない。送信の受け手がフォームを外したら、続きは起きない。 */
    @Test
    void aFormOutsideTheDocumentIsNotSubmitted() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            HTMLFormElement f = form(d);
            d.addEventListener("submit", e -> f.remove());
            f.requestSubmit();
            assertEquals("[submit@f]", log.toString());
            f.requestSubmit();
            assertEquals("[submit@f]", log.toString());
        }
    }

    /** リセットの知らせの中で別のフォームや別のビューへ移した欄の、書きかけの値は残る（報告 17）。元のフォームに残る欄だけが戻る。 */
    @Test
    void aControlMovedAwayDuringTheResetKeepsItsDraft() {
        for (String how : List.of("別の form", "別のビュー", "form 属性", "外す")) {
            for (boolean user : new boolean[] {true, false}) {
                try (View v = open(FORM); View other = open("<form id=z></form>")) {
                    Document d = v.window().getDocument();
                    HTMLInputElement a = input(d, "a"), b = input(d, "b");
                    a.setValue("draft");
                    b.setValue("typed");
                    d.addEventListener("reset", e -> {
                        switch (how) {
                            case "別の form" -> d.getElementById("g").appendChild(a);
                            case "別のビュー" -> other.window().getDocument().getElementById("z").appendChild(a);
                            case "form 属性" -> a.setAttribute("form", "g");
                            default -> a.remove();
                        }
                    });
                    log.clear();
                    if (user) click(v, d.getElementById("undo"));
                    else form(d).reset();
                    assertEquals("draft B", a.getValue() + " " + b.getValue(), how + user);
                    assertEquals(List.of("reset@f"), log.stream().filter(s -> !s.contains("focus") && !s.contains("blur")).toList(), how + user);
                }
            }
        }
    }

    /** 検証の知らせの中で次の欄をフォームから出したら、その欄へは知らせない。 */
    @Test
    void validationSkipsAControlThatLeftTheForm() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            for (String id : List.of("a", "b")) {
                input(d, id).setAttribute("required", "");
                input(d, id).setValue("");
            }
            input(d, "a").addEventListener("invalid", e -> d.getElementById("g").appendChild(input(d, "b")));
            form(d).requestSubmit();
            assertEquals(List.of("invalid@a"), log.stream().filter(s -> s.startsWith("invalid")).toList());
        }
    }

    /** 前の要素の {@code blur} の間は、どこにもフォーカスが無い。そこで別の要素へ移せば、始めの移動は止まる。 */
    @Test
    void aHandlerThatMovesTheFocusWins() {
        for (String type : List.of("focusout", "blur")) {
            try (View v = open("<input id=a><input id=b><input id=c>")) {
                Document d = v.window().getDocument();
                input(d, "a").focus();
                log.clear();
                input(d, "a").addEventListener(type, e -> {
                    Element now = d.getActiveElement();
                    log.add("今 " + (now == null || now == d.getBody() ? "無し" : now.getId()));
                    input(d, "c").focus();
                });
                input(d, "b").focus();
                assertEquals("c", d.getActiveElement().getId(), type);
                assertTrue(log.contains("今 無し"), log.toString());
                assertFalse(log.contains("focus@b"), log.toString());
                assertEquals(1, log.stream().filter(s -> s.equals("focus@c")).count(), log.toString());
            }
            log.clear();
        }
    }

    /** 前の要素の受け手が、移す先を外すか別のビューへ移したら、どこにもフォーカスは移らず、別のビューのフォーカスも替わらない。 */
    @Test
    void theTargetMayLeaveBeforeItIsFocused() {
        for (boolean toOther : new boolean[] {false, true}) {
            try (View v = open("<input id=a><input id=b>"); View other = open("<input id=z>")) {
                Document d = v.window().getDocument(), d2 = other.window().getDocument();
                input(d2, "z").focus();
                input(d, "a").focus();
                log.clear();
                HTMLElement b = input(d, "b");
                input(d, "a").addEventListener("blur", e -> {
                    if (toOther) d2.getBody().appendChild(b);
                    else b.remove();
                });
                b.focus();
                assertEquals("z", d2.getActiveElement().getId());
                assertTrue(d.getActiveElement() == null || d.getActiveElement() == d.getBody(), String.valueOf(d.getActiveElement()));
                assertEquals("[focusout@a, blur@a]", log.toString());
            }
            log.clear();
        }
    }

    /** ラベルのクリックを部品へ渡すのは 1 度だけ（報告 18）。受け手がラベルをもう 1 度押しても回らない。 */
    @Test
    void aLabelForwardsOnce() {
        try (View v = open("<label id=l for=c>label</label><input id=c type=checkbox>")) {
            Document d = v.window().getDocument();
            HTMLElement label = (HTMLElement) d.getElementById("l");
            input(d, "c").addEventListener("click", e -> label.click());
            label.click();
            assertEquals("true []", input(d, "c").isChecked() + " " + errors);
        }
    }

    /** 送信のイベントの {@code submitter} は、押したボタン。 */
    @Test
    void theClickedButtonIsTheSubmitter() {
        try (View v = open(FORM)) {
            Document d = v.window().getDocument();
            List<Object> by = new ArrayList<>();
            d.addEventListener("submit", e -> by.add(((SubmitEvent) e).getSubmitter()));
            click(v, d.getElementById("go"));
            assertEquals(List.of(d.getElementById("go")), by);
        }
    }
}
