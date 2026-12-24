package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.EditHistory.Selected;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.TextControls;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import io.github.bulixengine.platform.window.Clipboard;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * 入力欄（{@code <input>} の文字の種類と {@code <textarea>}）の編集。規則は {@link TextEditing}（値の文字列の上の計算）が、値の書き込みとイベントは
 * {@link FieldInput} が持ち、ここは両者と履歴をつなぐ。選択は要素が持つ（{@link TextControls}）。
 */
final class FieldEditor implements TargetEditor {
    private final EngineView view;
    private final FieldInput fields;
    private final EditHistory history;
    /** 欄ごとの変換の状態（未確定文字列は確定するまで値に入れず、重ね描きだけに出す）。 */
    private final Map<HtmlNode, TextEditing.State> states = new WeakHashMap<>();

    FieldEditor(EngineView view, FieldInput fields, EditHistory history) {
        this.view = view;
        this.fields = fields;
        this.history = history;
    }

    /** 欄の編集の状態（無ければ値の末尾にキャレットを置いて作る）。 */
    TextEditing.State state(HtmlNode field) {
        var selection = TextControls.selection(field); // 選択は要素が持つ（値の範囲に収めて返る）
        return states.computeIfAbsent(field, f -> new TextEditing.State(selection));
    }

    void clear() {
        states.clear();
    }

    private static boolean multiline(HtmlNode field) {
        return field.is(ElementRole.TEXTAREA);
    }

    // ---- 編集 ----

    @Override
    public boolean type(HtmlNode field, String s) {
        return apply(field, TextEditing.type(state(field), TextControls.value(field), s));
    }

    @Override
    public boolean key(HtmlNode field, int key, int mods, Clipboard clipboard) {
        return apply(field, TextEditing.key(state(field).detached(), TextControls.value(field), key, mods, multiline(field), clipboard));
    }

    @Override
    public boolean insert(HtmlNode field, int at, String s, String inputType) {
        String lines = s.replace("\r\n", "\n").replace('\r', '\n'), text = multiline(field) ? lines : lines.replace('\n', ' '), was = TextControls.value(field);
        int from = Math.clamp(at, 0, was.length()), end = from + text.length();
        return !text.isEmpty() && replace(field, was.substring(0, from) + text + was.substring(from), text, inputType, from, end);
    }

    @Override
    public boolean delete(HtmlNode field, int from, int to, String inputType) {
        String was = TextControls.value(field);
        int s = Math.clamp(from, 0, was.length()), e = Math.clamp(to, s, was.length());
        return s < e && replace(field, was.substring(0, s) + was.substring(e), null, inputType, s, s);
    }

    /** {@code readonly}・{@code disabled} の欄は、選択とコピーだけ。 */
    @Override
    public boolean writable(HtmlNode field) {
        return !field.hasAttribute("readonly") && !field.hasAttribute("disabled");
    }

    @Override
    public int length(HtmlNode field) {
        return TextControls.value(field).length();
    }

    /** 編集の結果を反映する。値が変わるなら {@code beforeinput} が通ってからキャレットを動かす。 */
    private boolean apply(HtmlNode field, TextEditing.Result r) {
        if (!r.handled()) return false;
        if (r.changed()) return replace(field, r.text(), r.data(), r.inputType(), r.anchor(), r.caret());
        TextControls.select(field, r.anchor(), r.caret());
        return true;
    }

    /**
     * 値を {@code next} に、選択を {@code anchor}〜{@code caret} に替える（{@code beforeinput} が通ったとき）。どちらも {@code input} を送る前に
     * 済ませ、受け手が値や選択を直せばそれが残る（M6f-10）。
     */
    private boolean replace(HtmlNode field, String next, @Nullable String data, String inputType, int anchor, int caret) {
        if (!writable(field) || !fields.beginTextEdit(field.key(), data, inputType)) return false;
        return history.record(() -> selected(field), () -> {
            String was = TextControls.value(field);
            fields.commitTextEdit(field, next, data, inputType, () -> {
                TextControls.select(field, anchor, caret);
                if (!was.equals(next)) history.unit().add(EditHistory.Valued.of(fields, field, was, next));
                history.unit().after(selected(field));
            });
            return true;
        });
    }

    // ---- IME ----

    @Override
    public void compositionStart(HtmlNode field) {
        state(field).startComposition();
        field.dispatchEvent(CoreEvent.composition("compositionstart", ""));
    }

