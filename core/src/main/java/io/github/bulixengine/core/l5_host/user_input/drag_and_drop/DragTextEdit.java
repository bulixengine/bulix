package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Taken;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreDataTransfer;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 編集の対象（入力欄と {@code contenteditable} の編集の根）の文字をドラッグで動かす・写す、受け手が {@code dragover} と {@code drop} を止めなかったときの既定の
 * 動作（BX-361F・BX-381）。
 *
 * <p>引き始めに選択を取り（{@link TargetEditor.Taken}）、消してよいのは、今の選択が取った物のままのとき。途中で選択や中身が替わっても（文字が同じでも）、消えるのは
 * 運んだ物だけになる。条件は、効果を示すとき（{@link #effect}）と、受け手が済んだ後（{@link #drop}）に、その時の文書へ聞く。</p>
 *
 * <p>移動は履歴の 1 つの操作で、消すのと入れるのの間に頁のコードは動かない（BX-387）: 両方の {@code beforeinput}（{@code deleteByDrag} と
 * {@code insertFromDrop}）→ もう 1 度確かめる → 消して入れる → 両方の {@code input}。頁は、運んだ文字がどこにも無い所も、2 つある所も見ない（Chrome は、消して知らせた
 * 後に、入れてよいかを聞く）。</p>
 */
public final class DragTextEdit {
    /** 落とす先: 編集の対象と、その中の置き場所。 */
    public record Aim(HtmlNode target, TargetEditor.Place place) { }

    private final EngineView view;
    private final TextEditController edit;
    private final InputFocus focus;

    public DragTextEdit(EngineView view, TextEditController edit, InputFocus focus) {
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

    /** {@code node} の点へ文字を落とせる編集の対象（無ければ null）。引いた選択 {@code from} そのものの上と、その中にある別の対象には落とせない。 */
    @Nullable
    private HtmlNode targetAt(HtmlNode node, double x, double y, @Nullable Taken from) {
        HtmlNode to = ownerOf(node);
        if (to == null || !edit.writable(to) || to != node && !EditableDom.isContentEditable(node)) return null;
        return from != null && (from.owner() == to ? edit.editor(to).covers(to, x, y) : holds(from.owner(), to)) ? null : to;
    }

    /** 編集の根 {@code owner} の今の選択の中に、別の対象 {@code to} があるか（選択を消すと、{@code to} も消える）。 */
    private static boolean holds(HtmlNode owner, HtmlNode to) {
        HtmlSelection sel = owner == to || !owner.contains(to) ? null : DomSelectionNav.selectionInside(owner);
        return sel != null && sel.containsNode(to, true);
    }

    /** 点の下に、空でない選択のある編集の対象（{@code pressed} は点の下の節。無ければ null）。 */
    @Nullable
    public HtmlNode selectedAt(HtmlNode pressed, double x, double y) {
        HtmlNode owner = ownerOf(pressed);
        return owner != null && edit.editor(owner).covers(owner, x, y) ? owner : null;
    }

    /** 編集の対象 {@code owner} の今の選択を引く（文字が無ければ null）。 */
    @Nullable
    public Taken pick(HtmlNode owner) {
        Taken taken = edit.editor(owner).take(owner);
        return taken == null || taken.text().isEmpty() ? null : taken;
    }

    /** 引いた選択を、まだ動かせるか: 書き込める対象にフォーカスがあり、選んでいるのが引いた物のまま。 */
    private boolean movable(Taken from) {
        return focus.focused() == from.owner() && edit.writable(from.owner()) && from.stands();
    }

    /** {@code node} の点で行う効果（文字を落とせなければ {@code none}）。 */
    public String effect(HtmlNode node, double x, double y, DragDataStore data, @Nullable Taken from) {
        if (!data.hasPlainText() || targetAt(node, x, y, from) == null) return "none";
        boolean move = DragDataStore.isEffectAllowed(data.effectAllowed(), "move"), copy = DragDataStore.isEffectAllowed(data.effectAllowed(), "copy");
        if (from != null) move &= movable(from) && !view.inputState().pointer.current().ctrl();
        return move && (from != null || !copy) ? "move" : copy ? "copy" : "none";
    }

    /** {@code node} の点に落とすときの先（{@code drop} を送る前に決める。落とせなければ null）。 */
    @Nullable
    public Aim aim(HtmlNode node, double x, double y, @Nullable Taken from) {
        HtmlNode to = targetAt(node, x, y, from);
        TargetEditor.Place place = to == null ? null : edit.editor(to).placeAt(to, x, y);
        return place == null ? null : new Aim(to, place);
    }

    /**
     * 運んだ文字を {@code aim} へ落とし、入れた文字を選ぶ。{@code does} が移動なら、引いた選択を消す。行った効果を返す: 消せなければ写しただけ（{@code copy}）、
     * 入れられなければ何も変えずに {@code none}。
     */
    public String drop(Aim aim, DragDataStore data, String does, @Nullable Taken from) {
        String s = data.plainText();
        if (s == null || s.isEmpty() || !edit.writable(aim.target()) || !aim.place().stands()) return "none";
        String[] done = {"none"};
        edit.edit(aim.target(), () -> {
            done[0] = land(aim, s, data, does, from);
            return !done[0].equals("none");
        });
        return done[0];
    }

    private String land(Aim aim, String s, DragDataStore data, String does, @Nullable Taken from) {
        String allowed = data.effectAllowed();
        HtmlNode to = aim.target(), owner = from != null && does.equals("move") ? from.owner() : null;
        CoreDataTransfer carried = new CoreDataTransfer(data.copy(DragDataStore.Mode.READ_ONLY), to.getOwnerDocument() instanceof HtmlDocument doc ? doc.window()::queueMicrotask : null, "none");
        TargetEditor.Edit in = edit.editor(to).insertion(to, s, "insertFromDrop", aim.place(), carried);
        TargetEditor.Edit out = owner == null || !movable(from) ? null
                : edit.editor(owner).deletion(from, "deleteByDrag", owner == to ? aim.place() : null);
        if (out != null && !out.ask()) out = null;
        if (!DragDataStore.isEffectAllowed(allowed, owner != null && out == null ? "copy" : does) || !in.ask()) return "none";
        if (out != null && (!out.stands() || holds(owner, to))) out = null; // 聞いている間に、選択が替わった
        String now = owner != null && out == null ? "copy" : does;
        if (!DragDataStore.isEffectAllowed(allowed, now) || !edit.make(out == null ? List.of(in) : List.of(out, in))) return "none";
        if (out != null) out.tell();
        if (focus.focused() != to && view.inputState().events.shows(to)) focus.focus(to, false);
        in.tell();
        return now;
    }
}
