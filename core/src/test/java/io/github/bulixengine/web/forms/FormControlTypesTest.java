package io.github.bulixengine.web.forms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.HTMLButtonElement;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLFieldSetElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLObjectElement;
import io.github.bulixengine.web.HTMLOutputElement;
import io.github.bulixengine.web.HTMLSelectElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import io.github.bulixengine.web.SubmitEvent;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * フォームの部品の型（HTML §4.10）: 名前・無効・所属するフォーム・制約の検証（willValidate・validity・validationMessage・checkValidity・
 * reportValidity・setCustomValidity）と、型ごとの値（input の type・value・checked、select・textarea の value、button の type）、
 * フォームの requestSubmit・reset（BX-361A で Element から部品の型へ移した）。
 */
class FormControlTypesTest {

    private static final String PAGE = """
            <html><body><form id="f">
            <input id="i" name="n" required><input id="c" type="checkbox">
            <button id="b" name="go">go</button>
            <select id="s" name="pick"><option value="x">x</option><option value="y">y</option></select>
            <textarea id="t" name="body"></textarea>
            <output id="o" name="out"></output><fieldset id="fs" name="group"></fieldset><object id="ob" name="thing"></object>
            </form></body></html>""";

    private static View view() {
        return BulixEngine.html(PAGE).size(300, 300).build();
    }

