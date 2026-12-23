package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.TextControlSelection;
import io.github.bulixengine.core.dom.node.TextControls;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.platform.window.Clipboard;
import io.github.bulixengine.platform.window.KeyCodes;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.DoubleSupplier;

/**
 * 1 つのビューのテキスト編集（{@code <input>} の文字の欄・{@code <textarea>}・{@code contenteditable} の編集の根）を
 * 1 つの経路で扱う部品（M4-3a・M6f-3E）。
 *
 * <p>入力欄は文字列の上の {@link TextEditing}、{@code contenteditable} は DOM の木の上の
 * {@link DomSelectionNav}・{@link DomMutations}・{@link DomCaretGeometry} を使い、キャレットの点滅（{@link CaretBlink}）・
 * 取り消し／やり直し（{@link EditHistory}）・多重クリックとドラッグ選択・クリップボード・IME の窓口は共通で持つ。</p>
 *
 * <p>状態は節をキーに弱参照で持つ。スレッドセーフではない（ビューの論理のスレッドだけが呼ぶ）。</p>
 */
public final class TextEditController {
    private static final int MULTI_CLICK_MS = 500;
    private static final double MULTI_CLICK_PX = 4;

    /** {@code InputFacts} / {@code EditState} へ渡す編集状態の写し。 */
    record EditSnapshot(int selectionStart, int selectionEnd, boolean backward, String composition,
                        int compositionCursor, float[] caret, String textBefore, String textAfter) {}

    private final EngineView view;
    private final FieldInput fields;
    private final Map<HtmlNode, TextEditing.State> states = new WeakHashMap<>();
    private final Map<HtmlNode, EditHistory> histories = new WeakHashMap<>();
    private final Map<HtmlNode, DomMutations.Composition> compositions = new WeakHashMap<>();
    private final CaretBlink blink;
    private Clipboard clipboard = Clipboard.inMemory();
    /** キャレット・選択・未確定文字列・値・点滅のどれかが変わるたびに増える。 */
    private int version;

    // 押下の数え（ダブル・トリプルクリック）とドラッグの選択
    private DoubleSupplier clickClock;
    private HtmlNode dragField;
    private HtmlNode lastClickField;
    private double lastClickAt;
    private double lastClickX, lastClickY;
    private int clickCount;
    private final float[] desiredX = {Float.NaN};

    TextEditController(EngineView view, FieldInput fields) {
        this.view = view;
        this.fields = fields;
        this.clickClock = () -> view.clock().now();
        this.blink = new CaretBlink(view, () -> version++);
    }

    /** この欄がフォームの文字入力欄（{@code <input>} の文字の種類・{@code <textarea>}）か。 */
    public static boolean isTextField(HtmlNode node) {
        return node != null && node.definition().textEntry();
    }

    /** 編集の対象（フォームの文字入力欄または {@code contenteditable} の編集の根）か。 */
    public static boolean isEditableTarget(HtmlNode node) {
        return isTextField(node) || EditableDom.isEditingHost(node);
    }

    /** 欄の値（{@code value} 属性。無ければ空）。 */
    public static String valueOf(HtmlNode field) {
        return field.getAttributeOr("value", "");
    }

    /** 欄の編集の状態（無ければ値の末尾にキャレットを置いて作る）。 */
    public TextEditing.State state(HtmlNode field) {
        TextControlSelection selection = TextControls.selection(field); // 選択は要素が持つ（値の範囲に収めて返る）
        return states.computeIfAbsent(field, f -> new TextEditing.State(selection));
    }

    private EditHistory history(HtmlNode target) {
        return histories.computeIfAbsent(target, t -> new EditHistory());
    }

    EditHistory historyOf(HtmlNode target) {
        return history(target);
    }

