package io.github.bulixengine.web.forms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 部品の持ち主の form（HTML §4.10.17.3。BX-388）: {@code form} 属性があれば、文書でその id を持つ最初の要素が form のときだけそれで、祖先の form には
 * 戻らない。属性が無ければ最も近い祖先の form。照会（{@code form}）・送信・検証（API と {@code :valid}）・リセット・送信とリセットのボタン・
 * 欄の Enter・ラジオボタンの組の全てが、同じ答えを使う。
 */
class FormOwnerTest {

    /** {@code form} 属性の値（null は属性なし）と、持ち主になる form の id（null は無し）。 */
    private static final String[][] CASES = {{null, "f"}, {"g", "g"}, {"f", "f"}, {"", null}, {"missing", null}, {"notform", null}};

    private static final String FORMS = "<form id=f>%s</form><form id=g></form><div id=notform></div>";

    private static FormPage page(String field, String formAttribute) {
        return new FormPage(FORMS.formatted(field.replace("@", formAttribute == null ? "" : " form='" + formAttribute + "'")));
    }

    @TestFactory
    Stream<DynamicTest> everyQuestionHasTheSameAnswer() {
        return Stream.of(CASES).map(c -> DynamicTest.dynamicTest("form=" + c[0], () -> {
            String owner = c[1];
            try (FormPage p = page("<input id=x name=x value=v required@>", c[0])) {
                HTMLInputElement x = p.input("x");
                assertSame(owner == null ? null : p.form(owner), x.getForm(), "照会");
                for (String form : List.of("f", "g")) {
                    boolean owned = form.equals(owner);
                    assertEquals(owned ? "x=v" : "", p.submitted(form), form + " の送信");

                    x.setValue("");
                    p.frame();
                    assertEquals(!owned, p.form(form).checkValidity(), form + " の検証");
                    assertEquals(!owned, p.form(form).matches(":valid"), form + " の :valid");
                    assertEquals(owned, p.form(form).matches(":invalid"), form + " の :invalid");

                    x.setValue("changed");
                    p.form(form).reset();
                    assertEquals(owned ? "v" : "changed", x.getValue(), form + " のリセット");
                    x.setValue("v");
                }
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> buttonsAndEnterActOnTheOwner() {
        return Stream.of(CASES).map(c -> DynamicTest.dynamicTest("form=" + c[0], () -> {
            List<String> expected = c[1] == null ? List.of() : List.of(c[1]);
            try (FormPage p = page("<button id=s@>send</button><button id=r type=reset@>reset</button><input id=t@>", c[0])) {
                List<String> submits = p.record("submit"), resets = p.record("reset");
                p.click("s");
                assertEquals(expected, submits, "送信ボタン");
                p.click("r");
                assertEquals(expected, resets, "リセットボタン");
                submits.clear();
                p.id("t").focus();
                p.key("Enter");
                assertEquals(expected, submits, "欄の Enter");
            }
        }));
    }

    @Test
    void theAttributeIsReadEveryTime() {
        try (FormPage p = page("<input id=x name=x value=v>", null)) {
            HTMLInputElement x = p.input("x");
            for (String[] c : CASES) {
                if (c[0] == null) x.removeAttribute("form");
                else x.setAttribute("form", c[0]);
                assertSame(c[1] == null ? null : p.form(c[1]), x.getForm(), "form=" + c[0]);
            }
            x.setAttribute("form", "late");
            assertNull(x.getForm());
            p.id("g").setId("late");
            assertSame(p.form("late"), x.getForm(), "後から id が付いた form");
        }
    }

    /** 文書につながっていない欄の {@code form} 属性は読まず、祖先の form が持ち主になる。 */
    @Test
    void detachedControlsBelongToTheirAncestor() {
        try (FormPage p = new FormPage("<form id=f></form>")) {
            HTMLFormElement form = (HTMLFormElement) p.document.createElement("form");
            HTMLInputElement x = (HTMLInputElement) p.document.createElement("input");
            x.setAttribute("form", "f");
            assertNull(x.getForm());
            form.appendChild(x);
            assertSame(form, x.getForm());
            p.document.getBody().appendChild(form);
            assertSame(p.form("f"), x.getForm(), "つないだら属性を読む");
        }
    }

    /** 同じ id の要素が複数あれば、木の順で最初の要素だけを見る。それが form でなければ持ち主は無い。 */
    @Test
    void onlyTheFirstElementWithTheIdCounts() {
        try (FormPage p = new FormPage("<div id=d></div><form id=d></form><input id=x form=d>")) {
            assertNull(p.input("x").getForm());
        }
    }

    /** ラジオボタンの組は、名前と持ち主が同じもの（HTML §4.10.5.1.16）。 */
    @Test
    void radioGroupsAreDividedByTheOwner() {
        String radios = "<input id=%1$s1 type=radio name=r required checked><input id=%1$s2 type=radio name=r>";
        try (FormPage p = new FormPage("<form id=f>" + radios.formatted("f") + "</form><form id=g>" + radios.formatted("g")
                + "<input id=x type=radio name=r form=f></form>")) {
            p.click("f2");
            assertTrue(!p.input("f1").isChecked() && p.input("f2").isChecked());
            assertTrue(p.input("g1").isChecked(), "別の form の組は変わらない");
            p.click("x");
            assertTrue(p.input("x").isChecked() && !p.input("f2").isChecked(), "form 属性で f の組に入る");
            assertTrue(p.input("g1").isChecked(), "g の中にあっても g の組ではない");
            p.input("x").setChecked(false);
            assertTrue(p.input("f1").getValidity().isValueMissing(), "f の組に選んだものが無い");
            assertTrue(p.input("g1").getValidity().isValid());
            p.input("f1").setChecked(true);
            p.input("f2").setChecked(true);
            assertTrue(!p.input("f1").isChecked() && p.input("f2").isChecked() && p.input("g1").isChecked(), "checked の設定も組の 1 つだけを選ぶ");
        }
    }
}