    @Override
    public void compositionUpdate(HtmlNode field, @Nullable String data, int cursor) {
        TextEditing.State st = state(field);
        if (!st.isComposing()) st.startComposition();
        st.updateComposition(data, cursor);
        field.dispatchEvent(CoreEvent.composition("compositionupdate", st.compositionText));
    }

    @Override
    public void compositionEnd(HtmlNode field, @Nullable String data) {
        TextEditing.State st = state(field);
        String composed = st.endComposition(), committed = data != null ? data : composed;
        field.dispatchEvent(CoreEvent.composition("compositionend", committed));
        if (!committed.isEmpty()) apply(field, TextEditing.type(st, TextControls.value(field), committed));
    }

    // ---- ポインタ ----

    @Override
    public int hit(HtmlNode field, double x, double y) {
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = face(loc);
        double[] at = face == null ? null : PanelSpace.toLayout(view, field, x, y);
        return at == null ? -1 : TextFieldOverlay.caretAt(loc, face, TextControls.value(field), multiline(field), at[0], at[1]);
    }

    @Override
    public boolean press(HtmlNode field, double x, double y, int count) {
        int at = hit(field, x, y);
        if (at < 0) return false;
        String text = TextControls.value(field);
        int[] r = count == 1 ? new int[] {at, at} : count == 2 ? TextEditing.wordRange(text, at)
                : multiline(field) ? TextEditing.lineRange(text, at) : new int[] {0, text.length()};
        TextControls.select(field, r[0], r[1]);
        return true;
    }

    @Override
    public boolean drag(HtmlNode field, double x, double y) {
        int at = hit(field, x, y);
        if (at < 0 || at == state(field).caret()) return false;
        TextControls.select(field, state(field).anchor(), at);
        return true;
    }

    @Override
    @Nullable
    public SourceSelection selectionAt(HtmlNode field, double x, double y) {
        TextEditing.State st = state(field);
        int at = st.hasSelection() ? hit(field, x, y) : -1;
        return at < st.start() || at > st.end() ? null
                : new SourceSelection(st.selected(TextControls.value(field)), field, st.start(), st.end());
    }

    // ---- 取り消し・やり直し ----

    @Override
    public Selected selected(HtmlNode field) {
        TextEditing.State st = state(field);
        return new Selected(field, new DomPoint(field, st.anchor()), new DomPoint(field, st.caret()));
    }

    @Override
    public boolean allows(HtmlNode field, String inputType) {
        return fields.beginTextEdit(field.key(), null, inputType);
    }

    @Override
    public void select(Selected to) {
        TextControls.select(to.target(), to.anchor().offset(), to.focus().offset());
    }

    @Override
    public void sendInput(HtmlNode field, String inputType) {
        field.dispatchEvent(CoreEvent.input("input", null, false, inputType));
    }

    // ---- 描画と状態 ----

    @Override
    public boolean focus(HtmlNode field) {
        TextEditing.State st = state(field);
        return !st.hasSelection() && !st.isComposing() && writable(field);
    }

    @Override
    public void overlay(OverlayOps out, HtmlNode field, boolean caret) {
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = face(loc);
        if (face != null) TextFieldOverlay.build(out, field.key(), loc, face, TextControls.value(field), multiline(field), state(field), caret);
    }

    /** 重ね描きのキャレットの矩形（書体が無ければ、欄の内側の左端）。 */
    @Override
    public float @Nullable [] caret(HtmlNode field) {
        SceneLocation loc = view.locate(field);
        if (loc == null) return null;
        OverlayOps out = new OverlayOps();
        overlay(out, field, true);
        float[] caret = OverlayOps.boundsOf(out.build(), field.key() + "_caret");
        return caret != null ? caret
                : new float[] {loc.x() + loc.bL() + 4f, loc.y() + loc.bT() + 4f, 1f, Math.max(1f, loc.h() - loc.bT() - loc.bB() - 8f)};
    }

    @Override
    public EditSnapshot snapshot(HtmlNode field, float[] caret) {
        TextEditing.State st = state(field);
        String value = TextControls.value(field), composed = st.isComposing() ? st.compositionText : "";
        int start = st.start(), end = st.end(), n = EditSnapshot.AROUND;
        return new EditSnapshot(start, end, st.caret() < st.anchor(), composed, Math.clamp(st.compositionCursor, 0, composed.length()), caret,
                value.substring(Math.max(0, start - n), start), value.substring(end, Math.min(value.length(), end + n)));
    }

    @Nullable
    private OutlineFontFace face(@Nullable SceneLocation loc) {
        return loc == null ? null : TextFieldOverlay.face(view.host().fontResolver(), loc);
    }
}
