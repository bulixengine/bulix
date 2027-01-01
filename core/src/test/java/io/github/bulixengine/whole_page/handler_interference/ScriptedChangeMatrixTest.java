package io.github.bulixengine.whole_page.handler_interference;

import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Act;
import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Op;
import io.github.bulixengine.whole_page.handler_interference.HandlerMatrix.Page;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.api.html.HTMLDialogElement;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 頁のコードが公開 API で始める操作（{@code click()}・{@code dispatchEvent}・ラベル・form・フォーカス・dialog・{@code inert}）と、利用者のクリックがラベルを通して渡す操作の
 * 途中で、頁のコードが頁を変える、全ての組み合わせ（BX-391。{@link HandlerMatrix}）。約束は利用者の操作と同じ。
 */
class ScriptedChangeMatrixTest {
    private static final List<Op> OPS = new ArrayList<>();
    private static final Act NOTHING = (p, e) -> { };

    private static void op(String name, String html, Act before, Act act) { OPS.add(new Op(name, html, before, act, true)); }

    /** {@code html} の要素 {@code e} を、{@code click()} と {@code dispatchEvent} の両方で。 */
    private static void clicks(String name, String html) {
        op(name + "の click()", html, NOTHING, (p, e) -> e.click());
        op(name + "へ dispatchEvent", html, NOTHING, (p, e) -> e.dispatchEvent(CoreEvent.click(0, 0, 0)));
    }

    /** {@code e} のラベルを通して。 */
    private static void labels(String name, String control) {
        String html = "<label id=lab for=e>label</label>" + control;
        op(name + "のラベルの click()", html, NOTHING, (p, e) -> p.id("lab").click());
        op(name + "のラベルへ dispatchEvent", html, NOTHING, (p, e) -> p.id("lab").dispatchEvent(CoreEvent.click(0, 0, 0)));
        op(name + "のラベルをクリックする", html, NOTHING, (p, e) -> p.click(p.id("lab")));
    }

    private static HTMLFormElement form(Page p) { return (HTMLFormElement) p.id("f"); }

    /** まだ頁にある（{@code null} でない）閉じた dialog を開く。 */
    private static void open(HTMLElement dialog) {
        if (dialog instanceof HTMLDialogElement d && !d.hasAttribute("open")) d.showModal();
    }

    static {
        clicks("送信ボタン", "<button id=e>go</button><input id=n name=n value=DRAFT>");
        clicks("リセットボタン", "<button id=e type=reset>go</button>");
        clicks("ただのボタン", "<button id=e type=button>go</button>");
        clicks("チェックボックス", "<input id=e type=checkbox>");
        clicks("ラベル", "<label id=e>label <input id=c type=checkbox></label>");
        clicks("リンク", "<a id=e href='#ok'>link</a>");
        clicks("summary", "<details id=dt><summary id=e>s</summary>body</details>");
        clicks("popover のボタン", "<button id=e type=button popovertarget=pop>go</button><div id=pop popover>pop</div>");
        clicks("ボタンの中身", "<button id=b0><b id=e>go</b></button>");
        op("ラジオボタンの click()", "<input id=e type=radio name=r><input id=r2 type=radio name=r checked>", (p, e) -> ((HTMLInputElement) p.id("r2")).setChecked(true), (p, e) -> e.click());
        labels("チェックボックス", "<input id=e type=checkbox>");
        labels("送信ボタン", "<button id=e>go</button>");
        labels("リセットボタン", "<button id=e type=reset>go</button>");
        labels("欄", HandlerMatrix.FIELD);

        String send = "<button id=e>go</button><input id=n name=n value=DRAFT>";
        op("requestSubmit()", send, NOTHING, (p, e) -> form(p).requestSubmit());
        op("requestSubmit(ボタン)", send, NOTHING, (p, e) -> { if (((io.github.bulixengine.api.form.HTMLButtonElement) e).getForm() == form(p)) form(p).requestSubmit(e); });
        op("満たさない form の requestSubmit()", "<input id=e name=e required><input id=n name=n required>", NOTHING, (p, e) -> form(p).requestSubmit());
        op("reportValidity()", "<input id=e name=e required><input id=n name=n required>", NOTHING, (p, e) -> form(p).reportValidity());
        op("欄の reportValidity()", "<input id=e name=e required>", (p, e) -> p.id("next").focus(), (p, e) -> ((HTMLInputElement) e).reportValidity());
        op("checkValidity()", "<input id=e name=e required><input id=n name=n required>", NOTHING, (p, e) -> form(p).checkValidity());
        op("reset()", "<input id=e name=e value=DRAFT><input id=n name=n value=DRAFT>", NOTHING, (p, e) -> form(p).reset());

        op("focus()", HandlerMatrix.FIELD, (p, e) -> p.id("next").focus(), (p, e) -> e.focus());
        op("focus() で離れる", HandlerMatrix.FIELD, (p, e) -> e.focus(), (p, e) -> p.id("next").focus());
        op("blur()", HandlerMatrix.FIELD, (p, e) -> e.focus(), (p, e) -> e.blur());
        op("inert の属性", "<div id=in><input id=e value=DRAFT></div>", (p, e) -> { p.id("in").removeAttribute("inert"); e.focus(); }, (p, e) -> p.id("in").setAttribute("inert", ""));

        String dialog = "<input id=out value=DRAFT><dialog id=e><input id=i1><input id=af autofocus></dialog>", inside = "<input id=out value=DRAFT><dialog id=dg><input id=i1><input id=e autofocus></dialog>";
        Act closed = (p, e) -> { ((HTMLDialogElement) p.d.querySelector("dialog")).close(); p.id("out").focus(); };
        op("showModal()", dialog, closed, (p, e) -> open(e));
        op("showModal() の autofocus", inside, closed, (p, e) -> open(p.id("dg")));
        op("autofocus の無い showModal()", "<input id=out value=DRAFT><dialog id=e><input id=i1></dialog>", closed, (p, e) -> open(e));
        op("dialog の外の欄からの showModal()", "<input id=e value=DRAFT><dialog id=dg><input id=i1><input id=af autofocus></dialog>", (p, e) -> {
            ((HTMLDialogElement) p.id("dg")).close();
            e.focus();
        }, (p, e) -> open(p.id("dg")));
        op("close()", dialog, (p, e) -> open(e), (p, e) -> ((HTMLDialogElement) e).close());
        op("ボタンが開く dialog", "<button id=e type=button>go</button><dialog id=dg><input id=af autofocus></dialog>", (p, e) -> {
            ((HTMLDialogElement) p.id("dg")).close();
            if (e.getAttribute("data-wired") == null) e.addEventListener("click", ev -> { if (p.view.window().getDocument() == p.d) open(p.id("dg")); });
            e.setAttribute("data-wired", "");
            e.focus();
        }, (p, e) -> e.click());
    }

    @Test
    void aChangeInsideAnyHandlerStaysInItsOwnView() { HandlerMatrix.run(OPS); }
}
