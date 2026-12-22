package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.CoreUIEvent;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;

/**
 * 欄の値の確定と反映: 編集の前の {@code beforeinput}、値を DOM へ書いた後の {@code input}・{@code change}、最後に知らせた値の控え。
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

    /** 打った結果の値を DOM へ書いて {@code input} を送る（前に知らせた値と同じなら何もしない）。 */
    public void commitTextEdit(String elementId, String newValue, String data, String inputType) {
        HtmlNode control = view.findNode(elementId);
        String safeValue = newValue != null ? newValue : "";
        if (control == null) return;
        String prev = view.inputState().lastCommittedValues.get(elementId);
        if (prev == null) {
            prev = control.getAttributeOr("value", "");
        }
        if (safeValue.equals(prev)) return;
        view.inputState().lastCommittedValues.put(elementId, safeValue);
        if (control instanceof HtmlElement el) el.captureFormDefaults();
        control.setAttribute("value", safeValue);
        control.dispatchEvent(CoreEvent.input("input", data, false, inputType));
    }

    /** 値を確定する: DOM へ書き、変わっていれば {@code input} を、いつも {@code change} を送る（チェックの類いは値だけ）。 */
    public void submitInput(String elementId, String text) {
        if (elementId == null || elementId.isEmpty()) return;
        String safeText = text != null ? text : "";
        HtmlNode control = view.findNode(elementId);
        String prev = view.inputState().lastCommittedValues.get(elementId);
        if (prev == null && control != null) {
            prev = control.getAttributeOr("value", "");
        }
        boolean valueChanged = prev != null ? !safeText.equals(prev) : !safeText.isEmpty();
        updateInputLocally(elementId, safeText);

        if (control != null) {
            view.inputState().lastCommittedValues.put(elementId, safeText);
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