    /** 入力欄の {@code index} へ文字列を挿入する（{@code beforeinput} → 履歴 → 値 → {@code input}。M6f-3F）。 */
    boolean insertAt(HtmlNode field, int index, String text, String inputType) {
        if (!isTextField(field) || text == null || text.isEmpty()) return false;
        if (field.hasAttribute("readonly") || field.hasAttribute("disabled")) return false;
        String prevVal = valueOf(field);
        TextEditing.State st = state(field);
        int prevAnchor = st.anchor(), prevCaret = st.caret();
        int at = Math.max(0, Math.min(index, prevVal.length()));
        String inserted = field.is(ElementRole.TEXTAREA) ? text.replace("\r\n", "\n").replace('\r', '\n')
                : text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
        String next = prevVal.substring(0, at) + inserted + prevVal.substring(at);
        int end = at + inserted.length();
        if (!replaceValue(field, next, inserted, inputType, end, end)) return false;
        history(field).recordBefore(new EditHistory.ValueEntry(prevVal, prevAnchor, prevCaret));
        afterMutation(field);
        return true;
    }

    /** 入力欄の {@code start..end} を削除する（{@code beforeinput} → 履歴 → 値 → {@code input}。M6f-3F）。 */
    boolean deleteRange(HtmlNode field, int start, int end, String inputType) {
        if (!isTextField(field)) return false;
        if (field.hasAttribute("readonly") || field.hasAttribute("disabled")) return false;
        String prevVal = valueOf(field);
        int s = Math.max(0, Math.min(Math.min(start, end), prevVal.length()));
        int e = Math.max(0, Math.min(Math.max(start, end), prevVal.length()));
        if (s == e) return false;
        TextEditing.State st = state(field);
        int prevAnchor = st.anchor(), prevCaret = st.caret();
        String next = prevVal.substring(0, s) + prevVal.substring(e);
        if (!replaceValue(field, next, null, inputType, s, s)) return false;
        history(field).recordBefore(new EditHistory.ValueEntry(prevVal, prevAnchor, prevCaret));
        afterMutation(field);
        return true;
    }

    /** contenteditable の変更後に点滅・版を更新する。 */
    void notifyMutation(HtmlNode target) {
        afterMutation(target);
    }

    private DomMutations.Composition composition(HtmlNode host) {
        return compositions.computeIfAbsent(host, h -> new DomMutations.Composition());
    }

    /** 編集の状態が変わった回数（描き直しの合図）。 */
    public int version() {
        return version;
    }

    /** クリップボード（ホストの接続。null なら部品の中だけのクリップボード）。 */
    public void clipboard(Clipboard clipboard) {
        this.clipboard = clipboard != null ? clipboard : Clipboard.inMemory();
    }

    /** 連続した押下を数える時計（テストは手で進める時計を渡す）。 */
    public void clickClock(DoubleSupplier clock) {
        this.clickClock = clock != null ? clock : () -> view.clock().now();
    }

    /** 全ての編集状態・履歴・点滅タイマーを捨てる（文書を入れ替えたとき）。 */
    public void clear() {
        blink.stop();
        states.clear();
        histories.clear();
        compositions.clear();
        dragField = lastClickField = null;
        clickCount = 0;
        desiredX[0] = Float.NaN;
        version++;
    }

    /** 現在のフォーカス先に合わせて点滅と初期選択を整える（JS が既に置いた選択は上書きしない）。 */
    void syncFocus(@Nullable HtmlNode focused) {
        if (!isEditableTarget(focused)) {
            blink.stop();
            return;
        }
        if (isTextField(focused)) {
            TextEditing.State st = state(focused);
            boolean shouldBlink = !st.hasSelection() && !st.isComposing()
                    && !focused.hasAttribute("readonly") && !focused.hasAttribute("disabled");
            blink.sync(focused, shouldBlink);
            return;
        }
        // contenteditable の編集の根
        HtmlSelection sel = DomSelectionNav.selectionInside(focused);
        if (sel == null && focused.getOwnerDocument() instanceof HtmlDocument doc) {
            DomSelectionNav.DomPoint init = DomSelectionNav.initialPoint(focused);
            sel = (HtmlSelection) doc.getSelection();
            sel.collapse(init.node(), init.offset());
            doc.takeSelectionChange(); // 今描いている重ね描きに入る
        }
        DomMutations.Composition comp = compositions.get(focused);
        boolean shouldBlink = sel != null && sel.isCollapsed() && (comp == null || !comp.active());
        blink.sync(focused, shouldBlink);
    }

