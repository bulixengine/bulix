package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.CoreUIEvent;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;

/**
 * 欄の値の確定と反映: 編集の前の {@code beforeinput}、値を DOM へ書いた後の {@code input}・{@code change}。
 * テキスト欄（{@link TextEditController}）・{@code <select>}（{@link SelectController}）・つまみ（{@link UiInput}）が使う。
 */
public final class FieldInput {
    private final EngineView view;

    public FieldInput(EngineView view) {
        this.view = view;
    }

    /** 編集の前の {@code beforeinput} を送る。取り消されたら false。 */
    boolean beginTextEdit(HtmlNode control, String data, String inputType) {
        var beforeInput = CoreEvent.input("beforeinput", data, false, inputType);
        control.dispatchEvent(beforeInput);
        return !beforeInput.isDefaultPrevented();
    }

    /**
     * 打った結果の値を DOM へ書き、{@code placeSelection} で選択を置いてから {@code input} を送る（今の値と同じなら選択だけ）。前の値は DOM の今の値で
     * 見る（受け手やページが値を替えた後に、前に知らせた値と比べて黙らない。M6f-10）。
     */
    void commitTextEdit(HtmlNode control, String newValue, String data, String inputType, Runnable placeSelection) {
        String safeValue = newValue != null ? newValue : "";
        boolean changed = !safeValue.equals(control.getAttributeOr("value", ""));
        if (changed) write(control, safeValue);
        placeSelection.run();
        if (changed) control.dispatchEvent(CoreEvent.input("input", data, false, inputType));
    }

    /** 欄の値だけを DOM へ書く（取り消しとやり直し・つまみも使う。イベントは呼び手が送る）。文書から外れた欄にも書く。 */
    void write(HtmlNode control, String value) {
        if (control instanceof HtmlElement el) el.captureFormDefaults();
        view.edits().value(control, value);
    }

    /** 値を確定する: 変わっていれば書いて {@code input} を、いつも {@code change} を送る。 */
    void submit(HtmlNode control, String value) {
        if (!value.equals(control.getAttributeOr("value", ""))) {
            write(control, value);
            control.dispatchEvent(CoreEvent.input("input", value, false, "insertText"));
        }
        control.dispatchEvent(new CoreUIEvent("change", true, false, 0));
    }
}
