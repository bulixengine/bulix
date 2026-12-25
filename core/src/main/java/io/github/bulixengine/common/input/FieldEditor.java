package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.TargetEditor.Selected;
import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.PanelSpace;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeSlot;
import io.github.bulixengine.core.dom.node.TextControls;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.SceneLocation;
import io.github.bulixengine.core.text.font.OutlineFontFace;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 入力欄（{@code <input>} の文字の種類と {@code <textarea>}）の編集。規則は {@link TextEditing}（値の文字列の上の計算）が、値の書き込みとイベントは
 * {@link FieldInput} が持ち、ここは両者と履歴をつなぐ。選択は要素が持つ（{@link TextControls}）。
 */
final class FieldEditor implements TargetEditor {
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
    private final class FieldEdit implements Edit {
        private final HtmlNode field;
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

        @Override
        public boolean stands() {
            result = aim.get();
            return result.handled() && (!result.changed() || TargetEditor.writable(view, field));
        }

        @Override
        public boolean ask() {
            return stands() && (!result.changed() || fields.beginTextEdit(field, result.data(), result.inputType()));
        }

        /** 値の変わらない結果なら、選択だけを動かす。値も選択も {@code input} を送る前に書き、受け手が直せばそれが残る（M6f-10）。 */
        @Override
        public boolean make() {
            if (!stands()) return false;
            String was = TextControls.value(field);
            changed = result.changed() && !was.equals(result.text());
            if (changed) fields.write(field, result.text());
            TextControls.select(field, result.anchor(), result.caret());
            if (goal != null) goal.move(result.caret());
            if (!changed) return true;
            history.unit().add(EditStep.Replaced.of(field, was, result.text()));
            history.unit().after(selected());
            return true;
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

    private final EngineView view;
    private final FieldInput fields;
    private final EditHistory history;
    /** 欄に置く変換の状態（未確定文字列は確定するまで値に入れず、重ね描きだけに出す。外れた欄の変換は、そこで終わる）。 */
    private final NodeSlot<TextEditing.State> states = new NodeSlot<>();

    FieldEditor(EngineView view, FieldInput fields, EditHistory history) {
        this.view = view;
        this.fields = fields;
        this.history = history;
    }

    /** 欄の編集の状態（無ければ値の末尾にキャレットを置いて作る）。 */
    TextEditing.State state(HtmlNode field) {
        var selection = TextControls.selection(field); // 選択は要素が持つ（値の範囲に収めて返る）
        return states.getOrCreate(field, () -> new TextEditing.State(selection));
    }

    private static boolean multiline(HtmlNode field) {
        return field.is(ElementRole.TEXTAREA);
    }

    // ---- 編集 ----

    @Override
    public boolean type(HtmlNode field, String s) {
        return history.perform(new FieldEdit(field, null, () -> TextEditing.type(state(field), TextControls.value(field), s)));
    }

    @Override
    public boolean key(HtmlNode field, int key, int mods) {
        return history.perform(new FieldEdit(field, null, () -> TextEditing.key(state(field).detached(), TextControls.value(field), key, mods, multiline(field))));
    }

    @Override
    public Edit insertion(HtmlNode field, String s, String inputType, @Nullable Place at) {
        String lines = s.replace("\r\n", "\n").replace('\r', '\n'), text = multiline(field) ? lines : lines.replace('\n', ' ');
        return new FieldEdit(field, null, () -> {
            TextEditing.State from = at instanceof At a ? new TextEditing.State(a.now()) : state(field);
            TextEditing.Result r = TextEditing.replace(from, TextControls.value(field), text, inputType);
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

    @Override
    public boolean composing(HtmlNode field) {
        return state(field).isComposing();
    }

    @Override
    public void compositionStart(HtmlNode field) {
        state(field).startComposition();
        fields.events().send(field, CoreEvent.composition("compositionstart", ""));
    }

    @Override
    public void compositionUpdate(HtmlNode field, @Nullable String data, int cursor) {
        TextEditing.State st = state(field);
        if (!st.isComposing()) st.startComposition();
        st.updateComposition(data, cursor);
        fields.events().send(field, CoreEvent.composition("compositionupdate", st.compositionText));
    }

    @Override
    public void compositionEnd(HtmlNode field, @Nullable String data) {
        TextEditing.State st = state(field);
        String composed = st.endComposition(), committed = data != null ? data : composed;
        if (fields.events().send(field, CoreEvent.composition("compositionend", committed)) && !committed.isEmpty()) type(field, committed);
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
        TextEditing.State st = state(field);
        return !st.hasSelection() && !st.isComposing() && TargetEditor.writable(view, field);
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