    // ------------------------------------------------------------------
    // 値の変更
    // ------------------------------------------------------------------

    /** 文字列 {@code s} を打つ（文字の入力・IME の確定・ホストの挿入）。入ったか。 */
    public boolean type(HtmlNode target, String s) {
        if (s == null || s.isEmpty() || !isEditableTarget(target)) return false;
        if (isTextField(target)) {
            boolean ok = apply(target, TextEditing.type(state(target), valueOf(target), s));
            if (ok) afterMutation(target);
            return ok;
        }
        boolean ok = DomMutations.insertText(target, history(target), s);
        if (ok) afterMutation(target);
        return ok;
    }

    /** 文字の入力（Unicode のコードポイント）。制御文字は入れない。入ったか。 */
    public boolean typeCodePoint(HtmlNode target, int codePoint) {
        if (codePoint < 0x20 || codePoint == 0x7F) return false;
        return type(target, new String(Character.toChars(codePoint)));
    }

    /**
     * 編集のキー（矢印・Home / End・Backspace / Delete・Enter（textarea / contenteditable）・Ctrl+A / C / X / V / Z / Y）。
     */
    public boolean key(HtmlNode target, int key, int mods) {
        if (!isEditableTarget(target)) return false;
        boolean ctrl = (mods & (KeyCodes.MOD_CONTROL | KeyCodes.MOD_SUPER)) != 0;
        boolean shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        if (ctrl && key == 'Z') {
            boolean ok = shift ? redo(target) : undo(target);
            if (ok) afterMutation(target);
            return true;
        }
        if (ctrl && key == 'Y') {
            boolean ok = redo(target);
            if (ok) afterMutation(target);
            return true;
        }
        if (isTextField(target)) {
            boolean ok = apply(target, TextEditing.key(state(target).detached(), valueOf(target), key, mods,
                    target.is(ElementRole.TEXTAREA), clipboard));
            if (ok) afterMutation(target);
            return ok;
        }
        boolean ok = DomMutations.handleKey(view, target, history(target), clipboard, key, mods, desiredX);
        if (ok) afterMutation(target);
        return ok;
    }

    private boolean undo(HtmlNode target) {
        EditHistory h = history(target);
        if (!h.canUndo()) return false;
        if (isTextField(target)) {
            if (target.hasAttribute("readonly") || target.hasAttribute("disabled")) return false;
            TextEditing.State st = state(target);
            String curVal = valueOf(target);
            EditHistory.Entry e = h.peekUndo();
            if (!(e instanceof EditHistory.ValueEntry v)) return false;
            EditHistory.ValueEntry current = new EditHistory.ValueEntry(curVal, st.anchor(), st.caret());
            if (!replaceValue(target, v.value(), null, "historyUndo", v.anchor(), v.caret())) return false;
            h.undo(current);
            return true;
        }
        return DomMutations.undo(target, h);
    }

    private boolean redo(HtmlNode target) {
        EditHistory h = history(target);
        if (!h.canRedo()) return false;
        if (isTextField(target)) {
            if (target.hasAttribute("readonly") || target.hasAttribute("disabled")) return false;
            TextEditing.State st = state(target);
            String curVal = valueOf(target);
            EditHistory.Entry e = h.peekRedo();
            if (!(e instanceof EditHistory.ValueEntry v)) return false;
            EditHistory.ValueEntry current = new EditHistory.ValueEntry(curVal, st.anchor(), st.caret());
            if (!replaceValue(target, v.value(), null, "historyRedo", v.anchor(), v.caret())) return false;
            h.redo(current);
            return true;
        }
        return DomMutations.redo(target, h);
    }

