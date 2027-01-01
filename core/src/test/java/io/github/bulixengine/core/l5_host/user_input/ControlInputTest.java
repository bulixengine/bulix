package io.github.bulixengine.core.l5_host.user_input;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.InputResult;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** つまみ・ラジオボタン・数の欄の操作のうち、Chrome の表（{@code ControlKeysChromeParityTest}）に無い組み合わせ（BX-402）。 */
class ControlInputTest {
    private static final String STYLE = "<!DOCTYPE html><style>body{margin:0}input{margin:0}input[type=range]{display:block;width:216px;height:20px}</style>";

    private static View view(String html) {
        View v = BulixEngine.html(STYLE + html).size(400, 300).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static HTMLInputElement input(View v, String id) {
        return (HTMLInputElement) v.window().getDocument().getElementById(id);
    }

    private static InputResult key(View v, String name) {
        return v.input().dispatch(HostInput.key(true, name, name, 0, false)).toCompletableFuture().join();
    }

    private static String focused(View v) {
        Element e = v.window().getDocument().getActiveElement();
        return e == null ? "" : e.getId();
    }

    private static List<String> log(View v) {
        List<String> seen = new ArrayList<>();
        for (String type : new String[]{"input", "change"}) v.window().getDocument().addEventListener(type, e -> seen.add(type), true);
        return seen;
    }

    private static void mouse(View v, double x, Boolean down) {
        v.input().dispatch(HostInput.pointerMove(x, 10));
        if (down != null) v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, down));
    }

    /** 頁が {@code keydown} を取り消したキーは、値を動かさない。使ったキーは、ホストのゲームへ渡さない。 */
    @Test
    void aPreventedKeyLeavesTheValueAndAUsedKeyIsConsumed() {
        try (View v = view("<input id=t type=range value=50><input id=n type=number value=5>")) {
            input(v, "t").focus();
            assertTrue(key(v, "ArrowRight").consumed());
            assertEquals("51", input(v, "t").getValue());
            v.window().getDocument().addEventListener("keydown", e -> e.preventDefault());
            key(v, "ArrowRight");
            assertEquals("51", input(v, "t").getValue());
            input(v, "n").focus();
            key(v, "ArrowUp");
            assertEquals("5", input(v, "n").getValue());
        }
    }

    /** つまみの絵を決める値（属性・書く向き・色・大きさ）を 1 つずつ変えて描き直した絵が、変えた後の頁を最初から描いた絵と同じ（鍵の見直し。計画書 §2.3）。 */
    @Test
    void everyChangeOfASliderIsRepainted() {
        String[][] changes = {{"t", "value", "80"}, {"t", "min", "20"}, {"t", "max", "60"}, {"t", "step", "40"}, {"t", "dir", "rtl"}, {"p", "dir", "rtl"},
                {"t", "style", "writing-mode:vertical-lr"}, {"p", "style", "writing-mode:vertical-rl"}, {"p", "style", "writing-mode:sideways-lr"},
                {"t", "style", "direction:rtl"}, {"t", "style", "accent-color:#fc0"}, {"t", "style", "appearance:none"}, {"t", "style", "width:12px"},
                {"t", "style", "inline-size:80px"}, {"t", "disabled", ""}};
        for (String base : new String[]{"", " dir=rtl", " style='writing-mode:vertical-lr'", " style='writing-mode:sideways-lr'"}) {
            for (String[] c : changes) {
                String what = base + " → " + String.join(" ", c);
                try (View v = view("<div id=p" + base + "><input id=t type=range min=0 value=30></div>")) {
                    v.frame(0, true);
                    int[] before = v.pixels().clone();
                    Element target = v.window().getDocument().getElementById(c[0]);
                    target.setAttribute(c[1], c[2]);
                    v.frame(16, false);
                    int[] changed = v.pixels().clone();
                    try (View fresh = view(v.window().getDocument().getBody().getInnerHTML())) {
                        fresh.frame(0, true);
                        assertArrayEquals(fresh.pixels(), changed, what);
                    }
                    if (base.isEmpty() && !c[1].equals("disabled")) assertFalse(Arrays.equals(before, changed), what + ": 絵が変わらない（試験が見張れていない）");
                }
            }
        }
    }

    /** ほかの部品の矢印は、これまでどおり近くの部品へ移る。つまみからは {@code Tab} で出る。 */
    @Test
    void arrowsStillMoveBetweenOtherControls() {
        try (View v = view("<button id=a>a</button><button id=b>b</button><input id=t type=range value=50>")) {
            ((HTMLElement) v.window().getDocument().getElementById("a")).focus();
            key(v, "ArrowRight");
            assertEquals("b", focused(v));
            key(v, "ArrowDown");
            assertEquals("t", focused(v), "矢印でつまみへ入る");
            key(v, "ArrowUp");
            assertEquals("t", focused(v), "つまみの上では値が動く");
            assertEquals("51", input(v, "t").getValue());
            v.input().dispatch(HostInput.key(true, "Tab", "Tab", KeyMods.SHIFT, false));
            assertEquals("b", focused(v));
        }
    }

    /** 隠れた祖先・閉じた {@code details} の中のボタンは飛ばす。 */
    @Test
    void arrowsSkipRadiosInsideHiddenAncestors() {
        try (View v = view("<input id=a type=radio name=g checked><div style='display:none'><p><input id=b type=radio name=g></p></div>"
                + "<details><summary>s</summary><input id=c type=radio name=g></details><div hidden><input id=d type=radio name=g></div>"
                + "<div style='visibility:hidden'><input id=e type=radio name=g></div><input id=f type=radio name=g>")) {
            input(v, "a").focus();
            key(v, "ArrowDown");
            assertEquals("f", focused(v));
            assertTrue(input(v, "f").isChecked());
            key(v, "ArrowDown");
            assertEquals("a", focused(v));
        }
    }

    /** 数の欄の 1 刻みの後、キャレットは値の終わりにあり、続けて打てる。取り消しは、頁が値を替えたときと同じく、前の編集まで戻らない。 */
    @Test
    void typingContinuesAfterAStep() {
        try (View v = view("<input id=n type=number value=9>")) {
            input(v, "n").focus();
            key(v, "ArrowUp");
            assertEquals("10", input(v, "n").getValue());
            v.input().dispatch(HostInput.text("5"));
            assertEquals("105", input(v, "n").getValue());
            key(v, "ArrowDown");
            assertEquals("104", input(v, "n").getValue());
            v.input().dispatch(HostInput.key(true, "z", "KeyZ", KeyMods.CONTROL, false));
            assertEquals("104", input(v, "n").getValue());
        }
    }

    /** 文書から外れた・無効になったつまみのドラッグは続かず、{@code change} も届かない。 */
    @Test
    void draggingEndsWithTheSlider() {
        try (View v = view("<input id=t type=range value=0>")) {
            List<String> seen = log(v);
            HTMLInputElement t = input(v, "t");
            mouse(v, 108, true);
            assertEquals("50", t.getValue());
            t.remove();
            mouse(v, 208, null);
            mouse(v, 208, false);
            assertEquals("50", t.getValue());
            assertEquals(List.of("input"), seen);
        }
        try (View v = view("<input id=t type=range value=0>")) {
            mouse(v, 108, true);
            input(v, "t").setDisabled(true);
            mouse(v, 208, null);
            assertEquals("50", input(v, "t").getValue());
        }
    }

    /** ドラッグの途中で、頁がつまみをほかの種類の欄に変えても、放したときに値を読みに行かない。 */
    @Test
    void aSliderMayBecomeAnotherControlDuringADrag() {
        try (View v = view("<input id=t type=range value=0>")) {
            List<String> seen = log(v);
            mouse(v, 108, true);
            input(v, "t").setType("text");
            mouse(v, 108, false);
            assertEquals(List.of("input"), seen);
        }
        try (View v = view("<input id=t type=range value=0>")) { // 押した知らせの中で変える
            input(v, "t").addEventListener("mousedown", e -> input(v, "t").setType("text"));
            mouse(v, 108, true);
            mouse(v, 208, false);
            assertEquals("0", input(v, "t").getValue());
        }
    }

    /** ポインターの捕捉で、離さずに終わったドラッグは、次にスクロールバーを放したときに続きと取り違えない。 */
    @Test
    void anAbandonedDragLeavesNothingBehind() {
        try (View v = view("<input id=t type=range value=0><div id=s style='position:absolute;left:300px;top:0;width:80px;height:100px;overflow:scroll'>"
                + "<div style='height:900px'></div></div>")) {
            List<String> seen = log(v);
            mouse(v, 108, true);
            input(v, "t").requestPointerLock();
            mouse(v, 108, false);
            v.window().getDocument().exitPointerLock();
            v.frame(16, true);
            v.input().dispatch(HostInput.pointerMove(376, 6)); // スクロールバーのつまみ
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            v.input().dispatch(HostInput.pointerMove(376, 40));
            v.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            assertTrue(v.window().getDocument().getElementById("s").getScrollTop() > 250, "スクロールバーをつかめていない（溝を押すと 1 頁分だけ動く）");
            assertEquals(List.of("input"), seen);
        }
    }

    /** 40 ms より短い間に続けて動かした分の {@code input} は、放したときに届く。 */
    @Test
    void theLastValueOfAFastDragIsTold() {
        try (View v = view("<input id=t type=range value=0>")) {
            List<String> values = new ArrayList<>();
            v.window().getDocument().addEventListener("input", e -> values.add(((HTMLInputElement) e.getTarget()).getValue()));
            mouse(v, 58, true);
            mouse(v, 108, null);
            mouse(v, 158, null);
            assertEquals(List.of("25"), values);
            mouse(v, 158, false);
            assertEquals(List.of("25", "75"), values);
        }
    }

    /** 受け手が値を直したら、それが残る。放したときの {@code change} は、押したときの値と比べる。 */
    @Test
    void aHandlerMayCorrectTheValue() {
        try (View v = view("<input id=t type=range value=20>")) {
            List<String> seen = log(v);
            Document d = v.window().getDocument();
            d.addEventListener("input", e -> input(v, "t").setValue("20"));
            mouse(v, 108, true);
            assertEquals("20", input(v, "t").getValue());
            mouse(v, 108, false);
            assertEquals("20", input(v, "t").getValue());
            assertEquals(List.of("input", "input"), seen, "放す前の動きでもう 1 度直された。値は押したときと同じなので change は無い");
        }
    }

    /** 送信・検証・リセットも、同じ値を見る。 */
    @Test
    void formsSeeTheSameValue() {
        try (View v = view("<form id=f><input id=t name=t type=range max=10 step=3 value=4><input id=u name=u type=range required></form>")) {
            HTMLFormElement form = (HTMLFormElement) v.window().getDocument().getElementById("f");
            assertEquals("4", input(v, "t").getValue(), "min が無ければ、刻みは value から数える（1・4・7・10）");
            assertTrue(form.checkValidity(), "つまみには、いつも値がある");
            input(v, "t").focus();
            key(v, "End");
            assertEquals("10", input(v, "t").getValue());
            key(v, "ArrowLeft");
            assertEquals("7", input(v, "t").getValue(), "値を替えても、刻みの始まりは元の value のまま");
            form.reset();
            assertEquals("4", input(v, "t").getValue());
            assertEquals("50", input(v, "u").getValue());
        }
    }

    /** 桁の多い数・大きな指数でも、すぐに終わる。 */
    @Test
    void hugeNumbersStayCheap() {
        String digits = "9".repeat(5000);
        try (View v = view("<input id=t type=range min=-1e308 max=1e308 step=1e-300 value=1e-999999999><input id=n type=number value=0." + digits + " step=0.5>")) {
            assertEquals("0", input(v, "t").getValue());
            assertFalse(input(v, "n").getValidity().isBadInput());
            input(v, "n").focus();
            key(v, "ArrowUp");
            assertEquals("1.5", input(v, "n").getValue(), "長い数は倍精度の数（1）として扱う");
        }
    }
}
