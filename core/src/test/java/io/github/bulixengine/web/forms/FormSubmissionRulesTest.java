package io.github.bulixengine.web.forms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.HTMLSelectElement;
import io.github.bulixengine.web.SubmitEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 送信とリセット（HTML §4.10.21.4・§4.10.22。BX-388）: 種類ごとの送る値、{@code select} の選んだ値と戻り先、{@code requestSubmit} の断り方、
 * 送信ボタンと欄の Enter の送信。期待する値は仕様の文から決めた。
 */
class FormSubmissionRulesTest {

    /** {@code select} の中身と、送られる値・{@code value}・（{@code required} のとき）満たすか。 */
    private static final String[][] SELECTS = {
            {"<select name=s><option value=A>1<option value=B>2</select>", "s=A", "A", "ok"},
            {"<select name=s><option value=A>1<option value=B selected>2</select>", "s=B", "B", "ok"},
            {"<select name=s><option value=A selected>1<option value=B selected>2</select>", "s=B", "B", "ok"},
            {"<select name=s><option value=A disabled>1<option value=B>2</select>", "s=B", "B", "ok"},
            {"<select name=s><optgroup disabled><option value=A>1</optgroup><option value=B>2</select>", "s=B", "B", "ok"},
            {"<select name=s><option value=A disabled>1</select>", "", "", "missing"},
            {"<select name=s><option value=A selected disabled>1<option value=B>2</select>", "", "A", "ok"},
            {"<select name=s><option>  two \n words  </select>", "s=two words", "two words", "ok"},
            {"<select name=s></select>", "", "", "missing"},
            {"<select name=s size=3><option value=A>1<option value=B>2</select>", "", "", "missing"},
            {"<select name=s multiple><option value=A>1<option value=B>2</select>", "", "", "missing"},
            {"<select name=s multiple><option value=A selected>1<option value=B>2<option value=C selected>3</select>", "s=A s=C", "A", "ok"},
            {"<select name=s multiple><option value=A selected disabled>1<option value=C selected>3</select>", "s=C", "A", "ok"},
            {"<select name=s disabled><option value=A>1</select>", "", "A", "barred"},
            {"<select><option value=A>1</select>", "", "A", "ok"},
            {"<select name=s><option value=''>choose<option value=B>2</select>", "s=", "", "missing"},
            {"<select name=s><option value=''>choose<option value=B selected>2</select>", "s=B", "B", "ok"},
            // 最初の選択肢でない空の値は、見出しの選択肢ではない（HTML §4.10.7 placeholder label option）
            {"<select name=s><option value=A>1<option value='' selected>none</select>", "s=", "", "ok"},
    };

    @TestFactory
    Stream<DynamicTest> selectsSendTheirSelectedOptions() {
        return Stream.of(SELECTS).map(c -> DynamicTest.dynamicTest(c[0].replace("\n", " "), () -> {
            try (FormPage p = new FormPage("<form id=f>" + c[0].replaceFirst("<select", "<select id=s") + "</form>")) {
                assertEquals(c[1], p.submitted("f"), "送信");
                HTMLSelectElement s = p.select("s");
                assertEquals(c[2], s.getValue(), "value");
                s.setAttribute("required", "");
                assertEquals(c[3], !s.isWillValidate() ? "barred" : s.getValidity().isValueMissing() ? "missing" : "ok", "required");
                assertEquals(!c[3].equals("missing"), p.form("f").checkValidity(), "form の検証");
            }
        }));
    }

    @Test
    void theChosenOptionIsSentAndResetReturnsToTheMarkup() {
        String options = "<option value=A>1<option value=B%s>2<option value=C>3";
        for (String[] c : new String[][] {{"", "A"}, {" selected", "B"}}) {
            try (FormPage p = new FormPage("<form id=f><select id=s name=s>" + options.formatted(c[0]) + "</select></form>")) {
                assertEquals("s=" + c[1], p.submitted("f"));
                p.select("s").setValue("C");
                assertEquals("s=C", p.submitted("f"), "setValue");
                p.form("f").reset();
                assertEquals(c[1] + " s=" + c[1], p.select("s").getValue() + " " + p.submitted("f"), "reset");
                p.id("s").focus();
                p.key("Enter");
                p.key("ArrowDown");
                p.key("Enter");
                String next = c[1].equals("A") ? "B" : "C";
                assertEquals("s=" + next, p.submitted("f"), "一覧から選んだ");
                p.form("f").reset();
                assertEquals("s=" + c[1], p.submitted("f"), "reset");
            }
        }
        try (FormPage p = new FormPage("<form id=f><select id=s name=s multiple><option value=A selected>1<option value=B>2<option value=C selected>3</select></form>")) {
            p.select("s").setValue("B");
            assertEquals("s=B", p.submitted("f"), "value の設定は 1 つだけを選ぶ");
            p.form("f").reset();
            assertEquals("s=A s=C", p.submitted("f"), "複数の選択も戻る");
        }
    }

