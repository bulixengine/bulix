package io.github.bulixengine.api.form;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 無効な部品（HTML §4.10.19.5・§4.16.3。BX-388）: 自分の {@code disabled} か、無効な祖先の {@code fieldset}（その最初の {@code legend} の中は除く）。
 * {@code :disabled}・{@code :enabled}・検証・フォーカス・クリック・キー・編集・送信・一覧・アクセスキーの全てが、同じ答えを使う。
 */
class DisabledControlsTest {

    /** a は最初の legend、b は 2 つ目の legend、c は中身、d は入れ子の最初の legend、e は入れ子の中身、z は外。 */
    private static final String NESTED = "<fieldset id=o disabled><legend>[a]</legend><legend>[b]</legend>[c]"
            + "<fieldset id=i><legend>[d]</legend>[e]</fieldset></fieldset>[z]";
    private static final List<String> ALL = List.of("a", "b", "c", "d", "e", "z");
    private static final List<String> USABLE = List.of("a", "z");

    private static FormPage page(String control) {
        String tag = control.split(" ")[0];
        return nested("<" + control + " id=$1>" + (tag.equals("input") ? "" : "</" + tag + ">"));
    }

    /** {@link #NESTED} の 6 か所に、部品 {@code control}（{@code $1} が id）を置いた頁。 */
    private static FormPage nested(String control) {
        return new FormPage("<form id=f>" + NESTED.replaceAll("\\[(\\w)]", control) + "</form>");
    }

    /** {@code ids} のうち、セレクタに一致するもの。 */
    private static List<String> matching(FormPage p, List<String> ids, String selector) {
        return ids.stream().filter(id -> p.id(id).matches(selector)).toList();
    }

    private static List<String> others(List<String> all, List<String> some) {
        return all.stream().filter(x -> !some.contains(x)).toList();
    }

    @Test
    void selectorsAndValidationAgree() {
        for (String control : List.of("input", "input type=checkbox", "button", "select", "textarea")) {
            try (FormPage p = page(control + " name=n required")) {
                assertEquals(USABLE, matching(p, ALL, ":enabled"), control);
                assertEquals(others(ALL, USABLE), matching(p, ALL, ":disabled"), control);
                assertEquals(List.of("o", "i"), matching(p, List.of("o", "i"), ":disabled"), "入れ子の fieldset も無効");
                List<String> validated = p.record("invalid");
                p.form("f").checkValidity();
                assertEquals(control.equals("button") ? List.of() : USABLE, validated, control + " の検証");
            }
        }
    }

    /** {@code disabled} の IDL は、自分の属性だけを映す。 */
    @Test
    void theIdlAttributeReflectsOnlyItsOwnAttribute() {
        try (FormPage p = page("input")) {
            assertFalse(p.input("c").isDisabled());
            p.input("c").setDisabled(true);
            assertTrue(p.input("c").isDisabled());
        }
    }

    @Test
    void onlyADirectLegendChildIsExempt() {
        try (FormPage p = new FormPage("<fieldset disabled><div><legend><input id=x></legend></div><legend><p><input id=y></p></legend></fieldset>")) {
            assertEquals(List.of("x"), matching(p, List.of("x", "y"), ":disabled"));
        }
    }

