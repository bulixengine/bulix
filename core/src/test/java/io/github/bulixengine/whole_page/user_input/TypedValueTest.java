package io.github.bulixengine.whole_page.user_input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.observer.MutationObserverInit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 利用者が欄に入れた値（打った文字・クリック）の書き込み（BX-382）: 値で変わる規則はどの要素に掛かるものでも当て直され、属性は変わらないので
 * {@code MutationObserver} の記録は出ない（HTML: 欄の値は {@code value} 属性と別のもの）。
 */
class TypedValueTest {
    private static final String RED = "rgb(255, 0, 0)";
    private double time;

    private void frame(View v) {
        v.frame(time += 16, true);
    }

    private static View view(String html) {
        return BulixEngine.html(html).size(300, 200).manualTime().build();
    }

    private static Element id(View v, String id) {
        return v.window().getDocument().getElementById(id);
    }

    private void type(View v, String id, String text) {
        ((HTMLElement) id(v, id)).focus();
        v.input().dispatch(HostInput.text(text));
    }

    private void click(View v, String id) { click(v, id, 3); }

    /** 要素の左端から {@code dx} の所を押して離す。 */
    private void click(View v, String id, double dx) {
        DOMRect b = id(v, id).getBoundingClientRect();
        v.input().dispatch(HostInput.pointerMove(b.getX() + dx, b.getY() + 3));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
        v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        frame(v);
    }

    @TestFactory
    Stream<DynamicTest> typingReachesTheRulesOfOtherElements() {
        String label = "<label id=t>l</label>";
        return Stream.of(
                rule(":placeholder-shown + label", "<input id=f placeholder=x>" + label, "a"),
                rule(":placeholder-shown + label", "<textarea id=f placeholder=x></textarea>" + label, "a"),
                rule(":invalid + label", "<input id=f type=number>" + label, "-"),
                rule(":invalid + label", "<input id=f required>" + label, "a"),
                rule(":valid ~ label", "<input id=f required><i></i>" + label, "a"),
                rule("form:invalid label", "<form><p><input id=f required></p>" + label + "</form>", "a"),
                rule("fieldset:valid + label", "<fieldset><input id=f required></fieldset>" + label, "a"),
                rule("div:has(:placeholder-shown) label", "<div><input id=f placeholder=x>" + label + "</div>", "a"));
    }

    private DynamicTest rule(String selector, String body, String text) {
        return DynamicTest.dynamicTest(selector + " " + body, () -> {
            try (View v = view("<style>*{color:rgb(0,0,0)} " + selector + "{color:" + RED + "}</style>" + body)) {
                frame(v);
                boolean before = id(v, "t").matches(selector);
                assertEquals(before, red(v));
                type(v, "f", text);
                frame(v);
                boolean after = id(v, "t").matches(selector);
                assertTrue(before != after, "この試験の文字で、規則の当たり方が変わる");
                assertEquals(after, red(v));
            }
        });
    }

    private static boolean red(View v) {
        return v.window().getComputedStyle(id(v, "t")).getPropertyValue("color").equals(RED);
    }

    /** スクリプトの書き込みも、欄を囲むフォームの規則へ届く。 */
    @Test
    void aValueSetByAScriptReachesTheFormsRules() {
        try (View v = view("<style>*{color:rgb(0,0,0)} form:invalid label{color:" + RED + "}</style><form><div><input id=f required></div><label id=t>l</label></form>")) {
            frame(v);
            assertTrue(red(v));
            ((HTMLInputElement) id(v, "f")).setValue("a");
            frame(v);
            assertEquals(false, red(v));
            id(v, "f").setAttribute("value", "");
            frame(v);
            assertTrue(red(v));
            id(v, "f").remove();
            frame(v);
            assertEquals(false, red(v), "欄が外れても");
        }
    }

    private static List<String> records(View v) {
        List<String> seen = new ArrayList<>();
        v.window().newMutationObserver((records, self) -> records.forEach(r -> seen.add(r.getType() + ":" + r.getAttributeName())))
                .observe(v.window().getDocument().getBody(), MutationObserverInit.builder().childList(true).attributes(true).characterData(true).subtree(true).build());
        return seen;
    }

    @Test
    void typingIsNotAChangeOfAnAttribute() {
        try (View v = view("<input id=f><textarea id=a></textarea><input id=r type=range min=0 max=100 value=0 style='width:100px'><select id=s><option>a<option>b</select>")) {
            frame(v);
            List<String> seen = records(v);
            type(v, "f", "x");
            type(v, "a", "y");
            v.input().dispatch(HostInput.keyDown("Tab", "Tab", 0));
            click(v, "r", 60);
            click(v, "s"); // 開く
            v.input().dispatch(HostInput.keyDown("ArrowDown", "ArrowDown", 0));
            v.input().dispatch(HostInput.keyDown("Enter", "Enter", 0));
            frame(v);
            frame(v);
            assertEquals("x y", ((HTMLInputElement) id(v, "f")).getValue() + " " + id(v, "a").getAttribute("value"));
            assertTrue(!"0".equals(((HTMLInputElement) id(v, "r")).getValue()));
            assertEquals("b", id(v, "s").getAttribute("value"));
            assertEquals(List.of(), seen.stream().filter(s -> s.endsWith(":value")).toList());
        }
    }

    @Test
    void aClickOnACheckboxKeepsTheValueItSends() {
        try (View v = view("<form><input id=c type=checkbox value=yes><input id=r type=radio name=g value=one><label id=l>x<input id=d type=checkbox value=in></label></form>")) {
            frame(v);
            List<String> events = new ArrayList<>();
            v.window().getDocument().addEventListener("input", e -> events.add("input"));
            v.window().getDocument().addEventListener("change", e -> events.add("change"));
            click(v, "c");
            click(v, "r");
            click(v, "l");
            assertEquals("yes one in", id(v, "c").getAttribute("value") + " " + id(v, "r").getAttribute("value") + " " + id(v, "d").getAttribute("value"));
            assertTrue(((HTMLInputElement) id(v, "c")).isChecked() && ((HTMLInputElement) id(v, "r")).isChecked() && ((HTMLInputElement) id(v, "d")).isChecked());
            click(v, "c");
            assertEquals("yes", id(v, "c").getAttribute("value"));
            assertEquals(List.of("input", "change", "input", "change", "input", "change", "input", "change"), events);
        }
    }
}
