package io.github.bulixengine.core.l5_host.user_input;

import io.github.bulixengine.core.l5_host.user_input.popup_controls.Tooltips;
import io.github.bulixengine.core.l5_host.user_input.drag_and_drop.DragSnapshot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditSnapshot;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.api.input.TextInputHints;
import io.github.bulixengine.api.input.CursorShape;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 論理の側が入力を片付けるたびに公開する、入力の状態の答え（BX-273・BX-362B）: フォーカス・押下を握っている要素・テキスト欄の編集の状態・
 * キャレット。論理のスレッドの外から聞かれた口（公開の {@code ViewInput#focus}・{@code edit}・{@code pointerCapture}、窓の IME の候補窓）が
 * 読む。節は不透明な参照として持つだけで、外からは読まない（ハンドルにして返す）。
 *
 * @param document          文書の世代（{@link EngineView#documentGeneration}）
 * @param focusedId         フォーカス中の要素の鍵（無ければ空）
 * @param focused           フォーカス中の要素（無ければ null）と番号
 * @param pointerLock       ポインタを捕捉した要素（無ければ null）と番号
 * @param caret             フォーカス中のテキスト欄のキャレットの矩形 {x, y, w, h}（テキスト欄でなければ null）
 * @param imeStranded       IME の変換を受ける対象が、始めから無いか、もう受けられないか（{@link InputRouter#imeCursorRect}）
 */
public record InputFacts(long document, String focusedId, HtmlNode focused, int focusedNumber, boolean focusVisible, boolean textEntry,
        HtmlNode held, int heldNumber, int selectionStart, int selectionEnd, boolean backward, String composition, int compositionCursor,
        float[] caret, String textBefore, String textAfter, TextInputHints hints, io.github.bulixengine.api.input.Tooltip tooltip,
        boolean dragging, HtmlNode dragSource, int dragSourceNumber, List<String> dragTypes,
        String dropEffect, String effectAllowed, CursorShape dragCursor, DropEffect dropOutcome,
        HtmlNode pointerLock, int pointerLockNumber, boolean imeStranded) {

    public static final InputFacts NONE = new InputFacts(0, "", null, 0, false, false, null, 0, 0, 0, false, "", 0, null, "", "",
            TextInputHints.DEFAULT, null, false, null, 0, List.of(), "none", "uninitialized", CursorShape.DEFAULT, DropEffect.NONE,
            null, 0, false);

    /** 論理の側の今の値（論理の側だけ）。 */
    public static InputFacts of(EngineView ui, InputRouter router) {
        HtmlNode f = ui.interactionState().focusedNode();
        HtmlNode held = router.heldNode();
        HtmlNode field = router.focusedTextField();
        EditSnapshot snap = field != null ? router.editSnapshot(field) : null;
        float[] caret = snap != null ? snap.caret() : null;
        int start = snap != null ? snap.selectionStart() : 0;
        int end = snap != null ? snap.selectionEnd() : 0;
        boolean backward = snap != null && snap.backward();
        String composition = snap != null ? snap.composition() : "";
        int cursor = snap != null ? snap.compositionCursor() : 0;
        String textBefore = snap != null ? snap.textBefore() : "";
        String textAfter = snap != null ? snap.textAfter() : "";
        DragSnapshot ds = router.drag().snapshot();
        HtmlNode lock = ui.document() == null ? null : router.lockedNode();
        HtmlNode dragSrc = ds.active() ? ds.source() : null;
        return new InputFacts(ui.documentGeneration(), f != null ? f.key() : "", f, number(f),
                f != null && ui.interactionState().getOrCreate(f).isFocusVisible(), field != null && field == f,
                held, number(held),
                start, end, backward, composition, cursor, caret, textBefore, textAfter, hints(f), tooltip(router.tooltips()),
                ds.active(), dragSrc, number(dragSrc), ds.types(), ds.dropEffect(), ds.effectAllowed(), ds.cursor(), router.drag().dropOutcome(),
                lock, number(lock), router.imeStranded());
    }

    private static io.github.bulixengine.api.input.Tooltip tooltip(Tooltips t) {
        String text = t.text();
        return text == null ? null : new io.github.bulixengine.api.input.Tooltip(text, t.x(), t.y());
    }

    /** フォーカスのある要素の IME への助言（論理の側で属性から読む。BX-361D）。 */
    private static TextInputHints hints(HtmlNode f) {
        if (!(f instanceof HTMLElement e)) return TextInputHints.DEFAULT;
        boolean secret = f.definition().secret(); // 伏せた値を、訂正や綴りの検査へ渡さない（BX-410）
        return new TextInputHints(e.getInputMode(), e.getEnterKeyHint(), e.getAutocapitalize(), !secret && e.isAutocorrect(), !secret && e.isSpellcheck(), secret);
    }

    private static int number(HtmlNode n) {
        return n != null && n.hasNodeId() ? n.nodeId() : 0;
    }

    /** {@code o} と同じ答えか（同じなら公開し直さない）。 */
    public boolean sameAs(InputFacts o) {
        return document == o.document && focused == o.focused && focusedNumber == o.focusedNumber && focusVisible == o.focusVisible
                && textEntry == o.textEntry && held == o.held && heldNumber == o.heldNumber && selectionStart == o.selectionStart
                && selectionEnd == o.selectionEnd && backward == o.backward && compositionCursor == o.compositionCursor
                && Objects.equals(focusedId, o.focusedId) && composition.equals(o.composition) && Arrays.equals(caret, o.caret)
                && textBefore.equals(o.textBefore) && textAfter.equals(o.textAfter)
                && hints.equals(o.hints) && Objects.equals(tooltip, o.tooltip)
                && dragging == o.dragging && dragSource == o.dragSource && dragSourceNumber == o.dragSourceNumber
                && dragTypes.equals(o.dragTypes) && dropEffect.equals(o.dropEffect)
                && effectAllowed.equals(o.effectAllowed) && dragCursor == o.dragCursor && dropOutcome == o.dropOutcome
                && pointerLock == o.pointerLock && pointerLockNumber == o.pointerLockNumber && imeStranded == o.imeStranded;
    }
}
