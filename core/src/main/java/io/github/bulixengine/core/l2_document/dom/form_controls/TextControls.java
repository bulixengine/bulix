package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.LivePositions;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.TextMark;
import io.github.bulixengine.api.dom.DOMException;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * 文字の欄の選択の口（HTML §4.10.20 APIs for the text control selections。BX-374）。選択は要素が持つ {@link TextControlSelection} 1 つで、変わると
 * 文書へ描き直しを頼み（{@code HtmlDocument#takeSelectionChange}）、今の仕事が終わった所（マイクロタスク）で欄へ {@code select}（範囲を選んだ
 * とき）と {@code selectionchange} を送る（続けて変えても 1 回）。
 */
public final class TextControls {
    /** 文字の欄の選択（BX-374）。 */
    private static final NodeSlot<TextControlSelection> SELECTION = NodeSlot.lasting();
    /** {@code <textarea>} の中に見せている未確定の文字（変換中でなければ無い。BX-345 ⑳）。 */
    private static final NodeSlot<Preedit> PREEDIT = NodeSlot.lasting();

    private TextControls() {}

    /** 欄の選択（初めて聞かれたら値の末尾に置く）。値より後ろにはならない。 */
    public static TextControlSelection selection(HtmlNode field) {
        int length = value(field).length();
        TextControlSelection s = SELECTION.getOrCreate(field, () -> new TextControlSelection(length, length, false));
        s.clampTo(length);
        return s;
    }

    /** 利用者の操作で選択を {@code anchor}〜{@code caret} にする（値の範囲に収める）。 */
    public static void select(HtmlNode field, int anchor, int caret) {
        int length = value(field).length();
        int a = Math.max(0, Math.min(anchor, length)), c = Math.max(0, Math.min(caret, length));
        if (selection(field).set(a, c, false)) changed(field, a != c);
    }

    /** {@link #select} の、頁の作った選択を、入った文字の分だけ動かすもの（向きを保ち、{@code select} を送らない）。 */
    public static void shift(HtmlNode field, int anchor, int caret) {
        TextControlSelection s = selection(field);
        if (s.set(anchor, caret, s.undirected())) changed(field, false);
    }

    /** 欄の値が、{@code was} の {@code [from, to)} を {@code s} に替えたものになった（どこを替えたかが分かる書き手が、書いた後に呼ぶ。{@link TextMark} が付いて動く）。 */
    public static void rewritten(HtmlNode field, String was, int from, int to, String s) {
        if (field.nodeDocument() != null) LivePositions.of(field.nodeDocument()).rewritten(field, was, from, to, s);
    }

    /** {@link #rewritten} の、利用者の編集が替えたもの: 消えた文字の分だけ、印は縮む（全部なら、あった所を指す空の印になる）。 */
    public static void edited(HtmlNode field, String was, int from, int to, String s) {
        if (field.nodeDocument() != null) field.nodeDocument().positions().taken(field, from, to);
        rewritten(field, was, from, to, s);
    }

    /** 欄の値（{@code value} 属性。無ければ空）。 */
    public static String value(HtmlNode field) {
        return field.getAttributeOr("value", "");
    }

    // ---- 見えている文字（BX-345 ⑳） ----

    /** 変換中の未確定の文字 {@code text} と、値の中の入る所 {@code place}。 */
    record Preedit(TextMark place, String text) { }

    /**
     * {@code <textarea>} の中に、変換中の未確定の文字 {@code text} を値の {@code place} の所に見せる（空なら、もう見せない）。中身の行に組まれるので、
     * 折り返しも後ろの文字の送りも、確定した文字と同じになる。値は変わらない。
     */
    public static void compose(HtmlNode field, @Nullable TextMark place, String text) {
        Preedit next = place == null || text.isEmpty() ? null : new Preedit(place, text), now = PREEDIT.get(field);
        if (Objects.equals(next, now)) return;
        if (next == null) PREEDIT.remove(field);
        else PREEDIT.set(field, next);
        reshow(field);
    }

    /** 見えている文字が値の外の理由で変わった: 箱を作り直すよう、変更台帳に書く。 */
    private static void reshow(HtmlNode field) {
        if (field.isConnected() && field.getOwnerDocument() instanceof DocumentContext doc) doc.interactionState().changeLedger().append(field, ChangeKind.REPLACED);
    }

    /**
     * {@code <textarea>} に見えている文字: 値（まだ {@code value} 属性が無ければ、中身の文字）に、未確定の文字を差し込んだもの。頁が値を替えて入る所が
     * 無くなっていれば、今のキャレットに見せる（続けて打てば、そこへ入る）。
     */
    public static ShownText shown(HtmlNode field) {
        String value = field.hasAttribute("value") ? value(field) : field.getTextContent();
        Preedit p = PREEDIT.get(field);
        if (p == null) return new ShownText(value, 0, 0, "");
        if (p.place.stands(field)) return new ShownText(value, p.place.start(), p.place.end(), p.text);
        int caret = selection(field).caret();
        return new ShownText(value, caret, caret, p.text);
    }

    /** 利用者が値を書き替えられる欄か（{@code readonly} が無く、無効（{@link FormRules#isDisabled}）でない。{@code :read-write} も編集も、この規則を見る）。 */
    public static boolean isMutable(HtmlNode field) {
        return !field.hasAttribute("readonly") && !FormRules.isDisabled(field);
    }

    /** {@code selectionStart} などの口を持つか（{@code <textarea>} と {@code text}・{@code search}・{@code url}・{@code tel}・{@code password}）。 */
    public static boolean applies(HtmlNode field) {
        if (!(field instanceof io.github.bulixengine.api.form.HTMLInputElement i)) return true;
        return switch (i.getType()) {
            case "text", "search", "url", "tel", "password" -> true;
            default -> false;
        };
    }

    private static void requireApplies(HtmlNode field) {
        if (!applies(field)) throw new DOMException("The input element's type does not support selection.", "InvalidStateError");
    }

    public static void moveStart(HtmlNode field, int start) {
        requireApplies(field);
        TextControlSelection s = selection(field);
        select(field, start, Math.max(start, s.end()), s.direction());
    }

    public static void moveEnd(HtmlNode field, int end) {
        requireApplies(field);
        TextControlSelection s = selection(field);
        select(field, s.start(), end, s.direction());
    }

    public static void turn(HtmlNode field, String direction) {
        requireApplies(field);
        TextControlSelection s = selection(field);
        select(field, s.start(), s.end(), direction);
    }

    /** {@code setSelectionRange}（後ろの端は値の長さに収め、前の端が越えていれば後ろの端に合わせる）。 */
    public static void select(HtmlNode field, int start, int end, String direction) {
        requireApplies(field);
        apply(field, start, end, direction, true);
    }

    /** 全て選ぶ（{@code select()}。文字を打てない種類では何もしない）。 */
    public static void selectAll(HtmlNode field) {
        if (field.definition().textEntry()) apply(field, 0, Integer.MAX_VALUE, "none", true);
    }

    /** 値をページが替えた: キャレットを末尾へ動かす（同じ値なら呼ばない）。 */
    public static void valueReplaced(HtmlNode field) {
        if (field.definition().textEntry()) apply(field, Integer.MAX_VALUE, Integer.MAX_VALUE, "none", false);
    }

    private static void apply(HtmlNode field, int start, int end, String direction, boolean selectEvent) {
        int e = Math.max(0, Math.min(end, value(field).length()));
        int s = Math.max(0, Math.min(start, e));
        boolean backward = "backward".equals(direction), undirected = !backward && !"forward".equals(direction);
        if (selection(field).set(backward ? e : s, backward ? s : e, undirected)) changed(field, selectEvent);
    }

    /** {@code setRangeText(replacement)}: 今の選択を置き換え、選択は保つ。 */
    public static void replaceSelection(HtmlNode field, String replacement) {
        requireApplies(field);
        TextControlSelection s = selection(field);
        replaceRange(field, replacement, s.start(), s.end(), "preserve");
    }

    /** {@code setRangeText(replacement, start, end, selectionMode)}。{@code input} は送らない。 */
    public static void replaceRange(HtmlNode field, String replacement, int start, int end, String mode) {
        requireApplies(field);
        if (start < 0 || start > end) throw new DOMException("start " + start + " is greater than end " + end, "IndexSizeError");
        boolean select = "select".equals(mode), toStart = "start".equals(mode), toEnd = "end".equals(mode);
        if (!select && !toStart && !toEnd && !"preserve".equals(mode)) throw new IllegalArgumentException("not a SelectionMode: " + mode);
        String old = value(field), text = replacement == null ? "" : replacement;
        int from = Math.min(start, old.length()), to = Math.min(end, old.length()), newEnd = from + text.length();
        TextControlSelection now = selection(field);
        int s = now.start(), e = now.end(), delta = text.length() - (to - from);
        ControlState.capture(field);
        field.setAttribute("value", old.substring(0, from) + text + old.substring(to));
        rewritten(field, old, from, to, text);
        if (select) {
            s = from;
            e = newEnd;
        } else if (toStart) {
            s = e = from;
        } else if (toEnd) {
            s = e = newEnd;
        } else {
            s = s > to ? s + delta : Math.min(s, from);
            e = e > to ? e + delta : e > from ? newEnd : e;
        }
        apply(field, s, e, "none", true);
    }

    private static void changed(HtmlNode field, boolean selectEvent) {
        if (!(field.getOwnerDocument() instanceof DocumentContext doc)) return;
        if (doc.getActiveElement() == field) doc.selectionChanged();
        if (PREEDIT.get(field) != null) reshow(field); // 入る所の無くなった未確定の文字は、キャレットに見せている
        TextControlSelection s = selection(field);
        s.selectEvent |= selectEvent;
        EventScope scope = doc.events();
        if (s.notifying == scope) return;
        s.notifying = scope;
        doc.microtasks().queue(() -> {
            if (s.notifying != scope) return; // 知らせる前に別の文書へ移り、そこで変わった
            boolean select = s.selectEvent;
            s.notifying = null;
            s.selectEvent = false;
            if (!select || scope.tell(field, CoreEvent.trusted("select", true, false))) scope.tell(field, CoreEvent.trusted("selectionchange", true, false));
        });
    }
}