    /** キャレットを {@code index} へ置く（{@code extend} なら選択を広げる。入力欄用）。 */
    public void placeCaret(HtmlNode field, int index, boolean extend) {
        if (!isTextField(field)) return;
        TextControls.select(field, extend ? state(field).anchor() : index, index);
        afterMutation(field);
    }

    /** 編集の結果を反映する。値が変わるなら {@code beforeinput} が通ってからキャレットを動かす。 */
    private boolean apply(HtmlNode field, TextEditing.Result r) {
        if (!r.handled()) return false;
        if (r.changed()) {
            TextEditing.State st = state(field);
            EditHistory.ValueEntry before = new EditHistory.ValueEntry(valueOf(field), st.anchor(), st.caret());
            if (!replaceValue(field, r.text(), r.data(), r.inputType(), r.anchor(), r.caret())) return false;
            history(field).recordBefore(before);
        } else {
            TextControls.select(field, r.anchor(), r.caret());
        }
        version++;
        return true;
    }

    /**
     * 値を {@code next} に、選択を {@code anchor}〜{@code caret} に替える（{@code beforeinput} が通ったとき）。どちらも {@code input} を送る前に
     * 済ませ、受け手が値や選択を直せばそれが残る（M6f-10）。
     */
    private boolean replaceValue(HtmlNode field, String next, String data, String inputType, int anchor, int caret) {
        if (field.hasAttribute("readonly") || field.hasAttribute("disabled")) return false;
        if (!fields.beginTextEdit(field.key(), data, inputType)) return false;
        fields.commitTextEdit(field, next, data, inputType, () -> TextControls.select(field, anchor, caret));
        return true;
    }

    private void afterMutation(HtmlNode target) {
        syncFocus(view.interactionState().focusedNode() == target ? target : view.interactionState().focusedNode());
        blink.resetVisible();
        version++;
    }

    // ------------------------------------------------------------------
    // IME
    // ------------------------------------------------------------------

    /** IME 未確定入力の開始（compositionstart）。 */
    public void compositionStart(HtmlNode target) {
        if (!isEditableTarget(target)) return;
        if (isTextField(target)) {
            state(target).startComposition();
            target.dispatchEvent(CoreEvent.composition("compositionstart", ""));
        } else {
            DomMutations.compositionStart(target, composition(target));
        }
        syncFocus(target);
        version++;
    }

    /** IME 未確定文字列の更新（compositionupdate）。 */
    public void compositionUpdate(HtmlNode target, String data, int cursor) {
        if (!isEditableTarget(target)) return;
        if (isTextField(target)) {
            TextEditing.State st = state(target);
            if (!st.isComposing()) st.startComposition();
            st.updateComposition(data, cursor);
            target.dispatchEvent(CoreEvent.composition("compositionupdate", st.compositionText));
        } else {
            DomMutations.compositionUpdate(target, composition(target), data, cursor);
        }
        syncFocus(target);
        version++;
    }

    /** IME の確定または取り消し（compositionend）。確定文字列があれば反映する。 */
    public void compositionEnd(HtmlNode target, String data) {
        if (!isEditableTarget(target)) return;
        if (isTextField(target)) {
            TextEditing.State st = state(target);
            String committed = data != null ? data : st.endComposition();
            st.endComposition();
            target.dispatchEvent(CoreEvent.composition("compositionend", committed));
            if (committed != null && !committed.isEmpty()) apply(target, TextEditing.type(st, valueOf(target), committed));
        } else {
            DomMutations.compositionEnd(target, history(target), composition(target), data);
        }
        afterMutation(target);
    }

    // ------------------------------------------------------------------
    // ポインタ（画面の座標。CSS px）
    // ------------------------------------------------------------------

