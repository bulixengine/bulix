package io.github.bulixengine.whole_page.handler_interference;

import static io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.drag;

import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Act;
import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Op;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.KeyMods;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 文字の編集（打鍵・コピーと切り取りと貼り付け・取り消し・変換・文字のドラッグ）の途中で頁のコードが頁を変える、全ての組み合わせ（BX-390。{@link HandlerMatrix}）。 */
class EditingChangeMatrixTest {
    private static final List<Op> OPS = new ArrayList<>();

    private static void op(String name, String html, Act before, Act act) { OPS.add(new Op(name, html, before, act, false)); }

    private static void keys(String name, String html, String key, int mods) { op(name + "で " + (mods == 0 ? "" : mods + "+") + key, html, (p, e) -> p.click(e), (p, e) -> p.key(key, mods)); }

    static {
        for (String[] target : new String[][] {{"欄", HandlerMatrix.FIELD}, {"textarea", HandlerMatrix.AREA}, {"編集の根", HandlerMatrix.HOST}}) {
            String name = target[0], html = target[1];
            keys(name, html, "Enter", 0);
            keys(name, html, "Backspace", 0);
            keys(name, html, "Tab", 0);
            op(name + "へ打つ", html, (p, e) -> p.click(e), (p, e) -> p.send(HostInput.text("x")));
            op(name + "で全部選んで写す", html, (p, e) -> { p.click(e); p.key("a", KeyMods.CONTROL); }, (p, e) -> p.key("c", KeyMods.CONTROL));
            op(name + "で全部選んで切り取る", html, (p, e) -> { p.click(e); p.key("a", KeyMods.CONTROL); }, (p, e) -> p.key("x", KeyMods.CONTROL));
            op(name + "へ貼る", html, (p, e) -> { p.click(e); p.clipboard.append("PASTE"); }, (p, e) -> p.key("v", KeyMods.CONTROL));
            op(name + "で打って取り消す", html, (p, e) -> { p.click(e); p.send(HostInput.text("x")); }, (p, e) -> p.key("z", KeyMods.CONTROL));
            op(name + "で変換する", html, (p, e) -> p.click(e), (p, e) -> {
                p.send(HostInput.compositionStart());
                p.send(HostInput.compositionUpdate("ka", 2));
                p.send(HostInput.compositionEnd("KA"));
            });
            op(name + "の文字を引く", html, (p, e) -> { p.click(e); p.key("a", KeyMods.CONTROL); }, (p, e) -> drag(p, e, p.id("sink")));
            op(name + "へ文字を落とす", html, (p, e) -> { p.click(p.id("next")); p.key("a", KeyMods.CONTROL); }, (p, e) -> drag(p, p.id("next"), e));
        }
        op("編集できない文字を選んで写す", "<p id=e>DRAFT</p>", (p, e) -> p.d.getSelection().selectAllChildren(e), (p, e) -> p.key("c", KeyMods.CONTROL));
        op("編集できない所へ貼る", "<button id=e type=button>DRAFT</button>", (p, e) -> { e.focus(); p.clipboard.append("PASTE"); }, (p, e) -> p.key("v", KeyMods.CONTROL));
    }

    @Test
    void aChangeInsideAnyHandlerStaysInItsOwnView() { HandlerMatrix.run(OPS); }
}
