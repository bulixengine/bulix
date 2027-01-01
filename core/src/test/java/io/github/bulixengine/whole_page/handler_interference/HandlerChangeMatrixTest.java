package io.github.bulixengine.whole_page.handler_interference;

import static io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.drag;

import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Act;
import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Op;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.event.Event;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 利用者のポインタとキーの操作（文字の編集のほか。{@link EditingChangeMatrixTest}）の途中で頁のコードが頁を変える、全ての組み合わせ（BX-390。{@link HandlerMatrix}）。 */
class HandlerChangeMatrixTest {
    private static final List<Op> OPS = new ArrayList<>();

    private static void op(String name, String html, Act before, Act act) { OPS.add(new Op(name, html, before, act, false)); }

    private static void clicks(String name, String html) { op(name + "を押す", html, (p, e) -> { }, (p, e) -> p.click(e)); }

    private static void keys(String name, String html, String key, int mods) { op(name + "で " + (mods == 0 ? "" : mods + "+") + key, html, (p, e) -> p.click(e), (p, e) -> p.key(key, mods)); }

    static {
        clicks("送信ボタン", "<button id=e>go</button><input id=n name=n value=DRAFT>");
        clicks("リセットボタン", "<button id=e type=reset>go</button>");
        clicks("ただのボタン", "<button id=e type=button>go</button>");
        clicks("チェックボックス", "<input id=e type=checkbox>");
        clicks("ラジオボタン", "<input id=e type=radio name=r><input id=r2 type=radio name=r checked>");
        clicks("ラベル", "<label id=e>label <input id=c type=checkbox></label>");
        clicks("欄のラベル", "<label id=e for=c>label</label><input id=c value=DRAFT>");
        clicks("リンク", "<a id=e href='#ok'>link</a>");
        clicks("summary", "<details id=dt><summary id=e>s</summary>body</details>");
        clicks("popover のボタン", "<button id=e type=button popovertarget=pop>go</button><div id=pop popover>pop</div>");
        clicks("欄", HandlerMatrix.FIELD);
        clicks("textarea", HandlerMatrix.AREA);
        clicks("編集の根", HandlerMatrix.HOST);
        clicks("引ける要素", "<div id=e draggable=true>drag</div>");
        clicks("select", "<select id=e><option>A<option>B</select>");
        op("select の一覧から選ぶ", "<select id=e><option>A<option>B</select>", (p, e) -> p.click(e), (p, e) -> { p.key("ArrowDown", 0); p.key("Enter", 0); });
        op("つまみを引く", "<input id=e type=range min=0 max=100 value=0>", (p, e) -> { }, (p, e) -> {
            p.move(e, 5);
            p.button(MouseButton.LEFT, true);
            p.t += 100;
            p.frames();
            p.move(e, 60);
            p.button(MouseButton.LEFT, false);
        });
        op("続けて 2 回押す", "<button id=e type=button>go</button>", (p, e) -> { }, (p, e) -> { p.click(e); p.click(e); });
        op("右を押す", "<div id=e>x</div>", (p, e) -> { }, (p, e) -> { p.move(e, 5); p.button(MouseButton.RIGHT, true); p.button(MouseButton.RIGHT, false); });
        op("中を押す", "<div id=e>x</div>", (p, e) -> { }, (p, e) -> { p.move(e, 5); p.button(MouseButton.MIDDLE, true); p.button(MouseButton.MIDDLE, false); });
        op("乗せて出る", "<div id=e><b id=in>x</b></div>", (p, e) -> { }, (p, e) -> { p.move(e, 3); p.move(e, 5); p.send(HostInput.pointerLeave()); });
        op("ホイール", "<div id=e style='height:20px;overflow:auto'><p>1<p>2<p>3<p>4</div>", (p, e) -> { }, (p, e) -> {
            p.move(e, 5);
            p.send(HostInput.wheel(0, -2));
            for (int i = 0; i < 4; i++) p.frames();
        });
        keys("チェックボックス", "<input id=e type=checkbox>", " ", 0);
        keys("送信ボタン", "<button id=e>go</button>", "Enter", 0);
        keys("リンク", "<a id=e href='#ok'>link</a>", "Enter", 0);
        op("dialog で Esc", "<dialog id=e>d <button id=in type=button>in</button></dialog>", (p, e) -> { ((io.github.bulixengine.api.html.HTMLDialogElement) e).showModal(); p.frames(); p.id("in").focus(); },
                (p, e) -> p.key("Escape", 0));
        op("accesskey", "<button id=e accesskey=s>go</button>", (p, e) -> p.id("next").focus(), (p, e) -> p.key("s", KeyMods.ALT));
        op("要素を引く", "<div id=e draggable=true>drag</div>", (p, e) -> {
            p.id("sink").addEventListener("dragover", Event::preventDefault);
            p.id("sink").addEventListener("drop", Event::preventDefault);
        }, (p, e) -> drag(p, e, p.id("sink")));
        op("要素を落とす", "<div id=e>zone</div><div id=src draggable=true>drag</div>", (p, e) -> {
            e.addEventListener("dragover", Event::preventDefault);
            e.addEventListener("drop", Event::preventDefault);
        }, (p, e) -> drag(p, p.id("src"), e));
    }

    @Test
    void aChangeInsideAnyHandlerStaysInItsOwnView() { HandlerMatrix.run(OPS); }
}
