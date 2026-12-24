package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.CoreUIEvent;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;

/**
 * 欄の値の確定と反映: 編集の前の {@code beforeinput}、値を DOM へ書いた後の {@code input}・{@code change}。
 * テキスト欄（{@link TextEditController}）・{@code <select>}（{@link SelectController}）・クリックの既定動作（{@link UiInput}）が使う。
 */
public final class FieldInput {
    private final EngineView view;

    public FieldInput(EngineView view) {
        this.view = view;
    }

    /** 編集の前の {@code beforeinput} を送る。取り消されたら false。 */
    public boolean beginTextEdit(String elementId, String data, String inputType) {
        HtmlNode control = view.findNode(elementId);
        if (control == null) return true;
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

    /** 欄の値だけを DOM へ書く（取り消しとやり直しも使う。イベントは呼び手が送る）。 */
    void write(HtmlNode control, String value) {
        if (control instanceof HtmlElement el) el.captureFormDefaults();
        view.edits().value(control.key(), value);
    }

    /** 値を確定する: DOM へ書き、変わっていれば {@code input} を、いつも {@code change} を送る（チェックの類いは値だけ）。 */
    public void submitInput(String elementId, String text) {
        if (elementId == null || elementId.isEmpty()) return;
        String safeText = text != null ? text : "";
        HtmlNode control = view.findNode(elementId);
        boolean valueChanged = control != null && !safeText.equals(control.getAttributeOr("value", ""));
        updateInputLocally(elementId, safeText);

        if (control != null) {
            if (control instanceof HtmlElement el) el.captureFormDefaults();
            control.setAttribute("value", safeText);
            if (!isCheckable(control)) {
                if (valueChanged) {
                    control.dispatchEvent(CoreEvent.input("input", safeText, false, "insertText"));
                }
                control.dispatchEvent(new CoreUIEvent("change", true, false, 0));
            }
        }
    }

    /** 値を画面へだけ映す（イベントは送らない）。 */
    public void updateInputLocally(String elementId, String text) {
        if (elementId == null || elementId.isEmpty()) return;
        String safeText = text != null ? text : "";
        view.edits().value(elementId, safeText);
    }

    public static boolean isCheckable(HtmlNode node) {
        return (node != null && node.definition().checkable());
    }
}
