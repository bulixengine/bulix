package io.github.bulixengine.core.l5_host.user_input.text_editing;

import io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing.FieldComposition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing.FieldEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing.FieldInput;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.CaretBlink;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.UiFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.Composition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditHistory;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditSnapshot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable.HostComposition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable.HostEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditReader;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.RangeRects;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.TextRects;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.api.transfer.DataTransfer;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * 1 つのビューのテキスト編集の受け口（{@code <input>} の文字の欄・{@code <textarea>}・{@code contenteditable} の編集の根。BX-246A・BX-361E・BX-381）。
 *
 * <p>欄の種類ごとの編集は {@link TargetEditor} の 2 つの実装に任せ、ここは種類に依らないものだけを持つ: キャレットの点滅（{@link CaretBlink}）・
 * 取り消しとやり直し（{@link EditHistory}）・続けた押下の数えとドラッグの選択・描き直しの合図。</p>
 *
 * <p>スレッドセーフではない（ビューの論理のスレッドだけが呼ぶ）。</p>
 */
public final class TextEditController implements TextRects {
    private static final int MULTI_CLICK_MS = 500;
    private static final double MULTI_CLICK_PX = 4;

    private final EngineView view;
    private final EditHistory history;
    private final EditReader reader;
    private final FieldEditor fields;
    private final HostEditor hosts;
    /** 取り消した操作のある欄へフォーカスを移す口。 */
    private final Consumer<HtmlNode> refocus;
    private final CaretBlink blink;
    /** 点滅と編集の途中経過を合わせてある、フォーカス中の編集の対象（無ければ null）。 */
    @Nullable
    private HtmlNode current;
    /** 続いている変換（途中でなければ null）。 */
    @Nullable
    private Composition composing;
    /** キャレット・選択・未確定文字列・値・点滅のどれかが変わるたびに増える。 */
    private int version;

    // 押下の数え（ダブル・トリプルクリック）とドラッグの選択
    private DoubleSupplier clickClock;
    private HtmlNode dragField;
    private HtmlNode lastClickField;
    private double lastClickAt;
    private double lastClickX, lastClickY;
    private int clickCount;

    public TextEditController(EngineView view, FieldInput input, Consumer<HtmlNode> refocus) {
        this.view = view;
        this.history = new EditHistory(this::writable, input::write, () -> composing);
        this.reader = new EditReader(view);
        view.inputState().answers.textRectsBy(this);
        this.fields = new FieldEditor(view, input, reader, history, () -> composing);
        this.hosts = new HostEditor(view, reader, history, () -> composing);
        this.refocus = refocus;
        this.clickClock = () -> view.clock().now();
        this.blink = new CaretBlink(view, () -> version++);
    }

    /** 範囲の文字の矩形（{@code Range#getClientRects}。{@link RangeRects}）。 */
    @Override
    public List<float[]> rangeRects(HtmlNode start, int startOffset, HtmlNode end, int endOffset) {
        return RangeRects.of(view, start, startOffset, end, endOffset);
    }

    // ------------------------------------------------------------------
    // 編集の対象
    // ------------------------------------------------------------------

    /** この欄がフォームの文字入力欄（{@code <input>} の文字の種類・{@code <textarea>}）か。 */
    public static boolean isTextField(HtmlNode node) {
        return node != null && node.definition().textEntry();
    }

    /** 編集の対象（フォームの文字入力欄または {@code contenteditable} の編集の根）か。 */
    public static boolean isEditableTarget(HtmlNode node) {
        return isTextField(node) || EditableDom.isEditingHost(node);
    }

    /** 利用者の入力が今 書き替えてよい対象か（{@link TargetEditor#writable}）。 */
    public boolean writable(HtmlNode target) {
        return TargetEditor.writable(view, target);
    }

    /** 編集の対象 {@code target} の種類の編集。 */
    public TargetEditor editor(HtmlNode target) {
        return isTextField(target) ? fields : hosts;
    }

    /** 欄の選択（{@link FieldEditor#state}）。 */
    public TextEditing.State state(HtmlNode field) {
        return fields.state(field);
    }