    /** 開いた一覧の、今の選択肢も {@code selected} 属性から決まる。空の値も選べて {@code change} が届く。 */
    @Test
    void theListOpensAtTheSelectedOption() {
        try (FormPage p = new FormPage("<form id=f><select id=s name=s><option value=''>none<option value=B selected>2<option value=C>3</select></form>")) {
            List<String> changes = p.record("change");
            p.id("s").focus();
            p.key("Enter");
            p.key("Enter");
            assertEquals("B " + List.of(), p.select("s").getValue() + " " + changes, "今の選択肢を選び直しても変わらない");
            p.key("Enter");
            p.key("ArrowUp");
            p.key("Enter");
            assertEquals(" " + List.of("s"), p.select("s").getValue() + " " + changes);
        }
    }

    @Test
    void eachKindOfControlSendsWhatTheStandardSays() {
        try (FormPage p = new FormPage("<form id=f><input name=text value=t><input name=empty><input value=noname><input name=hidden type=hidden value=h>"
                + "<input name=c1 type=checkbox checked><input name=c2 type=checkbox value=v checked><input name=c3 type=checkbox>"
                + "<input name=r type=radio value=1><input name=r type=radio value=2 checked><textarea name=area>body</textarea>"
                + "<input name=unknown type=nosuch value=u><datalist><input name=list value=x></datalist>"
                + "<input name=reset type=reset value=x><input name=plain type=button value=x><button name=rb type=reset value=x>x</button>"
                + "<input id=is name=is type=submit value=go><input id=im name=im type=image><button id=b name=b value=pressed>x</button></form>")) {
            String common = "text=t empty= hidden=h c1=on c2=v r=2 area=body unknown=u";
            assertEquals(common, p.submitted("f"));
            assertEquals(common + " is=go", p.submitted("f", "is"));
            assertEquals(common + " b=pressed", p.submitted("f", "b"));
            assertEquals(common + " im.x=0 im.y=0", p.submitted("f", "im"));
        }
    }

    /** 断るのは何も始める前（検証も {@code submit} も起きない）。 */
    @Test
    void requestSubmitRefusesWhatIsNotItsSubmitButton() {
        try (FormPage p = new FormPage("<form id=f><input id=text required><select id=sel></select><button id=plain type=button>x</button><button id=rs type=reset>x</button>"
                + "<input id=ib type=button><textarea id=ta></textarea><div id=div></div></form>"
                + "<form id=g><button id=other>x</button><button id=otherplain type=button>x</button></form><button id=loose>x</button>")) {
            List<String> events = p.record("invalid");
            p.form("f").addEventListener("submit", e -> events.add("submit"));
            for (String id : List.of("text", "sel", "plain", "rs", "ib", "ta", "div", "otherplain")) assertEquals("NotSupportedError", refused(p, id), id);
            for (String id : List.of("other", "loose")) assertEquals("NotFoundError", refused(p, id), id);
            assertEquals(List.of(), events);
        }
    }

    private static String refused(FormPage p, String id) {
        return assertThrows(DOMException.class, () -> p.form("f").requestSubmit(p.id(id)), id).getName();
    }

    /** 送信ボタンのクリック（中の要素の上でも）は、そのボタンで送る。 */
    @Test
    void aSubmitButtonSubmitsOnce() {
        try (FormPage p = new FormPage("<form id=f><button id=b><b id=in style='display:block;width:40px;height:20px'>x</b></button><input id=i type=submit><input id=m type=image style='width:20px;height:20px'></form>")) {
            List<String> submitters = new ArrayList<>();
            p.form("f").addEventListener("submit", e -> submitters.add(((SubmitEvent) e).getSubmitter().getId()));
            p.click("in");
            p.click("i");
            p.click("m");
            p.id("b").click();
            assertEquals(List.of("b", "i", "m", "b"), submitters);
        }
    }