    @Test
    void focusSkipsDisabledControls() {
        try (FormPage p = page("input")) {
            List<String> focused = new ArrayList<>();
            for (String id : ALL) {
                p.id(id).focus();
                if (p.focused().equals(id)) focused.add(id);
                p.id(id).blur();
            }
            assertEquals(USABLE, focused, "focus()");
            List<String> tabbed = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                p.key("Tab");
                tabbed.add(p.focused());
            }
            assertEquals(List.of("a", "z", "a"), tabbed, "Tab");
            for (String id : ALL) {
                ((HTMLElement) p.document.getActiveElement()).blur();
                p.click(id);
                assertEquals(USABLE.contains(id) ? id : "", p.focused(), "クリック " + id);
            }
        }
    }

    @Test
    void autofocusSkipsDisabledControls() {
        try (FormPage p = new FormPage("<fieldset disabled><input id=x autofocus></fieldset><input id=y autofocus>")) {
            assertEquals("y", p.focused());
        }
    }

    @Test
    void typingDoesNotReachADisabledField() {
        for (String control : List.of("input", "textarea")) {
            try (FormPage p = page(control)) {
                p.id("o").removeAttribute("disabled");
                for (String id : ALL) {
                    p.id("o").removeAttribute("disabled");
                    p.id(id).focus();
                    p.id("o").setAttribute("disabled", ""); // フォーカスした後に無効になる
                    p.type("x");
                    assertEquals(USABLE.contains(id) ? "x" : "", p.id(id).getAttribute("value") == null ? "" : p.id(id).getAttribute("value"), control + " " + id);
                }
                assertEquals(USABLE, matching(p, ALL, ":read-write"), control);
            }
        }
    }

    /** 利用者の操作の {@code click} は無効な部品に届かず、押す動作も起きない。中の要素の上でも同じ。 */
    @Test
    void clicksDoNotReachADisabledControl() {
        try (FormPage p = page("input type=checkbox")) {
            List<String> clicks = p.record("click"), changes = p.record("change");
            for (String id : ALL) p.click(id);
            for (String id : ALL) p.id(id).click();
            assertEquals(List.of("a", "z", "a", "z"), clicks);
            assertEquals(List.of("a", "z", "a", "z"), changes);
        }
        try (FormPage p = new FormPage("<form id=f><button id=b disabled><b id=in style='display:block;width:40px;height:20px'>x</b></button></form><div id=d disabled>text</div>")) {
            List<String> clicks = p.record("click"), submits = p.record("submit");
            p.click("in");
            assertEquals(List.of(), clicks, "無効なボタンの中の要素");
            p.click("d");
            assertEquals(List.of("d"), clicks, "div の disabled 属性に意味は無い");
            assertEquals(List.of(), submits);
        }
    }

    /** 部品は何もしなくても、外側を押したことに変わりはない（HTML §6.12 の light dismiss）。 */
    @Test
    void pressingADisabledControlStillDismissesAPopover() {
        try (FormPage p = new FormPage("<button id=b disabled>x</button><div id=pop popover style='top:100px'>pop</div>")) {
            p.id("pop").showPopover();
            p.frame();
            p.click("b");
            assertFalse(p.id("pop").matches(":popover-open"));
        }
    }

    @Test
    void aLabelDoesNotPressADisabledControl() {
        try (FormPage p = new FormPage("<label id=l for=c>label</label><fieldset disabled><input id=c type=checkbox></fieldset>")) {
            p.click("l");
            assertFalse(p.input("c").isChecked());
        }
    }

    @Test
    void keysDoNotPressADisabledControl() {
        try (FormPage p = page("input type=checkbox")) {
            for (String id : ALL) {
                p.id("o").removeAttribute("disabled");
                p.id(id).focus();
                p.id("o").setAttribute("disabled", "");
                p.key(" ");
                assertEquals(USABLE.contains(id), p.input(id).isChecked(), id);
            }
        }
    }

    @Test
    void accessKeysSkipDisabledControls() {
        try (FormPage p = new FormPage("<fieldset disabled><input id=x type=checkbox accesskey=k></fieldset><input id=y type=checkbox accesskey=k>")) {
            p.view.input().dispatch(HostInput.keyDown("k", "KeyK", KeyMods.ALT));
            p.frame();
            assertFalse(p.input("x").isChecked());
            assertTrue(p.input("y").isChecked());
        }
    }

    @Test
    void aDisabledRangeIsNotDragged() {
        try (FormPage p = page("input type=range min=0 max=100 value=0 style='width:100px'")) {
            for (String id : ALL) {
                p.press(id, 60);
                p.release();
                assertEquals(!USABLE.contains(id), p.input(id).getValue().equals("0"), id);
            }
        }
    }

    @Test
    void aDisabledSelectDoesNotChange() {
        String select = "select style='display:block;width:80px;height:20px'";
        try (FormPage p = nested("<" + select + " id=$1><option>A<option>B</select>")) {
            for (String id : ALL) {
                p.click(id);
                p.key("ArrowDown");
                p.key("Enter");
                assertEquals(USABLE.contains(id) ? "B" : "A", p.select(id).getValue(), id);
            }
        }
    }

    @Test
    void disabledControlsAreNotSubmitted() {
        try (FormPage p = nested("<input id=$1 name=$1 value=1>")) {
            assertEquals("a=1 z=1", p.submitted("f"));
            p.id("o").removeAttribute("disabled");
            assertEquals("a=1 b=1 c=1 d=1 e=1 z=1", p.submitted("f"));
            p.id("i").setAttribute("disabled", "");
            assertEquals("a=1 b=1 c=1 d=1 z=1", p.submitted("f"));
        }
    }

    /** 属性の付け外し・欄の移動・legend の出入りの後も、今の木から答える。 */
    @Test
    void theAnswerFollowsTheTree() {
        try (FormPage p = page("input")) {
            p.id("z").after(p.id("c"));
            assertEquals(List.of("a", "c", "z"), matching(p, ALL, ":enabled"), "外へ移した欄");
            p.id("o").appendChild(p.id("z"));
            assertEquals(List.of("a", "c"), matching(p, ALL, ":enabled"), "中へ移した欄");
            p.id("a").getParentElement().remove();
            assertEquals(List.of("b", "c"), matching(p, List.of("b", "c", "d", "e", "z"), ":enabled"), "2 つ目の legend が最初になる");
            p.id("o").removeAttribute("disabled");
            assertEquals(List.of(), matching(p, List.of("b", "c", "d", "e", "z"), ":disabled"));
        }
    }

    /** {@code option}・{@code optgroup}（HTML §4.10.10・§4.16.3）: 自分か直近の {@code optgroup} が無効、または無効な {@code select} の中。 */
    @Test
    void optionsFollowTheirGroupAndSelect() {
        try (FormPage p = new FormPage("<select id=s><optgroup id=g disabled><option id=x>x</optgroup><optgroup id=h><option id=y>y</optgroup><option id=v disabled>v<option id=w>w</select>")) {
            List<String> all = List.of("g", "x", "h", "y", "v", "w");
            assertEquals(List.of("g", "x", "v"), matching(p, all, ":disabled"));
            assertEquals(List.of("h", "y", "w"), matching(p, all, ":enabled"));
            p.select("s").setDisabled(true);
            assertEquals(all, matching(p, all, ":disabled"));
        }
    }

    /** 無効にできない要素の {@code disabled} 属性は何も変えない。 */
    @Test
    void otherElementsCannotBeDisabled() {
        try (FormPage p = new FormPage("<div id=d disabled tabindex=0>d</div><a id=l disabled href='#x'>l</a><output id=o disabled></output>")) {
            assertEquals(List.of(), matching(p, List.of("d", "l", "o"), ":disabled"));
            assertEquals(List.of(), matching(p, List.of("d", "l", "o"), ":enabled"));
            p.id("d").focus();
            assertEquals("d", p.focused());
            p.key("Tab");
            assertEquals("l", p.focused());
        }
    }
}