    public void press(HtmlNode target, double x, double y) {
        if (!isEditableTarget(target)) return;
        int count = countClick(target, x, y);
        dragField = null;
        desiredX[0] = Float.NaN;
        if (isTextField(target)) {
            int at = caretAt(target, x, y);
            if (at < 0) return;
            String text = valueOf(target);
            int[] range = {at, at};
            if (count == 2) range = TextEditing.wordRange(text, at);
            else if (count >= 3) range = target.is(ElementRole.TEXTAREA) ? TextEditing.lineRange(text, at) : new int[]{0, text.length()};
            else dragField = target;
            TextControls.select(target, range[0], range[1]);
            afterMutation(target);
            return;
        }
        if (!(target.getOwnerDocument() instanceof HtmlDocument doc)) return;
        DomSelectionNav.DomPoint pt = DomCaretGeometry.pointToDom(view, target, x, y);
        if (pt == null) return;
        HtmlSelection sel = (HtmlSelection) doc.getSelection();
        if (count == 2) {
            EditText flat = EditText.of(target);
            int[] w = flat.wordRange(flat.offsetOf(pt));
            DomSelectionNav.DomPoint from = flat.pointAt(w[0], false), to = flat.caretAt(w[1]);
            sel.setBaseAndExtent(from.node(), from.offset(), to.node(), to.offset());
        } else if (count >= 3) {
            DomSelectionNav.DomPoint[] b = DomSelectionNav.blockRange(target, pt);
            sel.setBaseAndExtent(b[0].node(), b[0].offset(), b[1].node(), b[1].offset());
        } else {
            sel.collapse(pt.node(), pt.offset());
            dragField = target;
        }
        afterMutation(target);
    }