    /** {@code onsubmit}・{@code onreset} の動作は、イベントが 1 度だけホストへ運ぶ。満たさない form と、止めた送信では運ばない。 */
    @Test
    void theInlineActionsAreDeliveredOnce() {
        try (FormPage p = new FormPage("<form id=f onsubmit=save onreset=undo><input id=t required><button id=b>x</button><button id=r type=reset>x</button></form>")) {
            List<String> actions = new ArrayList<>();
            p.view.onNavigate(actions::add);
            p.click("b");
            assertEquals(List.of(), actions, "満たさない form");
            p.input("t").setValue("v");
            p.click("b");
            assertEquals(List.of("save"), actions);
            p.id("t").focus();
            p.key("Enter");
            assertEquals(List.of("save", "save"), actions, "Enter は送信ボタンを押す");
            p.click("r");
            assertEquals(List.of("save", "save", "undo"), actions);
            p.input("t").setValue("v");
            p.form("f").addEventListener("submit", Event::preventDefault);
            p.click("b");
            assertEquals(List.of("save", "save", "undo"), actions, "止めた送信");
        }
    }

    /** 欄の Enter（HTML §4.10.21.2）: 最初の送信ボタンを押す。それが無効なら送らない。送信ボタンが無ければ、文字の欄が 1 つのときだけ送る。 */
    @Test
    void enterPressesTheDefaultButton() {
        String[][] cases = {
                {"<input id=t>", "-"},
                {"<input id=t><input>", ""},
                {"<input id=t><input type=checkbox><input type=hidden>", "-"},
                {"<input id=t><button type=button>x</button><button id=b>x</button><button id=c>x</button>", "b"},
                {"<input id=t><input><button id=b>x</button>", "b"},
                {"<input id=t><button disabled>x</button><button id=c>x</button>", ""},
                {"<input id=t><fieldset disabled><button>x</button></fieldset>", ""},
                {"<input id=t type=number>", "-"},
        };
        for (String[] c : cases) {
            try (FormPage p = new FormPage("<form id=f>" + c[0] + "</form>")) {
                List<String> submitters = new ArrayList<>();
                p.form("f").addEventListener("submit", e -> submitters.add(((SubmitEvent) e).getSubmitter() == null ? "-" : ((SubmitEvent) e).getSubmitter().getId()));
                p.id("t").focus();
                p.key("Enter");
                assertEquals(c[1].isEmpty() ? List.of() : List.of(c[1]), submitters, c[0]);
            }
        }
    }

    /** {@code required} は、空になり得る種類にだけ当てはまる（つまみ・色・ボタンは、いつも値を持つか検証に加わらない。HTML §4.10.5.1）。 */
    @Test
    void requiredAppliesOnlyWhereAValueCanBeMissing() {
        for (String type : List.of("text", "number", "date", "checkbox", "radio", "file", "range", "color", "hidden", "submit", "image", "reset", "button")) {
            boolean applies = !List.of("range", "color", "hidden", "submit", "image", "reset", "button").contains(type);
            try (FormPage p = new FormPage("<form id=f><input id=x type=" + type + " required></form>")) {
                assertEquals(!applies, p.form("f").checkValidity(), type);
                assertEquals(applies, p.id("x").matches(":required"), type);
            }
        }
    }

    /** 満たさない部品が複数あれば、全てへ {@code invalid} を送り、最初の部品へフォーカスする。 */
    @Test
    void theFirstInvalidControlIsReported() {
        for (boolean submit : new boolean[] {false, true}) {
            try (FormPage p = new FormPage("<form id=f><input id=a><input id=b required><input id=c required></form>")) {
                List<String> invalid = p.record("invalid"), submits = p.record("submit");
                if (submit) p.form("f").requestSubmit();
                else p.form("f").reportValidity();
                assertEquals(List.of("b", "c"), invalid);
                assertEquals("b", p.focused());
                assertEquals(List.of(), submits);
            }
        }
    }
}
