package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import org.jetbrains.annotations.Nullable;

/**
 * 部品 1 つの、属性に無い状態: リセットの戻す先と、頁の付けた検証の言葉。使った部品の節だけが持つ。
 *
 * <p>この版は今の値を属性に持つので、利用者の操作や {@code value}・{@code checked} の設定が属性を書き換える前に、初めの値を記録する（{@link #capture}。
 * 何度呼んでも最初の記録のまま）。書き換えの前に記録しないと、既定が失われる。</p>
 */
public final class ControlState {
    private static final NodeSlot<ControlState> OF = NodeSlot.lasting();

    @Nullable private String value;
    private boolean valueKept;
    @Nullable private Boolean checked;
    private String customMessage = "";

    private ControlState() { }

    private static ControlState of(HtmlNode control) { return OF.getOrCreate(control, ControlState::new); }

    /** 初めの値とチェックを記録する。 */
    public static void capture(HtmlNode control) {
        initialValue(control);
        initiallyChecked(control);
    }

    /** 初めの {@code value} 属性（無かったなら null）。 */
    @Nullable
    public static String initialValue(HtmlNode control) {
        ControlState s = of(control);
        if (!s.valueKept) {
            s.value = control.getAttribute("value");
            s.valueKept = true;
        }
        return s.value;
    }

    /** 操作が書き換える前の {@code value} 属性（無ければ null）。{@link #initialValue} と違い、記録はしない。 */
    @Nullable
    static String declaredValue(HtmlNode control) {
        ControlState s = OF.get(control);
        return s != null && s.valueKept ? s.value : control.getAttribute("value");
    }

    /** 初めにチェックが付いていたか。 */
    public static boolean initiallyChecked(HtmlNode control) {
        ControlState s = of(control);
        if (s.checked == null) s.checked = control.hasAttribute("checked");
        return s.checked;
    }

    /** {@code setCustomValidity} の言葉（無ければ空）。 */
    static String customMessage(HtmlNode control) {
        ControlState s = OF.get(control);
        return s == null ? "" : s.customMessage;
    }

    /** {@code setCustomValidity}。検証の状態を読むスタイルを解き直す。 */
    public static void reportCustomMessage(HtmlNode control, @Nullable String message) {
        of(control).customMessage = message != null ? message : "";
        DocumentContext document = DocumentContext.connected(control);
        if (document != null) document.validityChanged(control);
    }
}