    public void drag(double x, double y) {
        if (dragField == null) return;
        if (isTextField(dragField)) {
            int at = caretAt(dragField, x, y);
            TextEditing.State st = state(dragField);
            if (at >= 0 && at != st.caret()) {
                TextControls.select(dragField, st.anchor(), at);
                afterMutation(dragField);
            }
            return;
        }
        if (!(dragField.getOwnerDocument() instanceof HtmlDocument doc)) return;
        DomSelectionNav.DomPoint pt = DomCaretGeometry.pointToDom(view, dragField, x, y);
        if (pt == null) return;
        HtmlSelection sel = (HtmlSelection) doc.getSelection();
        if (sel.getRangeCount() == 0) sel.collapse(pt.node(), pt.offset());
        else sel.extend(pt.node(), pt.offset());
        afterMutation(dragField);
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

    /** 画面の点の下の文字の位置。欄がシーンに無い・書体が無ければ -1。 */
    public int caretAt(HtmlNode field, double x, double y) {
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = loc != null ? TextFieldOverlay.face(fonts(), loc) : null;
        double[] at = face == null ? null : PanelSpace.toLayout(view, field, x, y);
        return at == null ? -1 : TextFieldOverlay.caretAt(loc, face, valueOf(field), field.is(ElementRole.TEXTAREA), at[0], at[1]);
    }

    // ------------------------------------------------------------------
    // 重ね描き・IME 情報
    // ------------------------------------------------------------------

    /** 選択範囲・IME の未確定状態・キャレットを {@code out} へ足す（シーンの外の重ね描き）。 */
    public void overlay(OverlayOps out, HtmlNode target) {
        if (!isEditableTarget(target)) return;
        syncFocus(target);
        HtmlNode panel = PanelSpace.panelOf(target);
        if (panel != null) { // 板の絵の上に描く（P6c）
            SceneLocation at = view.locate(panel);
            if (at == null) return;
            out = out.inPanel(panel.nodeId(), at.x(), at.y());
        }
        if (isTextField(target)) {
            SceneLocation loc = view.locate(target);
            OutlineFontFace face = loc != null ? TextFieldOverlay.face(fonts(), loc) : null;
            if (face == null) return;
            TextFieldOverlay.build(out, target.key(), loc, face, valueOf(target), target.is(ElementRole.TEXTAREA),
                    state(target), blink.isVisible());
            return;
        }
        HtmlSelection sel = DomSelectionNav.selectionInside(target);
        DomMutations.Composition comp = compositions.get(target);
        HtmlNode compNode = comp != null && comp.active() ? comp.textNode : null;
        int cs = comp != null ? comp.start : 0, ce = comp != null ? comp.end : 0;
        DomCaretGeometry.buildOverlay(out, view, target, sel, compNode, cs, ce, blink.isVisible());
    }

    /** キャレットの矩形 {x, y, w, h}（画面の座標。IME の候補窓の位置）。無ければ null。 */
    public float[] caretRect(HtmlNode target) {
        float[] rect = layoutCaret(target), seen = PanelSpace.toScreen(view, target, rect);
        return seen != null ? seen : rect; // 視点の後ろの板: 位置は決まらないが、編集の状態は答える
    }

    private float[] layoutCaret(HtmlNode target) {
        if (!isEditableTarget(target)) return null;
        if (isTextField(target)) {
            SceneLocation loc = view.locate(target);
            OutlineFontFace face = loc != null ? TextFieldOverlay.face(fonts(), loc) : null;
            if (face != null) {
                OverlayOps out = new OverlayOps();
                TextFieldOverlay.build(out, target.key(), loc, face, valueOf(target), target.is(ElementRole.TEXTAREA),
                        state(target), true);
                float[] caret = OverlayOps.boundsOf(out.build(), target.key() + "_caret");
                if (caret != null) return caret;
            }
            return loc == null ? null
                    : new float[]{loc.x() + loc.bL() + 4f, loc.y() + loc.bT() + 4f, 1f, Math.max(1f, loc.h() - loc.bT() - loc.bB() - 8f)};
        }
        HtmlSelection sel = DomSelectionNav.selectionInside(target);
        if (sel != null) {
            DomSelectionNav.DomPoint focus = DomSelectionNav.focusPoint(sel);
            return DomCaretGeometry.caretRect(view, target, focus.node(), focus.offset());
        }
        DomSelectionNav.DomPoint init = DomSelectionNav.initialPoint(target);
        return DomCaretGeometry.caretRect(view, target, init.node(), init.offset());
    }

    /** 編集対象 {@code target} の {@link EditSnapshot}（{@code InputFacts} / {@code EditState} 用）。 */
    @Nullable
    EditSnapshot snapshot(HtmlNode target) {
        float[] caret = caretRect(target);
        if (caret == null) return null;
        if (isTextField(target)) {
            TextEditing.State s = state(target);
            String val = valueOf(target);
            int start = s.start(), end = s.end();
            boolean back = s.caret() < s.anchor();
            String comp = s.isComposing() && s.compositionText != null ? s.compositionText : "";
            int cursor = Math.max(0, Math.min(s.compositionCursor, comp.length()));
            String before = val.substring(Math.max(0, start - DomSelectionNav.SURROUNDING_LIMIT), start);
            String after = val.substring(end, Math.min(val.length(), end + DomSelectionNav.SURROUNDING_LIMIT));
            return new EditSnapshot(start, end, back, comp, cursor, caret, before, after);
        }
        HtmlSelection sel = DomSelectionNav.selectionInside(target);
        EditText flat = EditText.of(target);
        int anchor = sel == null ? 0 : flat.offsetOf(DomSelectionNav.anchorPoint(sel));
        int focus = sel == null ? 0 : flat.offsetOf(DomSelectionNav.focusPoint(sel));
        int start = Math.min(anchor, focus), end = Math.max(anchor, focus);
        String text = flat.text();
        DomMutations.Composition comp = compositions.get(target);
        String compText = comp != null && comp.active() ? comp.text : "";
        int compCursor = comp != null && comp.active() ? Math.max(0, Math.min(comp.cursor, compText.length())) : 0;
        return new EditSnapshot(start, end, focus < anchor, compText, compCursor, caret,
                text.substring(Math.max(0, start - DomSelectionNav.SURROUNDING_LIMIT), start),
                text.substring(end, Math.min(text.length(), end + DomSelectionNav.SURROUNDING_LIMIT)));
    }

    private FontResolver fonts() {
        return view.host().fontResolver();
    }
}
