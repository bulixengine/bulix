package io.github.bulixengine.core.l5_host.input.edit.field;

import io.github.bulixengine.core.l5_host.view.EngineView;
import io.github.bulixengine.core.l2_document.dom.event.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.event.CoreUIEvent;
import io.github.bulixengine.core.l2_document.dom.node.EventScope;
import io.github.bulixengine.core.l2_document.dom.node.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;

/**
 * 欄の値の確定と反映: 編集の前の {@code beforeinput}、値を DOM へ書いた後の {@code input}・{@code change}。
 * テキスト欄（{@code TextEditController}）・{@code <select>}（{@code SelectController}）・つまみ（{@code UiInput}）が使う。
 */
public final class FieldInput {
    private final EngineView view;

    public FieldInput(EngineView view) {
        this.view = view;
    }

    /** 編集の前の {@code beforeinput} を送る。取り消されたら false。 */
    boolean beginTextEdit(HtmlNode control, String data, String inputType) {
        var beforeInput = CoreEvent.input("beforeinput", data, false, inputType);
        return events().send(control, beforeInput) && !beforeInput.isDefaultPrevented();
    }

    /** 欄の値だけを DOM へ書く（編集・取り消しとやり直し・つまみ。イベントは呼び手が送る）。 */
    public void write(HtmlNode control, String value) {
        if (control instanceof HtmlElement el) el.captureFormDefaults();
        view.edits().value(control, value);
    }

    /** 値を確定する: 変わっていれば書いて {@code input} を、いつも {@code change} を送る。 */
    public void submit(HtmlNode control, String value) {
        if (!value.equals(control.getAttributeOr("value", ""))) enter(control, value);
        else changed(control);
    }

    /** 今と違う値 {@code value} を書いて、{@code input} と {@code change} を送る。 */
    public void enter(HtmlNode control, String value) {
        write(control, value);
        if (events().tell(control, CoreEvent.input("input", value, false, "insertText"))) changed(control);
    }

    private void changed(HtmlNode control) {
        events().tell(control, new CoreUIEvent("change", true, false, 0));
    }

    /** 入力のイベントを送る口（ビューの今の文書のもの）。 */
    EventScope events() {
        return view.inputState().events;
    }
}