    /** 編集の状態が変わった回数（描き直しの合図）。 */
    public int version() {
        return version;
    }

    /** 連続した押下を数える時計（テストは手で進める時計を渡す）。 */
    public void clickClock(DoubleSupplier clock) {
        this.clickClock = clock != null ? clock : () -> view.clock().now();
    }

    /** 現在のフォーカス先に合わせて点滅と初期選択を整える（JS が既に置いた選択は上書きしない）。 */
    public void syncFocus(@Nullable HtmlNode focused) {
        boolean editable = isEditableTarget(focused);
        if (!editable || !EditReader.reads(focused)) reader.leave();
        boolean moved = current != focused;
        current = editable ? focused : null;
        if (!editable) blink.stop();
        else blink.sync(moved, editor(focused).focus(focused));
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の対象の編集・選択のドラッグ・押下の数えは続かない。 */
    public void removed(HtmlNode subtree) {
        if (subtree.contains(current)) syncFocus(null);
        if (subtree.contains(composing())) { // 変換は続かない。戻しても、入れた文字は 1 つの操作として取り消せる
            composing.pause();
            finish();
        }
        if (subtree.contains(dragField)) dragField = null;
        if (subtree.contains(lastClickField)) lastClickField = null;
    }

    /** 編集か移動をしたなら、点滅を始めからにして、描き直しの合図を出し、キャレットを見える所に置く。 */
    private boolean changed(boolean done) {
        if (!done) return false;
        placed();
        if (current != null && editor(current) == fields) fields.reveal(current);
        return true;
    }

    /** {@link #changed} の、点の下へ置いたもの（もう見えている所なので、スクロールしない）。 */
    private void placed() {
        syncFocus(view.interactionState().focusedNode());
        if (composing != null) composing.show(true); // 間に入った編集が、入る所を動かしている
        blink.resetVisible();
        version++;
    }

    /** 続いている変換を終えて返す（無ければ null）。未確定の文字は、もう見せない。 */
    @Nullable
    private Composition finish() {
        Composition c = composing;
        composing = null;
        if (c != null) c.show(false);
        return c;
    }

    // ------------------------------------------------------------------
    // 編集
    // ------------------------------------------------------------------

    /** 文字列 {@code s} を打つ（文字の入力・IME の確定・ホストの挿入）。入ったか。 */
    public boolean type(HtmlNode target, String s) {
        return s != null && !s.isEmpty() && isEditableTarget(target) && changed(editor(target).type(target, s));
    }

    /** 文字の入力（Unicode のコードポイント）。制御文字は入れない。入ったか。 */
    public boolean typeCodePoint(HtmlNode target, int codePoint) {
        if (codePoint < 0x20 || codePoint == 0x7F) return false;
        return type(target, new String(Character.toChars(codePoint)));
    }

    /**
     * 編集のキー（矢印・Home / End・Backspace / Delete・Enter（textarea / contenteditable）・Ctrl+A / Z / Y）。クリップボードのキーは {@code ClipboardInput} が使う。
     */
    public boolean key(HtmlNode target, int key, int mods) {
        if (!isEditableTarget(target)) return false;
        if ((key == 'Z' || key == 'Y') && Keys.isCommand(mods)) {
            changed(travel(key == 'Y' || (mods & KeyCodes.MOD_SHIFT) != 0));
            return true;
        }
        return changed(editor(target).key(target, key, mods));
    }

    /** 切り取り: 写した物 {@code taken} だけを消す。 */
    public void cut(TargetEditor.Taken taken) {
        changed(history.perform(editor(taken.owner()).deletion(taken, "deleteByCut", null)));
    }

    /** 貼り付け: 今の選択を文字列 {@code s}（空でない）に替える。{@code from} は貼る中身の全て（書式を持てる対象の、イベントに添える）。 */
    public void paste(HtmlNode target, String s, DataTransfer from) {
        changed(history.perform(editor(target).insertion(target, s, "insertFromPaste", null, from)));
    }

    /**
     * 編集を 1 つの操作として行う（ドラッグの移動・ドロップ）。取り消したときに戻るのは、始める前にフォーカスのあった編集の対象（無ければ {@code target}）の選択。
     * 変わったか。
     */
    public boolean edit(HtmlNode target, BooleanSupplier body) {
        HtmlNode focused = view.interactionState().focusedNode(), from = isEditableTarget(focused) ? focused : target;
        return changed(history.record(() -> editor(from).selected(from), body));
    }

    /**
     * 頁へ聞き終えた {@code edits} を、今の操作（{@link #edit} の中）で続けて行う。間に頁のコードは動かない。前の編集のせいで後の編集が行えなければ（文字が消えて、
     * 落とす先が見えなくなった）、行った分を元に戻す。全て行ったか。
     */
    public boolean make(List<TargetEditor.Edit> edits) {
        EditHistory.Unit unit = history.unit();
        int steps = unit.size();
        TargetEditor.Selected before = edits.getFirst().selected();
        for (TargetEditor.Edit e : edits) {
            if (e.make()) continue;
            if (unit.size() > steps && history.takeBack(unit, steps)) editor(before.target()).select(before);
            return false;
        }
        history.resume();
        return true;
    }

    /**
     * 今 戻せる最も新しい操作を取り消す（{@code redo} なら、取り消した操作をやり直す）。履歴はビューに 1 本なので、別の欄の操作も新しい順に戻り、選択とフォーカスは
     * その欄へ移る。{@code beforeinput} は操作を始めた欄（もう書き込めなければ、変えた欄）へ、{@code input} はそこと、操作の変えた全ての欄へ送る（どれも
     * Chrome と同じ）。
     */
    private boolean travel(boolean redo) {
        history.pause();
        EditHistory.Unit unit = history.next(redo);
        if (unit == null) return false;
        String type = redo ? "historyRedo" : "historyUndo";
        HtmlNode start = unit.place(false).target(), asked = writable(start) ? start : unit.targets().getFirst();
        if (!editor(asked).allows(asked, type) || !writable(asked) || history.next(redo) != unit) return false; // 受け手が止めたか、戻せなくした
        history.apply(unit, redo);
        TargetEditor.Selected to = unit.place(redo);
        HtmlNode at = to.target();
        if (view.inputState().events.shows(at) && isEditableTarget(at) && UiFocus.isMouseFocusable(at)) { // 外した・禁じた対象へは戻らない
            if (at != view.interactionState().focusedNode()) refocus.accept(at);
            if (at == view.interactionState().focusedNode()) editor(at).select(to); // フォーカスの受け手が、移すか外すかした
        }
        Set<HtmlNode> told = new LinkedHashSet<>(List.of(asked));
        told.addAll(unit.targets());
        for (HtmlNode t : told) if (writable(t)) editor(t).sendInput(t, type);
        return true;
    }

    /** キャレットを {@code index} へ置く（{@code extend} なら選択を広げる。入力欄用）。 */
    public void placeCaret(HtmlNode field, int index, boolean extend) {
        if (!isTextField(field)) return;
        TextControls.select(field, extend ? state(field).anchor() : index, index);
        changed(true);
    }

    // ------------------------------------------------------------------
    // IME
    // ------------------------------------------------------------------

    /** 続いている変換の対象（途中でなければ null）。 */
    @Nullable
    public HtmlNode composing() {
        return composing == null ? null : composing.target();
    }

    /** 対象 {@code target} の続いている変換（無ければ、その種類の編集で始める。編集の対象でなければ null）。ほかの対象の変換は、そこで終わる。 */
    @Nullable
    private Composition composing(HtmlNode target) {
        if (composing != null && composing.target() == target) return composing;
        compositionLeave();
        if (!isEditableTarget(target)) return null;
        return composing = isTextField(target) ? new FieldComposition(fields, target) : new HostComposition(hosts, target);
    }

    /** IME 未確定入力の開始（compositionstart）。変換を受ける対象は、呼び手（{@code ImeInput}）が決める。前の変換は、そこで終わる。 */
    public void compositionStart(HtmlNode target) {
        compositionLeave();
        Composition c = composing(target);
        if (c == null) return;
        c.start();
        composed(target);
    }

    /** IME 未確定文字列の更新（compositionupdate）。 */
    public void compositionUpdate(HtmlNode target, @Nullable String data, int cursor) {
        Composition c = composing(target);
        if (c == null) return;
        c.update(data != null ? data : "", cursor);
        composed(target);
    }

    private void composed(HtmlNode target) {
        if (composing != null) composing.show(true);
        if (target == view.interactionState().focusedNode()) syncFocus(target); // 受け手が移すか外すかしていれば、もう片付けてある
        if (target == current && isTextField(target)) fields.reveal(target);
        version++;
    }

    /** IME の確定または取り消し（compositionend）。確定文字列があれば反映する。 */
    public void compositionEnd(HtmlNode target, String data) {
        composing(target);
        Composition c = finish(); // 受け手がフォーカスを移しても、2 度は終えない
        if (c == null) return;
        c.end(data);
        changed(true);
    }

    /** 続いている変換を、今の未確定文字列のまま確定して終える（フォーカスが対象から離れる・次の変換が始まる）。 */
    public void compositionLeave() {
        Composition c = finish();
        if (c == null) return;
        c.leave();
        changed(true);
    }

    // ------------------------------------------------------------------
    // ポインタ（画面の座標。CSS px）
    // ------------------------------------------------------------------

    public void press(HtmlNode target, double x, double y) {
        if (!isEditableTarget(target)) return;
        int count = countClick(target, x, y);
        boolean placed = editor(target).press(target, x, y, count);
        if (placed) placed();
        dragField = placed && count == 1 ? target : null;
    }

    public void drag(double x, double y) {
        if (dragField != null) changed(editor(dragField).drag(dragField, x, y));
    }

    public void release() {
        dragField = null;
    }

    private int countClick(HtmlNode field, double x, double y) {
        double now = clickClock.getAsDouble();
        boolean chained = field == lastClickField && now - lastClickAt <= MULTI_CLICK_MS
                && Math.abs(x - lastClickX) <= MULTI_CLICK_PX && Math.abs(y - lastClickY) <= MULTI_CLICK_PX;
        clickCount = chained ? clickCount + 1 : 1;
        lastClickAt = now;
        lastClickX = x;
        lastClickY = y;
        lastClickField = field;
        return clickCount;
    }

    /** 画面の点の下の文字の位置。対象がシーンに無い・書体が無ければ -1。 */
    public int caretAt(HtmlNode target, double x, double y) {
        return isEditableTarget(target) ? editor(target).hit(target, x, y) : -1;
    }

    // ------------------------------------------------------------------
    // 重ね描き・IME 情報
    // ------------------------------------------------------------------

    /** 選択範囲・IME の未確定状態・キャレットを {@code out} へ足す（シーンの外の重ね描き）。 */
    public void overlay(OverlayOps out, HtmlNode target) {
        if (!isEditableTarget(target)) return;
        syncFocus(target);
        HtmlNode panel = PanelSpace.panelOf(target);
        if (panel != null) { // 板の絵の上に描く（BX-213J）
            SceneLocation at = view.locate(panel);
            if (at == null) return;
            out = out.inPanel(panel.nodeId(), at.x(), at.y());
        }
        int from = out.size();
        editor(target).overlay(out, target, blink.isVisible());
        out.carriedBy(target, target.nodeId(), from);
    }

    /** キャレットの矩形 {x, y, w, h}（画面の座標。IME の候補窓の位置）。無ければ null。 */
    public float[] caretRect(HtmlNode target) {
        float[] rect = isEditableTarget(target) ? editor(target).caret(target) : null, seen = PanelSpace.toScreen(view, target, rect);
        return seen != null ? seen : rect; // 視点の後ろの板: 位置は決まらないが、編集の状態は答える
    }

    /** 編集対象 {@code target} の {@link EditSnapshot}（{@code InputFacts} / {@code EditState} 用）。 */
    @Nullable
    public EditSnapshot snapshot(HtmlNode target) {
        float[] caret = caretRect(target);
        return caret == null ? null : editor(target).snapshot(target, caret);
    }
}
