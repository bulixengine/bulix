package io.github.bulixengine.core.l2_document.dom.focus_and_activation;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentState;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 文書のフォーカスの移動（HTML §6.6.4 の focus update steps。{@link DocumentContext#setFocusedElement} と {@code dialog.showModal()}・{@code inert} が通る 1 本の道。
 * BX-391）。離れる側の受け手が動く間は、どこにもフォーカスが無い（Chrome と同じ）。受け手が済んだ後は、始める前と同じ条件を、もう 1 度確かめてから移す。
 */
public final class FocusOps {
    private FocusOps() {}

    /**
     * フォーカスを {@code target}（null なら、どこにも無い状態）へ移し、焦点イベントを送る。{@code dialog} は、開く途中の移動なら、その dialog（受け手が閉じるか
     * 移すかしたら、中へは移さない）。対話状態かフォーカス先が変わったか。
     */
    public static boolean move(DocumentContext document, @Nullable HtmlNode target, boolean focusVisible, @Nullable HtmlNode dialog) {
        EventScope scope = document.events();
        DocumentState state = document.interactionState();
        HtmlNode old = state.focusedNode();
        if (target != null && !FormRules.acceptsFocus(scope, state, target)) {
            // 不活性な先へは移さないが、今の所も不活性なら、そこからは離れる
            return scope.shows(target) && state.isInert(target) && old != null && state.isInert(old) && move(document, null, false, null);
        }
        if (old == target) return target != null && state.setFocusedNode(target, focusVisible);

        if (old != null) document.owner().focusLeaves(); // 続いていた変換を終える。受け手が移すか外すかすれば、もう離れている
        if (old != null && state.focusedNode() == old) {
            state.setFocusedNode(null, false);
            if (scope.tell(old, new CoreEvent.CoreFocusEvent("focusout", true, false, target))) {
                scope.tell(old, new CoreEvent.CoreFocusEvent("blur", false, false, target));
            }
        }
        // 受け手がフォーカスを移したか、移す先を使えなくしたら、そこで終わる
        if (target == null || state.focusedNode() != null || !FormRules.acceptsFocus(scope, state, target) || dialog != null && !dialog.hasAttribute("open")) return true;
        state.setFocusedNode(target, focusVisible);
        if (scope.tell(target, new CoreEvent.CoreFocusEvent("focusin", true, false, old)) && state.focusedNode() == target) {
            scope.tell(target, new CoreEvent.CoreFocusEvent("focus", false, false, old));
        }
        return true;
    }

    /** 不活性になった所のホバー・押下・フォーカスを外す。頁のコード（{@code blur}）が動くのは最後で、呼び手はこの後に何も続けない。 */
    public static void leaveInert(DocumentContext document) {
        DocumentState state = document.interactionState();
        state.clearInertPointerStates();
        HtmlNode focused = state.focusedNode();
        if (focused != null && state.isInert(focused)) move(document, null, false, null);
    }
}