    @Test
    void inputReflectsNameTypeValueCheckedAndDisabled() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            HTMLInputElement i = (HTMLInputElement) doc.getElementById("i");
            HTMLFormElement f = (HTMLFormElement) doc.getElementById("f");
            assertEquals("n", i.getName());
            i.setName("m");
            assertEquals("m", i.getAttribute("name"));
            assertEquals("text", i.getType(), "type の既定は text");
            i.setType("email");
            assertEquals("email", i.getType());
            assertEquals("", i.getValue());
            i.setValue("a@b");
            assertEquals("a@b", i.getValue());
            assertFalse(i.isDisabled());
            i.setDisabled(true);
            assertTrue(i.hasAttribute("disabled"));
            assertFalse(i.isWillValidate(), "無効な部品は検証に加わらない");
            i.setDisabled(false);
            assertSame(f, i.getForm());
            HTMLInputElement c = (HTMLInputElement) doc.getElementById("c");
            assertFalse(c.isChecked());
            c.setChecked(true);
            assertTrue(c.isChecked());
        }
    }

    @Test
    void validityApiOnEachListedControl() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            HTMLFormElement f = (HTMLFormElement) doc.getElementById("f");
            HTMLInputElement i = (HTMLInputElement) doc.getElementById("i");
            assertTrue(i.isWillValidate());
            assertTrue(i.getValidity().isValueMissing());
            assertFalse(i.getValidationMessage().isEmpty());
            assertFalse(i.checkValidity());
            i.setValue("x");
            assertTrue(i.checkValidity());
            i.setCustomValidity("bad");
            assertTrue(i.getValidity().isCustomError());
            assertEquals("bad", i.getValidationMessage());
            assertFalse(i.reportValidity());
            i.setCustomValidity("");

            HTMLButtonElement b = (HTMLButtonElement) doc.getElementById("b");
            assertEquals("go", b.getName());
            b.setName("go2");
            assertEquals("submit", b.getType(), "button の type の既定は submit");
            assertSame(f, b.getForm());
            assertFalse(b.isDisabled());
            b.setDisabled(true);
            assertFalse(b.isWillValidate());
            b.setDisabled(false);
            assertTrue(b.isWillValidate());
            b.setCustomValidity("no");
            assertFalse(b.checkValidity());
            assertEquals("no", b.getValidationMessage());
            assertTrue(b.getValidity().isCustomError());
            assertFalse(b.reportValidity());
            b.setCustomValidity("");

            HTMLSelectElement sel = (HTMLSelectElement) doc.getElementById("s");
            assertEquals("pick", sel.getName());
            sel.setName("pick2");
            assertEquals("x", sel.getValue(), "最初の選択肢");
            sel.setValue("y");
            assertEquals("y", sel.getValue());
            assertSame(f, sel.getForm());
            assertFalse(sel.isDisabled());
            sel.setDisabled(false);
            assertTrue(sel.isWillValidate());
            sel.setCustomValidity("pick one");
            assertFalse(sel.checkValidity());
            assertEquals("pick one", sel.getValidationMessage());
            assertTrue(sel.getValidity().isCustomError());
            assertFalse(sel.reportValidity());
            sel.setCustomValidity("");

            HTMLTextAreaElement t = (HTMLTextAreaElement) doc.getElementById("t");
            assertEquals("body", t.getName());
            t.setName("body2");
            t.setValue("hello");
            assertEquals("hello", t.getValue());
            assertSame(f, t.getForm());
            assertFalse(t.isDisabled());
            t.setDisabled(false);
            assertTrue(t.isWillValidate());
            t.setCustomValidity("short");
            assertFalse(t.checkValidity());
            assertEquals("short", t.getValidationMessage());
            assertTrue(t.getValidity().isCustomError());
            assertFalse(t.reportValidity());
            t.setCustomValidity("");

            // output・fieldset・object は検証に加わらない部品（HTML §4.10.2 の barred from constraint validation）
            HTMLOutputElement o = (HTMLOutputElement) doc.getElementById("o");
            assertEquals("out", o.getName());
            o.setName("out2");
            assertSame(f, o.getForm());
            assertFalse(o.isWillValidate());
            o.setCustomValidity("x");
            assertTrue(o.checkValidity(), "加わらない部品は常に妥当");
            assertTrue(o.reportValidity());
            assertEquals("", o.getValidationMessage(), "加わらない部品は空");
            assertTrue(o.getValidity().isCustomError(), "validity は記録する");

            HTMLFieldSetElement fs = (HTMLFieldSetElement) doc.getElementById("fs");
            assertEquals("group", fs.getName());
            fs.setName("group2");
            assertSame(f, fs.getForm());
            assertFalse(fs.isDisabled());
            fs.setDisabled(false);
            assertFalse(fs.isWillValidate());
            fs.setCustomValidity("x");
            assertTrue(fs.checkValidity());
            assertTrue(fs.reportValidity());
            assertEquals("", fs.getValidationMessage());
            assertTrue(fs.getValidity().isCustomError());

            HTMLObjectElement ob = (HTMLObjectElement) doc.getElementById("ob");
            assertEquals("thing", ob.getName());
            ob.setName("thing2");
            assertSame(f, ob.getForm());
            assertFalse(ob.isWillValidate());
            ob.setCustomValidity("x");
            assertTrue(ob.checkValidity());
            assertTrue(ob.reportValidity());
            assertEquals("", ob.getValidationMessage());
            assertTrue(ob.getValidity().isCustomError());
        }
    }

    @Test
    void formRequestSubmitAndReset() {
        try (View s = view()) {
            Document doc = s.window().getDocument();
            HTMLFormElement f = (HTMLFormElement) doc.getElementById("f");
            HTMLInputElement i = (HTMLInputElement) doc.getElementById("i");
            HTMLButtonElement b = (HTMLButtonElement) doc.getElementById("b");
            List<String> log = new ArrayList<>();
            f.addEventListener("submit", e -> {
                SubmitEvent se = (SubmitEvent) e;
                log.add("submit:" + (se.getSubmitter() == null ? "-" : se.getSubmitter().getId()));
                e.preventDefault();
            });
            f.addEventListener("reset", e -> log.add("reset"));
            assertFalse(f.reportValidity(), "required が空");
            f.requestSubmit();
            assertEquals(List.of(), log, "妥当でなければ submit を送らない");
            i.setValue("ok");
            f.requestSubmit();
            f.requestSubmit(b);
            assertEquals(List.of("submit:-", "submit:b"), log);
            DOMException notOurs = org.junit.jupiter.api.Assertions.assertThrows(DOMException.class,
                    () -> f.requestSubmit((HTMLElement) doc.createElement("button")));
            assertEquals("NotFoundError", notOurs.getName(), "フォームに属さない submitter");
            f.reset();
            assertEquals("reset", log.get(log.size() - 1));
            assertEquals("", i.getValue(), "reset で既定の値に戻る");
            assertNull(((HTMLInputElement) doc.createElement("input")).getForm());
        }
    }
}
