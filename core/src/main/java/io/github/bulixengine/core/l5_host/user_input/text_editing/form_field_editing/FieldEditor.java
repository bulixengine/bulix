package io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.Composition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditHistory;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditSnapshot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditReader;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.TextFieldOverlay;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Selected;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.MaskedText;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControlSelection;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import io.github.bulixengine.api.input.KeyCodes;
import io.github.bulixengine.api.transfer.DataTransfer;
import org.jetbrains.annotations.Nullable;

import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 入力欄（{@code <input>} の文字の種類と {@code <textarea>}）の編集。規則は {@link TextEditing}（値の文字列の上の計算）が、値の書き込みとイベントは
 * {@link FieldInput} が持ち、ここは両者と履歴をつなぐ。選択は要素が持つ（{@link TextControls}）。字の場所は、1 行の欄なら {@link TextFieldOverlay}、
 * {@code <textarea>} なら組んだ行（{@link AreaLines}）が答える。値を伏せる欄（{@link #secret}）は、見えている伏せ字（{@link MaskedText}）の上で場所を決め、
 * ホストへは値の文字を渡さない（BX-410）。
 */
public final class FieldEditor implements TargetEditor {
    /** 点から決めた文字の位置と、その時の値。値が替われば位置には意味が無くなり、先頭に入る（Chrome と同じ）。 */
    private static final class At implements Place {
        private final HtmlNode field;
        private String value;
        private int index;

        At(HtmlNode field, int index) {
            this.field = field;
            move(index);
        }

        /** 今の値の {@code index} へ。 */
        void move(int index) {
            this.value = TextControls.value(field);
            this.index = index;
        }

        @Override
        public boolean stands() {
            return TextControls.value(field).equals(value);
        }

        int now() {
            return stands() ? index : 0;
        }
    }

    /** 欄の選択から取った文字と、その範囲。値の中の文字に実体は無いので、同じ範囲に同じ文字があれば、取った物のまま（範囲の外は替わっていてよい。Chrome と同じ）。 */
    private record FieldTaken(FieldEditor editor, HtmlNode owner, int start, int end, String text) implements Taken {
        @Override
        public boolean stands() {
            TextEditing.State st = editor.state(owner);
            return st.start() == start && st.end() == end && st.selected(TextControls.value(owner)).equals(text);
        }
    }

    /** 編集 1 つ。結果 {@code aim} は行う時に求め直す（{@code beforeinput} の受け手が値や選択を替えていれば、その後の所に行う）。 */
    private class FieldEdit implements Edit {
        final HtmlNode field;
        private final Supplier<TextEditing.Result> aim;
        /** 変えた後の選択へ動かす置き場所（無ければ null）。 */
        @Nullable
        private final At goal;
        private TextEditing.Result result;
        private boolean changed;

        FieldEdit(HtmlNode field, @Nullable At goal, Supplier<TextEditing.Result> aim) {
            this.field = field;
            this.goal = goal;
            this.aim = aim;
        }

        TextEditing.Result aim() {
            return aim.get();
        }

        @Override
        public boolean stands() {
            result = aim();
            return result.handled() && (!result.changed() || TargetEditor.writable(view, field));
        }

        @Override
        public boolean ask() {
            return stands() && (!result.changed() || fields.beginTextEdit(field, result.data(), result.inputType()));
        }

        /** 値の変わらない結果なら、選択だけを動かす。値も選択も {@code input} を送る前に書き、受け手が直せばそれが残る（BX-374）。 */
        @Override
        public boolean make() {
            if (!stands()) return false;
            String was = TextControls.value(field);
            changed = result.changed() && !was.equals(result.text());
            if (changed) fields.write(field, result.text());
            if (result.changed()) TextControls.edited(field, was, result.from(), result.from() + result.removed(was), result.inserted()); // 同じ文字を打っても、利用者が替えた
            select(result);
            if (goal != null) goal.move(result.caret());
            if (!changed) return true;
            history.unit().add(EditStep.Replaced.of(field, was, result.text()));
            history.unit().after(selected());
            return true;
        }

        void select(TextEditing.Result now) {
            TextControls.select(field, now.anchor(), now.caret());
        }

        @Override
        public void tell() {
            if (changed) fields.events().tell(field, CoreEvent.input("input", result.data(), false, result.inputType()));
        }

        @Override
        public Selected selected() {
            return FieldEditor.this.selected(field);
        }
    }

    /**
     * 変換の文字 {@code s} を、変換の決めた範囲 {@code range}（無ければ null で、何もしない）に替える編集。キャレットは、{@code follows}（範囲を渡す）が真なら入れた
     * 文字の後ろへ移り、でなければ頁の作った選択を、同じ文字を指したままにする。
     */
    private final class Commit extends FieldEdit {
        private final String s;
        private final Supplier<int[]> range;
        private final Predicate<int[]> follows;
        private boolean follow;

        Commit(HtmlNode field, String s, Supplier<int[]> range, Predicate<int[]> follows) {
            super(field, null, null);
            this.s = s;
            this.range = range;
            this.follows = follows;
        }

        @Override
        TextEditing.Result aim() {
            int[] at = range.get();
            if (at == null) return TextEditing.Result.IGNORED;
            TextEditing.Result r = TextEditing.replace(new TextEditing.State(new TextControlSelection(at[0], at[1], false)), TextControls.value(field), s, "insertText");
            follow = follows.test(at);
            return follow ? r : kept(r, at, state(field));
        }

        /** 今の選択 {@code st} を、範囲 {@code at} が入れた文字に替わった後の値の上へ移す。境目は、選んでいた側に付く。 */
        private static TextEditing.Result kept(TextEditing.Result r, int[] at, TextEditing.State st) {
            int end = at[0] + r.inserted().length(), d = end - at[1];
            int lo = st.start() >= at[1] ? st.start() + d : st.start() <= at[0] ? st.start() : end;
            int hi = !st.hasSelection() ? lo : st.end() <= at[0] ? st.end() : st.end() >= at[1] ? st.end() + d : end;
            return st.anchor() <= st.caret() ? r.select(lo, hi) : r.select(hi, lo);
        }

        @Override
        void select(TextEditing.Result now) {
            if (follow) super.select(now);
            else TextControls.shift(field, now.anchor(), now.caret());
        }
    }

    private final EngineView view;
    private final FieldInput fields;
    private final EditHistory history;
    /** 続いている変換（無ければ null）。 */
    private final Supplier<Composition> composing;
    private final AreaLines areas;

    public FieldEditor(EngineView view, FieldInput fields, EditReader reader, EditHistory history, Supplier<Composition> composing) {
        this.view = view;
        this.areas = new AreaLines(view, reader);
        this.fields = fields;
        this.history = history;
        this.composing = composing;
    }

    /** 欄の選択（要素が持つものを、値の範囲に収めて読む。初めてなら、キャレットは値の末尾）。 */
    public TextEditing.State state(HtmlNode field) {
        return new TextEditing.State(TextControls.selection(field));
    }

    private static boolean multiline(HtmlNode field) {
        return field.is(ElementRole.TEXTAREA);
    }

    private static boolean secret(HtmlNode field) {
        return field.definition().secret();
    }

    /** 外から来た文字列 {@code s} の、{@code field} に入る形（1 行の欄では、改行は空白になる）。文字の数は {@link TextEditing#lines} と同じ。 */
    static String fitted(HtmlNode field, String s) {
        String lines = TextEditing.lines(s);
        return multiline(field) ? lines : lines.replace('\n', ' ');
    }

    // ---- 編集 ----

    @Override
    public boolean type(HtmlNode field, String s) {
        return history.perform(new FieldEdit(field, null, () -> TextEditing.type(state(field), TextControls.value(field), s)));
    }

    @Override
    public boolean key(HtmlNode field, int key, int mods) {
        boolean multiline = multiline(field), extend = (mods & KeyCodes.MOD_SHIFT) != 0;
        int to = multiline && !((key == KeyCodes.HOME || key == KeyCodes.END) && TextEditing.byWord(mods)) ? areas.move(field, key) : -1;
        if (to >= 0) return history.perform(new FieldEdit(field, null, () -> TextEditing.moved(state(field).detached(), to, extend)));
        int along = multiline ? areas.logical(field, key) : key;
        return history.perform(new FieldEdit(field, null, () -> TextEditing.key(state(field).detached(), TextControls.value(field), along, mods, multiline, secret(field))));
    }

    @Override
    public Edit insertion(HtmlNode field, String s, String inputType, @Nullable Place at, DataTransfer from) {
        String text = fitted(field, s);
        return new FieldEdit(field, null, () -> {
            TextEditing.State where = at instanceof At a ? new TextEditing.State(a.now()) : state(field);
            TextEditing.Result r = TextEditing.replace(where, TextControls.value(field), text, inputType);
            return at == null ? r : r.select(r.caret() - text.length(), r.caret());
        });
    }

    @Override
    @Nullable
    public Taken take(HtmlNode field) {
        TextEditing.State st = state(field);
        return st.hasSelection() ? new FieldTaken(this, field, st.start(), st.end(), st.selected(TextControls.value(field))) : null;
    }

    @Override
    public Edit deletion(Taken taken, String inputType, @Nullable Place goal) {
        HtmlNode field = taken.owner();
        At place = goal instanceof At at ? at : null;
        return new FieldEdit(field, place, () -> {
            if (!taken.stands()) return TextEditing.Result.IGNORED;
            TextEditing.State st = state(field);
            int at = place != null ? place.now() : st.start(), to = at >= st.end() ? at - taken.text().length() : Math.min(at, st.start());
            return TextEditing.replace(st, TextControls.value(field), "", inputType).select(to, to);
        });
    }

    // ---- IME ----

    /** {@code field} で続いている変換（無ければ null）。 */
    @Nullable
    private Composition composing(HtmlNode field) {
        Composition c = composing.get();
        return c != null && c.target() == field ? c : null;
    }

    /** {@code c} が、まだ続いている変換か。 */
    boolean composes(Composition c) {
        return composing.get() == c;
    }

    boolean writable(HtmlNode field) {
        return TargetEditor.writable(view, field);
    }

    /** 変換のイベントを送る。続けてよいか。 */
    boolean tell(HtmlNode field, String type, String data) {
        return fields.events().send(field, CoreEvent.composition(type, data));
    }

    /** 変換の文字を値に入れる（{@link Commit}）。 */
    void commit(HtmlNode field, String s, Supplier<int[]> range, Predicate<int[]> follows) {
        history.perform(new Commit(field, s, range, follows));
    }

    /** 編集かキャレットの移動の後: {@code <textarea>} の中のスクロールを、キャレットが見える所まで動かす。 */
    public void reveal(HtmlNode field) {
        if (multiline(field)) areas.reveal(field, cursor(field));
    }

    /** 続いている変換の文字の中の、キャレットの位置。 */
    private int cursor(HtmlNode field) {
        Composition c = composing(field);
        return c == null ? 0 : c.cursor();
    }

    // ---- ポインタ ----

    @Override
    public int hit(HtmlNode field, double x, double y) {
        return hit(field, x, y, false);
    }

    /** 点に最も近い値の位置（{@code place} なら、そこへキャレットを置く）。 */
    private int hit(HtmlNode field, double x, double y, boolean place) {
        if (multiline(field)) return areas.hit(field, x, y, place);
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = face(loc);
        double[] at = face == null ? null : PanelSpace.toLayout(view, field, x, y);
        if (at == null) return -1;
        String value = TextControls.value(field);
        if (!secret(field)) return TextFieldOverlay.caretAt(loc, face, value, at[0]);
        MaskedText marks = MaskedText.of(value);
        return marks.index(TextFieldOverlay.caretAt(loc, face, marks.text(), at[0]));
    }

    @Override
    public boolean press(HtmlNode field, double x, double y, int count) {
        int at = hit(field, x, y, count == 1);
        if (at < 0) return false;
        String text = TextControls.value(field);
        int[] r = count == 1 ? new int[] {at, at} : count == 2 && !secret(field) ? TextEditing.wordRange(text, at)
                : multiline(field) ? TextEditing.lineRange(text, at) : new int[] {0, text.length()};
        TextControls.select(field, r[0], r[1]);
        return true;
    }

    @Override
    public boolean drag(HtmlNode field, double x, double y) {
        int at = hit(field, x, y, true);
        if (at < 0 || at == state(field).caret()) return false;
        TextControls.select(field, state(field).anchor(), at);
        return true;
    }

    @Override
    public boolean covers(HtmlNode field, double x, double y) {
        TextEditing.State st = state(field);
        int at = st.hasSelection() ? hit(field, x, y) : -1;
        return at >= 0 && at >= st.start() && at <= st.end();
    }

    @Override
    public Place placeAt(HtmlNode field, double x, double y) {
        int at = hit(field, x, y);
        return new At(field, at < 0 ? TextControls.value(field).length() : at);
    }

    // ---- 取り消し・やり直し ----

    @Override
    public Selected selected(HtmlNode field) {
        TextEditing.State st = state(field);
        return new Selected(field, new DomPoint(field, st.anchor()), new DomPoint(field, st.caret()));
    }

    @Override
    public boolean allows(HtmlNode field, String inputType) {
        return fields.beginTextEdit(field, null, inputType);
    }

    @Override
    public void select(Selected to) {
        TextControls.select(to.target(), to.anchor().offset(), to.focus().offset());
    }

    @Override
    public void sendInput(HtmlNode field, String inputType) {
        fields.events().tell(field, CoreEvent.input("input", null, false, inputType));
    }

    // ---- 描画と状態 ----

    @Override
    public boolean focus(HtmlNode field) {
        return !state(field).hasSelection() && composing(field) == null && writable(field);
    }

    @Override
    public void overlay(OverlayOps out, HtmlNode field, boolean caret) {
        if (multiline(field)) {
            areas.overlay(out, field, cursor(field), caret);
            return;
        }
        SceneLocation loc = view.locate(field);
        OutlineFontFace face = face(loc);
        if (face == null) return;
        String text = TextControls.value(field);
        TextEditing.State st = shown(field);
        if (secret(field)) {
            MaskedText marks = MaskedText.of(text);
            text = marks.text();
            st = masked(st, marks);
        }
        TextFieldOverlay.build(out, field.key(), loc, face, text, st, caret);
    }

    /** 重ね描きに出す選択と未確定の文字: 変換の文字は、頁がキャレットを移していても、入る所に出す。 */
    private TextEditing.State shown(HtmlNode field) {
        TextEditing.State st = state(field);
        Composition c = composing(field);
        if (c == null || c.text().isEmpty()) return st;
        int[] at = c.place();
        TextEditing.State out = at == null ? new TextEditing.State(st.caret()) // 入る所が無くなった: 続けて打てば、今のキャレットへ入る
                : at[0] == st.start() && at[1] == st.end() ? st.detached() : new TextEditing.State(new TextControlSelection(at[0], at[1], false));
        out.updateComposition(c.text(), c.cursor());
        return out;
    }

    /** 値の上の状態 {@code st} を、伏せ字の上へ移したもの（未確定の文字も伏せる）。 */
    private static TextEditing.State masked(TextEditing.State st, MaskedText marks) {
        TextEditing.State out = new TextEditing.State(new TextControlSelection(marks.shown(st.anchor()), marks.shown(st.caret()), false));
        if (!st.isComposing()) return out;
        MaskedText composed = MaskedText.of(st.compositionText);
        out.updateComposition(composed.text(), composed.shown(st.compositionCursor));
        return out;
    }

    /** 重ね描きのキャレットの矩形（書体が無ければ、欄の内側の左端）。 */
    @Override
    public float @Nullable [] caret(HtmlNode field) {
        SceneLocation loc = view.locate(field);
        if (loc == null) return null;
        OverlayOps out = new OverlayOps();
        if (!multiline(field)) overlay(out, field, true);
        float[] caret = multiline(field) ? areas.caret(field, cursor(field)) : OverlayOps.boundsOf(out.build(), field.key() + "_caret");
        return caret != null ? caret
                : new float[] {loc.x() + loc.bL() + 4f, loc.y() + loc.bT() + 4f, 1f, Math.max(1f, loc.h() - loc.bT() - loc.bB() - 8f)};
    }

    @Override
    public EditSnapshot snapshot(HtmlNode field, float[] caret) {
        TextEditing.State st = state(field);
        Composition c = composing(field);
        String value = secret(field) ? null : TextControls.value(field), composed = c == null ? "" : c.text();
        int start = st.start(), end = st.end(), n = EditSnapshot.AROUND;
        return new EditSnapshot(start, end, st.caret() < st.anchor(), composed, c == null ? 0 : c.cursor(), caret,
                value == null ? "" : value.substring(Math.max(0, start - n), start), value == null ? "" : value.substring(end, Math.min(value.length(), end + n)));
    }

    @Nullable
    private OutlineFontFace face(@Nullable SceneLocation loc) {
        return loc == null ? null : TextFieldOverlay.face(view.host().fontResolver(), loc);
    }
}
