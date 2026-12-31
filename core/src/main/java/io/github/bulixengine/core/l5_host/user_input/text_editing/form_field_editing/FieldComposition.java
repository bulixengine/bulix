package io.github.bulixengine.core.l5_host.user_input.text_editing.form_field_editing;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControlSelection;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.TextMark;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.Composition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import org.jetbrains.annotations.Nullable;

/**
 * 入力欄の変換 1 回（{@link FieldEditor}。BX-393）。未確定の文字列は、確定するまで値に入れず、入る所に見せるだけ（1 行の欄は重ねて描き、{@code <textarea>} は
 * 中身の行に組む。BX-345 ⑳）。入る所は始めた時の選択で、値の中の印（{@link TextMark}）として付いて動く。頁が値を替えて印が消えたら、入る所は無い。
 */
public final class FieldComposition implements Composition {
    private final FieldEditor editor;
    private final HtmlNode field;
    /** 入る所: 値の中の、置き換える範囲（空なら、入れる位置）。 */
    private TextMark place;
    private String text = "";
    private int cursor;
    /** まだ文字を出していないか。入る所は、最初の文字までは今のキャレットに付いて行く。 */
    private boolean fresh = true;

    public FieldComposition(FieldEditor editor, HtmlNode field) {
        this.editor = editor;
        this.field = field;
        begin();
    }

    /** 今の選択を、入る所にする。 */
    private void begin() {
        TextControlSelection at = TextControls.selection(field);
        place = new TextMark(field, at.start(), at.end());
    }

    @Override
    public HtmlNode target() {
        return field;
    }

    @Override
    public String text() {
        return text;
    }

    @Override
    public int cursor() {
        return cursor;
    }

    @Override
    public int @Nullable [] place() {
        return text.isEmpty() ? null : range();
    }

    @Override
    public void show(boolean standing) {
        if (field.is(ElementRole.TEXTAREA)) TextControls.compose(field, standing ? place : null, standing ? text : "");
    }

    /** 入る所の、値の中の範囲（頁が値を替えて、もう無ければ null）。 */
    private int @Nullable [] range() {
        return place.stands(field) ? new int[] {place.start(), place.end()} : null;
    }

    @Override
    public void start() {
        editor.tell(field, "compositionstart", "");
    }

    @Override
    public void update(String data, int cursor) {
        text = FieldEditor.fitted(field, data);
        this.cursor = TextEditing.linesTo(data, cursor);
        if (!editor.tell(field, "compositionupdate", data) || !editor.composes(this)) return;
        if (!text.isEmpty()) aim();
        fresh = text.isEmpty();
    }

    /** 文字の入る所を決める: 始めた時の選択が今の選択の中にあるか、もう文字を出した所なら、そこ。動いていたか無くなっていれば、今のキャレットで、何も置き換えない。 */
    private int[] aim() {
        TextControlSelection now = TextControls.selection(field);
        int[] at = range();
        if (at == null || fresh && (now.start() > at[0] || at[1] > now.end())) {
            place = new TextMark(field, now.caret(), now.caret());
            at = range();
        }
        return at;
    }

    @Override
    public void end(String data) {
        TextControlSelection now = TextControls.selection(field);
        int anchor = now.anchor(), caret = now.caret();
        if (!editor.tell(field, "compositionend", data) || data.isEmpty()) return;
        // 受け手が選び直していなければ、キャレットは入れた文字の後ろへ
        editor.commit(field, FieldEditor.fitted(field, data), this::aim, at -> now.anchor() == anchor && now.caret() == caret);
    }

    @Override
    public void leave() {
        String left = !text.isEmpty() && place() != null && editor.writable(field) ? text : "";
        if (!editor.tell(field, "compositionend", left) || left.isEmpty()) return;
        TextControlSelection now = TextControls.selection(field);
        editor.commit(field, left, this::range, at -> now.start() == at[0] && now.end() == at[1]);
    }

    /** 未確定の文字は値に入っていないので、履歴にはまだ何も無い。 */
    @Override
    public void pause() { }

    @Override
    public void resume() {
        if (text.isEmpty()) begin();
        else aim();
    }
}
