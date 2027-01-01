package io.github.bulixengine.web.forms;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.FormData;
import io.github.bulixengine.web.FormDataEvent;
import io.github.bulixengine.web.HTMLElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLSelectElement;
import java.util.ArrayList;
import java.util.List;

/** フォームの試験の頁 1 枚: 送信の中身・イベントの記録と、利用者の操作（クリック・キー・文字）を、公開の口だけで扱う（BX-388）。 */
final class FormPage implements AutoCloseable {
    final View view;
    final Document document;
    private double time;

    FormPage(String body) {
        view = BulixEngine.html("<!DOCTYPE html><style>*{margin:0;font:16px sans-serif}</style><body>" + body).size(600, 500).manualTime().build();
        document = view.window().getDocument();
        frame();
    }

    void frame() {
        view.frame(time += 16, true);
    }

    @SuppressWarnings("unchecked")
    <T extends HTMLElement> T id(String id) {
        return (T) document.getElementById(id);
    }

    HTMLFormElement form(String id) {
        return id(id);
    }

    HTMLInputElement input(String id) {
        return id(id);
    }

    HTMLSelectElement select(String id) {
        return id(id);
    }

    /** {@code type} のイベントが文書に届くたびに「的の id」を足す記録（泡立たないイベントも拾うので capture で聞く）。 */
    List<String> record(String type) {
        List<String> seen = new ArrayList<>();
        document.addEventListener(type, e -> seen.add(((Element) e.getTarget()).getId()), true);
        return seen;
    }

    /** {@code form} を {@code submitter}（無ければ null）で送ったときの中身（{@code a=1 b=2}）。送られなければ {@code (none)}。 */
    String submitted(String form, String submitter) {
        HTMLFormElement f = form(form);
        List<String> got = new ArrayList<>();
        got.add("(none)");
        EventListener listener = e -> {
            got.clear();
            for (FormData.Entry entry : ((FormDataEvent) e).getFormData()) got.add(entry.name() + "=" + entry.value());
        };
        f.addEventListener("formdata", listener);
        try {
            if (submitter == null) f.requestSubmit();
            else f.requestSubmit((HTMLElement) document.getElementById(submitter));
        } finally {
            f.removeEventListener("formdata", listener);
        }
        return String.join(" ", got);
    }

    String submitted(String form) {
        return submitted(form, null);
    }

    /** 要素の左上に近い所を押して離す。 */
    void click(String id) {
        press(id, 3);
        release();
    }

    void press(String id, double dx) {
        DOMRect b = id(id).getBoundingClientRect();
        view.input().dispatch(HostInput.pointerMove(b.getX() + dx, b.getY() + 3));
        view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
    }

    void release() {
        view.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
        frame();
    }

    void key(String name) {
        String code = name.equals(" ") ? "Space" : name;
        view.input().dispatch(HostInput.keyDown(name, code, 0));
        view.input().dispatch(HostInput.keyUp(name, code, 0));
        frame();
    }

    void type(String text) {
        view.input().dispatch(HostInput.text(text));
        frame();
    }

    String focused() {
        return document.getActiveElement().getId();
    }

    @Override
    public void close() {
        view.close();
    }
}
