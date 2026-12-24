package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.DragDataStore;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の対象（入力欄と {@code contenteditable} の編集の根）の文字をドラッグで動かす・写す、受け手が {@code dragover} と {@code drop} を止めなかったときの既定の
 * 動作（M6f-3F・M6a-9）。
 *
 * <p>元の範囲は覚えない。覚えるのは運ぶ文字（{@link Picked}）だけで、消してよいのは「今の選択」が、その文字のままのとき。途中で選択や中身が替わっても、消えるのは
 * 運んだ文字だけになる。条件は、効果を示すとき（{@link #effect}）と、受け手が済んだ後（{@link #drop}）に、その時の文書へ聞く。移動（{@code deleteByDrag} →
 * 落とす先を選ぶ → {@code insertFromDrop}）は履歴の 1 つの操作。順も、選択を消すのも、その場で聞くのも Chrome と同じ。</p>
 */
final class DragTextEdit {
    /** 編集の対象から引いた選択: 対象と、引き始めた時の文字。 */
    record Picked(HtmlNode owner, String text) { }

    /** 落とす先: 編集の対象と、その中の置き場所。 */
    record Aim(HtmlNode target, TargetEditor.Place place) { }

    private final EngineView view;
    private final TextEditController edit;
    private final InputFocus focus;

    DragTextEdit(EngineView view, TextEditController edit, InputFocus focus) {
        this.view = view;
        this.edit = edit;
        this.focus = focus;
    }

    /** {@code node} の属する入力欄か編集の根（無ければ null）。 */
    @Nullable
    private static HtmlNode ownerOf(@Nullable HtmlNode node) {
        if (TextEditController.isTextField(node)) return node;
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) if (EditableDom.isEditingHost(cur)) return cur;
        return null;
    }

    /** {@code node} の点へ文字を落とせる編集の対象（無ければ null）。引いた選択 {@code from} そのものの上には落とせない。 */
    @Nullable
    private HtmlNode targetAt(HtmlNode node, double x, double y, @Nullable Picked from) {
        HtmlNode to = ownerOf(node);
        if (to == null || !edit.writable(to) || to != node && !EditableDom.isContentEditable(node)) return null;
        return from != null && from.owner() == to && edit.editor(to).covers(to, x, y) ? null : to;
    }

    /** 点の下に、空でない選択のある編集の対象（{@code pressed} は点の下の節。無ければ null）。 */
    @Nullable
    HtmlNode selectedAt(HtmlNode pressed, double x, double y) {
        HtmlNode owner = ownerOf(pressed);
        return owner != null && edit.editor(owner).covers(owner, x, y) ? owner : null;
    }

    /** 編集の対象 {@code owner} の今の選択を引く（文字が無ければ null）。 */
    @Nullable
    Picked pick(HtmlNode owner) {
        String s = edit.editor(owner).selectedText(owner);
        return s.isEmpty() ? null : new Picked(owner, s);
    }

    /** 引いた選択を、まだ動かせるか: 書き込める対象にフォーカスがあり、選んでいる文字が引いた時のまま。 */
    private boolean movable(Picked from) {
        HtmlNode owner = from.owner();
        return focus.focused() == owner && edit.writable(owner) && edit.editor(owner).selectedText(owner).equals(from.text());
    }

    /** {@code node} の点で行う効果（文字を落とせなければ {@code none}）。 */
    String effect(HtmlNode node, double x, double y, DragDataStore data, @Nullable Picked from) {
        if (!data.hasPlainText() || targetAt(node, x, y, from) == null) return "none";
        boolean move = DragDataStore.isEffectAllowed(data.effectAllowed(), "move"), copy = DragDataStore.isEffectAllowed(data.effectAllowed(), "copy");
        if (from != null) move &= movable(from) && !view.inputState().pointer.current().ctrl();
        return move && (from != null || !copy) ? "move" : copy ? "copy" : "none";
    }

    /** {@code node} の点に落とすときの先（{@code drop} を送る前に決める。落とせなければ null）。 */
    @Nullable
    Aim aim(HtmlNode node, double x, double y, @Nullable Picked from) {
        HtmlNode to = targetAt(node, x, y, from);
        TargetEditor.Place place = to == null ? null : edit.editor(to).placeAt(to, x, y);
        return place == null ? null : new Aim(to, place);
    }

    /**
     * 運んだ文字を {@code aim} へ落とし、入れた文字を選ぶ。{@code does} が移動なら、先に引いた選択を消す。行った効果を返す: 消せなければ写しただけ（{@code copy}）、
     * 入れられなければ {@code none}（消した文字は戻す。Chrome は消えたままにする）。
     */
    String drop(Aim aim, DragDataStore data, String does, @Nullable Picked from) {
        HtmlNode to = aim.target();
        String s = data.plainText();
        if (s == null || s.isEmpty() || !edit.writable(to) || !aim.place().stands()) return "none";
        boolean moves = from != null && does.equals("move"), within = moves && from.owner() == to;
        String[] done = {"none"};
        edit.edit(to, () -> {
            TargetEditor.Place at = aim.place(), left = !moves || !movable(from) ? null
                    : edit.editor(from.owner()).delete(from.owner(), from.text(), "deleteByDrag", within ? at : null);
            String now = moves && left == null ? "copy" : does;
            if (!DragDataStore.isEffectAllowed(data.effectAllowed(), now)) return false;
            if (left != null && within) at = left;
            if (focus.focused() != to) focus.focus(to, false);
            if (edit.writable(to) && at.select() && edit.editor(to).insert(to, s, "insertFromDrop", true)) {
                done[0] = now;
                return true;
            }
            if (left != null) edit.abandon();
            return false;
        });
        return done[0];
    }
}
