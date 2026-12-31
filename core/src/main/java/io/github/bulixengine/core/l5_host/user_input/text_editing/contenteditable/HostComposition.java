package io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable;

import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditContent;
import io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands.EditTree;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.Composition;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditHistory;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock.Place;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Cut;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlSelection;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.TextMark;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.TextEditing;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * 編集の根の変換 1 回（{@link HostEditor}。BX-392〜BX-395）。未確定の文字は文書の中にあり、頁はいつでもそれを替えられる。
 *
 * <p>消してよい物は 2 つだけ: 始めた時に利用者が選んでいた物と、自分の入れた文字（{@link #own}）。頁の書いた文字は、文字列や位置が同じでも、どちらにも入らない。
 * 隣の、平文に出ない節も入らない（{@code EditDelete} の {@code exact}）。</p>
 * <ul>
 *   <li>どこにあるかは、実体に付けた印と範囲で追う。例外は 1 つで、頁が中身の変わらないまま節を組み直した（{@link #redrawn}）なら、新しい節の同じ所。</li>
 *   <li>選んでいた物のままかは、どの追い方でも {@link #aim} の 1 か所で、置き換えると文書から無くなる物の中身（{@link EditContent}）を始めた時と比べて決める。
 *   節が同じでも、頁は中の文字・属性・値を書き替えられる。</li>
 * </ul>
 *
 * <p>位置は全て平文で数える。IME の文字列は、入れる前に平文の形にする（{@link TextEditing#lines}）。頁へのイベントには、IME の文字列のまま載せる。</p>
 */
public final class HostComposition implements Composition {
    /** 置き換える範囲を決める時の、入る文字。範囲は IME の文字列に依らない（始めた時には、まだ文字列が無い）。 */
    private static final String ANY = "k";

    private final HostEditor editor;
    private final HtmlNode host;
    /** 最初の文字の入る所: 始めた時の選択か、空にした後の、文字のあった所（選択がまだ無ければ null）。 */
    @Nullable
    private HostTaken start;
    /** 置き換えてよい文字の印（無いか、描かれていなくて付けられなければ null）: 最初の文字までは始めに選んでいた文字、それからは入れた未確定の文字 {@link #text}。 */
    @Nullable
    private TextMark own;
    /** 始めに選んでいた物を {@link #own} で追えるか（何も選んでいないか、選択がブロックの境目・行を占める物・描かれない節をまたぐなら false で、{@link #start} の範囲で追う）。 */
    private boolean solid;
    /** 印を付けた時の、印の文字の数（利用者が消すと、印の方が短くなる）。 */
    private int size;
    private String text = "";
    private int cursor;
    /** 印を付けた時の平文（{@link #own} が無ければ、変換を始めた時の平文。描かれていなければ null）と、その中の、文字（か始めた時の選択）の範囲。 */
    @Nullable
    private EditText written;
    private int from, to;
    /**
     * 始めの選択（文字を空にした後は、あった所）を文字で置き換えると、文書から無くなる物の中身（編集できない所か、描かれていなければ null）。変換が文書から外して
     * よいのは、自分の文字のほかはこれだけ。
     */
    @Nullable
    private EditContent taken;
    /** 最後に文字を入れた後に、頁が節を組み直したか。 */
    private boolean redrawn;
    /** 変更を溜める操作（まだ変えていないか、ほかの編集が間に入った後は null）と、溜めた変更ごと戻せば変換の前に戻るか（始めに何も置き換えていない）。 */
    @Nullable
    private EditHistory.Unit unit;
    private boolean undoable;
    /** 変換を始めた位置から、入れた文字の始めまで（1 行を占める物の隣で始めた文字は、その隣の新しい行に入る）。 */
    private int lead;

    public HostComposition(HostEditor editor, HtmlNode host) {
        this.editor = editor;
        this.host = host;
        begin(editor.read(host));
    }

    /** 今の選択（平文 {@code now} の中）を、最初の文字の入る所にする。 */
    private void begin(@Nullable EditText now) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        start = sel == null ? null : new HostTaken(host, sel);
        own = null;
        written = now;
        taken = null;
        if (start == null || now == null) return;
        from = now.offsetOf(start.start());
        to = now.offsetOf(start.end());
        if (from < to) mark(now, from, to);
        solid = marked(now) == from;
        taken = EditContent.of(now, editor.chosen(now, ANY));
    }

    @Override
    public HtmlNode target() {
        return host;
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
        EditText now = editor.peek(host);
        int at = now == null ? -1 : find(now);
        return at < 0 ? null : new int[] {at, at + to - from};
    }

    // ---- どこにあるか ----

    /** 平文 {@code now} の中の、未確定の文字の始め（入れていないか、もう分からなければ -1）。 */
    private int find(EditText now) {
        if (text.isEmpty() || own == null) return -1;
        if (own.dropped(host) && redrawn(now) && EditContent.of(now, mine(now, from)).things().isEmpty()) {
            mark(now, from, to);
            redrawn = true;
        }
        return marked(now);
    }

    /** 平文 {@code now} の中の、印の始め（指した文字がもう揃っていなければ -1）。 */
    private int marked(EditText now) {
        if (own == null || !own.stands(host)) return -1;
        int at = now.offsetOf(first());
        return now.offsetOf(last()) - at == to - from ? at : -1; // 頁が一部を隠していれば、見えている分だけを替えることになるので触れない
    }

    /** 印の始めの境界点。 */
    private DomPoint first() {
        return new DomPoint(own.startNode(), own.start());
    }

    /** 印の終わりの境界点。 */
    private DomPoint last() {
        return own.endNode() instanceof HtmlText t ? new DomPoint(t, own.end()) : DomSelectionNav.afterNode(own.endNode());
    }

    /** 平文 {@code now} の {@code [a, b)} を、置き換えてよい文字として覚える。 */
    private void mark(EditText now, int a, int b) {
        TextMark m = new TextMark(editor.document());
        for (int k = a; k < b; k++) {
            Place p = now.place(k);
            Item it = p.line().item(p.at());
            if (it != null) m.add(it.node(), Math.max(0, it.raw()), Math.max(0, it.rawEnd()));
        }
        own = m;
        size = m.length();
        written = now;
        from = a;
        to = b;
    }

    /**
     * 頁が、文字を変えないまま節を組み直したか: 平文の全体が印を付けた時と同じで、変換の文字だけでなく、同じ段落の隣の文字も一緒に書き直されている。変換の文字の節
     * だけが同じ文字の別の節に替わったのは、頁の書いた文字（段落にほかの文字が無ければ、どちらとも決められない。文書は何も変わっていないので、組み直しと見る）。
     * 範囲の中の物は、平文ではどれも同じ 1 文字なので、呼び手が中身を確かめる。
     */
    private boolean redrawn(EditText now) {
        if (written == null || now.length() != written.length() || !EditContent.plain(now.text()).equals(EditContent.plain(written.text()))) return false;
        HtmlNode left = beside(written, from, -1), right = beside(written, to, 0), l = beside(now, from, -1), r = beside(now, to, 0);
        return left == null && right == null || left != null && (l != left || l == beside(now, from, 0)) || right != null && (r != right || r == beside(now, to, -1));
    }

    /** 平文の位置 {@code at} の、同じ段落のすぐ後ろ（{@code d} が -1 なら、すぐ前）の物の節（段落の端なら null）。 */
    @Nullable
    private static HtmlNode beside(EditText in, int at, int d) {
        Place p = in.place(at);
        int k = p.at() + d;
        return k < 0 || k >= p.line().length() ? null : p.line().item(k).node();
    }

    // ---- 変える ----

    /** 未確定の文字は、もう文書に入っている。 */
    @Override
    public void show(boolean standing) { }

    @Override
    public void start() {
        editor.events.composition(host, "compositionstart", "");
    }

    /**
     * 未確定文字列を替える: 変更は変換の間 1 つの操作に溜まる。何も置き換えずに始めた変換が空になったら、溜めた変更を戻す（頁が間に中身を替えていて戻せなければ、
     * 自分の文字だけを消す）。
     */
    @Override
    public void update(String data, int cursor) {
        write(data, cursor, false);
    }

    /** @param ending 確定か取り消しか（もう続いている変換ではないが、受け手が何をしても、書ける間は最後まで行う） */
    private void write(String data, int cursor, boolean ending) {
        String s = TextEditing.lines(data);
        editor.events.composition(host, "compositionupdate", data);
        EditText now = now(ending);
        Cut cut = now == null ? null : aim(now, s);
        if (cut == null) return;
        editor.events.before(host, "insertCompositionText", data, null, true, cut.start(), cut.end()); // 変換中の入力は取り消せない
        now = now(ending);
        cut = now == null ? null : aim(now, s);
        if (cut == null) return;
        int at = find(now);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        boolean follows = !s.isEmpty() || sel != null && holds(now, sel, at); // 空にするだけなら、頁がよそに作った選択は動かさない
        open(at < 0, cut);
        int a = s.isEmpty() && undoable && editor.history.takeBack(unit, 0) ? cut.from() - lead
                : editor.replace(new EditTree(editor.document(), unit), now, cut, s, true, at < 0 ? null : this::isForeign) - s.length();
        this.cursor = TextEditing.linesTo(data, cursor);
        if (follows && (sel != null || editor.focused(host))) editor.settle(host, a + this.cursor, 0); // フォーカスも選択もよその要素にあれば、そこに残す
        if (at < 0) lead = a - cut.from();
        wrote(a, s);
        unit.after(editor.selected(host));
        editor.events.after(host, "insertCompositionText", data, null, true);
    }

    /** 自分の文字を包む要素 {@code n} が、頁の書いた属性を持つか（始めに選んでいた物の中にあって、属性が替わっていないものは違う）。文字が無くなっても外さない。 */
    private boolean isForeign(HtmlNode n) {
        return !(taken == null ? EditContent.NONE : taken).covers(n);
    }

    /** まだ続けてよければ（受け手が変換を終わらせていず、書き込める）、今の平文。 */
    @Nullable
    private EditText now(boolean ending) {
        return (ending || editor.composes(this)) && editor.writable(host) ? editor.read(host) : null;
    }

    /** 選択 {@code sel} が、{@code at} からの未確定の文字の中のキャレットか（頁の組み直しで文字の節から外れたままのキャレットも。頁が移したのではない）。 */
    private boolean holds(EditText now, HtmlSelection sel, int at) {
        int p = now.offsetOf(DomSelectionNav.focusPoint(sel));
        return sel.isCollapsed() && (p >= at && p <= at + to - from || redrawn && !(sel.getFocusNode() instanceof HtmlText));
    }

    /** 平文 {@code now} の {@code at} からの、自分の文字の範囲。 */
    private Cut mine(EditText now, int at) {
        return new Cut(at, at + to - from, true, now.pointAt(at, false), now.caretAt(at + to - from));
    }

    /**
     * {@code s} に替える範囲: 自分の文字。まだ無ければ、始めに選んでいた物（今の選択の中に、中身の変わらないままある間だけ）。どちらでもなければ、空にするなら何も
     * 変えず（null）、文字を入れるなら今のキャレットへ、何も置き換えずに入れる。
     */
    @Nullable
    private Cut aim(EditText now, String s) {
        int at = find(now);
        if (at >= 0) return mine(now, at);
        if (s.isEmpty()) return null;
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel == null) {
            if (!editor.focused(host)) return null; // 確定の途中で、受け手がフォーカスも選択もよそへ移した
            sel = editor.selection(host);
        }
        DomPoint[] first = text.isEmpty() && start != null ? chosen(now, sel) : null;
        if (first != null) {
            Cut cut = HostEditor.cut(now, ANY, now.editRange(first[0], first[1], first[2]));
            if (Objects.equals(EditContent.of(now, cut), taken)) return cut;
        }
        DomPoint p = DomSelectionNav.focusPoint(sel);
        return HostEditor.cut(now, ANY, now.editRange(p, p, p));
    }

    /** 始めに選んでいた物の今の所: 始点・終点・選択の動かない端（節が無くなったか、今の選択 {@code sel} の外にあれば null）。 */
    private DomPoint @Nullable [] chosen(EditText now, HtmlSelection sel) {
        DomPoint a = DomSelectionNav.startPoint(sel), b = DomSelectionNav.endPoint(sel);
        int left = now.offsetOf(a), right = now.offsetOf(b), at = solid ? marked(now) : start.intact() ? now.offsetOf(start.start()) : -1;
        boolean moved = at < 0 && start.dropped() && left == from && right == to && redrawn(now); // 頁が組み直して、同じ所を選び直した
        if (moved || at >= 0 && start.stands()) return new DomPoint[] {a, b, DomSelectionNav.anchorPoint(sel)};
        if (at < left || (solid ? at + to - from : now.offsetOf(start.end())) > right) return null;
        DomPoint first = solid ? now.pointAt(at, false) : start.start();
        return new DomPoint[] {first, solid ? now.caretAt(at + to - from) : start.end(), first};
    }

    /** これから {@code cut} を替える（{@code first} なら、自分の文字はまだ無い）。溜めた操作が無ければ、ここから始める。 */
    private void open(boolean first, Cut cut) {
        if (first && !text.isEmpty()) pause(); // 頁が書き替えた: そこまでを 1 つの操作にして、始め直す
        if (unit == null) {
            unit = new EditHistory.Unit(editor.selected(host));
            undoable = first;
        }
        undoable &= !first || cut.from() == cut.to();
    }

    /** 未確定の文字が {@code s} になり、平文の {@code at} にある。 */
    private void wrote(int at, String s) {
        text = s;
        own = null;
        redrawn = false;
        EditText now = editor.read(host);
        if (now == null) {
            written = null;
        } else if (s.isEmpty()) {
            written = now;
            from = to = Math.clamp(at, 0, now.length());
            start = new HostTaken(host, editor.document(), now.caretAt(from));
            solid = false;
            taken = EditContent.NONE;
        } else {
            mark(now, at, at + s.length());
        }
    }

    @Override
    public void end(String data) {
        if (!data.isEmpty() || !text.isEmpty()) write(data, data.length(), true);
        pause();
        editor.events.composition(host, "compositionend", data);
    }

    @Override
    public void leave() {
        String left = own != null && own.stands(host) || place() != null ? text : ""; // 描かれていなくても、文書に残っていれば続いている
        pause();
        editor.events.composition(host, "compositionend", left);
    }

    @Override
    public void pause() {
        place(); // 頁が節を組み直していれば、中身の変わる前に印を付け直す
        EditHistory.Unit done = unit;
        unit = null;
        editor.history.push(done);
    }

    @Override
    public void resume() {
        if (text.isEmpty()) {
            begin(editor.read(host));
            return;
        }
        boolean gone = own != null && own.emptied();
        EditText now = !gone && (own == null || !own.stands(host)) ? null : editor.read(host);
        if (now == null) return;
        if (gone) { // 利用者が全部を消した: 次の文字は、今のキャレットから
            wrote(now.offsetOf(DomSelectionNav.focusPoint(editor.selection(host))), "");
            return;
        }
        int a = now.offsetOf(first()), b = now.offsetOf(last());
        if (own.length() < size) { // 利用者が一部を消した: 残りが未確定の文字
            text = EditContent.plain(now.text(a, b));
            cursor = Math.min(cursor, text.length());
        } else if (b - a != to - from) {
            return;
        }
        mark(now, a, b);
    }
}
