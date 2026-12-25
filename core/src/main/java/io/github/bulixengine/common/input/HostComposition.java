package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.EditBlock.Place;
import io.github.bulixengine.common.input.EditParagraph.Item;
import io.github.bulixengine.common.input.EditText.Cut;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.TextMark;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 編集の根の変換 1 回（{@link HostEditor}。M6a-17〜19）。未確定の文字は文書の中にあり、頁はいつでもそれを替えられる。
 *
 * <p>消してよい物は 2 つだけで、どちらも実体で覚える: 始めた時に利用者が選んでいた物と、自分の入れた文字（{@link #own}）。頁の書いた文字は、
 * 文字列や位置が同じでも、どちらにも入らない。隣の、平文に出ない節も入らない（{@link EditDelete} の {@code exact}）。例外は 1 つ: 頁が中身の変わらないまま節を
 * 組み直した（{@link #redrawn}）なら、新しい節の同じ所に印を付け直す。</p>
 *
 * <p>位置は全て平文で数える。IME の文字列は、入れる前に平文の形にする（{@link TextEditing#lines}）。頁へのイベントには、IME の文字列のまま載せる。</p>
 */
final class HostComposition implements Composition {
    /** 平文の文字では見分けの付かない節 1 つ（{@link EditText#things}）の、ある時の中身: 要素の全体と、欄の値。 */
    private record Thing(String html, long content) {
        static List<Thing> in(EditText text, int from, int to) {
            return text.things(from, to).stream().map(n -> new Thing(n.getOuterHTML(), EditTrial.content(n))).toList();
        }
    }

    private final HostEditor editor;
    private final HtmlNode host;
    /** 最初の文字の入る所: 始めた時の選択か、空にした後の、文字のあった所（選択がまだ無ければ null）。 */
    @Nullable
    private HostTaken start;
    /** 置き換えてよい文字の印（無いか、描かれていなくて付けられなければ null）: 最初の文字までは始めに選んでいた文字、それからは入れた未確定の文字 {@link #text}。 */
    @Nullable
    private TextMark own;
    /** 始めに選んでいた文字を {@link #own} で見分けられるか（文字を選んでいないか、選択がブロックの境目・行を占める物・描かれない文字をまたぐなら false で、{@link #start} の節と中身で見る）。 */
    private boolean solid;
    /** 印を付けた時の、印の文字の数（利用者が消すと、印の方が短くなる）。 */
    private int size;
    private String text = "";
    private int cursor;
    /** 印を付けた時の平文（{@link #own} が無ければ、変換を始めた時の平文。描かれていなければ null）と、その中の、文字（か始めた時の選択）の範囲。 */
    @Nullable
    private EditText written;
    private int from, to;
    /** その範囲の中の、平文の文字では見分けの付かない物（自分の入れた文字の中には無い）。 */
    private List<Thing> things = List.of();
    /** 最後に文字を入れた後に、頁が節を組み直したか。 */
    private boolean redrawn;
    /** 変更を溜める操作（まだ変えていないか、ほかの編集が間に入った後は null）と、溜めた変更ごと戻せば変換の前に戻るか（始めに何も置き換えていない）。 */
    @Nullable
    private EditHistory.Unit unit;
    private boolean undoable;
    /** 変換を始めた位置から、入れた文字の始めまで（1 行を占める物の隣で始めた文字は、その隣の新しい行に入る）。 */
    private int lead;

    HostComposition(HostEditor editor, HtmlNode host) {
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
        things = List.of();
        if (start == null || now == null) return;
        from = now.offsetOf(start.start());
        to = now.offsetOf(start.end());
        if (from < to) mark(now, from, to);
        things = Thing.in(now, from, to);
        solid = marked(now) == from;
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
        if (own.dropped(host) && redrawn(now)) {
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
        return own.endNode().children().isEmpty() && own.end() == 0 ? DomSelectionNav.afterNode(own.endNode()) : new DomPoint(own.endNode(), own.end());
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
        things = List.of();
    }

    /**
     * 頁が、中身を変えないまま節を組み直しただけか: 平文の全体が印を付けた時と同じで、範囲の中の、平文の文字では見分けの付かない物も同じ中身（画像も欄も、平文では
     * 同じ 1 文字になる）。変換の文字だけでなく、同じ段落の隣の文字も一緒に書き直されている。変換の文字の節だけが同じ文字の別の節に替わったのは、頁の書いた文字
     * （段落にほかの文字が無ければ、どちらとも決められない。文書は何も変わっていないので、組み直しと見る）。
     */
    private boolean redrawn(EditText now) {
        if (written == null || now.length() != written.length() || !plain(now.text()).equals(plain(written.text())) || !Thing.in(now, from, to).equals(things)) return false;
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

    /** 改行しない空白は普通の空白と同じに見る（頁が書き直すと入れ替わる）。 */
    private static String plain(String s) {
        return s.replace('\u00A0', ' ');
    }

    // ---- 変える ----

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
        editor.events.before(host, "insertCompositionText", data, true, cut.start(), cut.end()); // 変換中の入力は取り消せない
        now = now(ending);
        cut = now == null ? null : aim(now, s);
        if (cut == null) return;
        int at = find(now);
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        boolean follows = !s.isEmpty() || sel != null && holds(now, sel, at); // 空にするだけなら、頁がよそに作った選択は動かさない
        open(at < 0, cut);
        int a = s.isEmpty() && undoable && editor.history.takeBack(unit, 0) ? cut.from() - lead
                : editor.replace(new EditTree(editor.document(), unit), now, cut, s, true) - s.length();
        this.cursor = TextEditing.linesTo(data, cursor);
        if (follows && (sel != null || editor.focused(host))) editor.settle(host, a + this.cursor, 0); // フォーカスも選択もよその要素にあれば、そこに残す
        if (at < 0) lead = a - cut.from();
        wrote(a, s);
        unit.after(editor.selected(host));
        editor.events.after(host, "insertCompositionText", data, true);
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

    /**
     * {@code s} に替える範囲: 自分の文字。まだ無ければ、始めに選んでいた物（今の選択の中に、そのままある間だけ）。どちらも分からなければ、空にするなら何も変えず
     * （null）、文字を入れるなら今のキャレットへ、何も置き換えずに入れる。
     */
    @Nullable
    private Cut aim(EditText now, String s) {
        int at = find(now);
        if (at >= 0) return new Cut(at, at + to - from, true, now.pointAt(at, false), now.caretAt(at + to - from));
        if (s.isEmpty()) return null;
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel == null) {
            if (!editor.focused(host)) return null; // 確定の途中で、受け手がフォーカスも選択もよそへ移した
            sel = editor.selection(host);
        }
        if (text.isEmpty() && start != null) {
            boolean kept = solid ? marked(now) >= 0 : start.intact();
            if (kept && start.stands() || same(now, sel)) return editor.chosen(now, s);
            int begin = !kept ? -1 : solid ? marked(now) : now.offsetOf(start.start()), end = solid ? begin + to - from : now.offsetOf(start.end());
            if (kept && now.offsetOf(DomSelectionNav.startPoint(sel)) <= begin && end <= now.offsetOf(DomSelectionNav.endPoint(sel))) {
                DomPoint a = solid ? now.pointAt(begin, false) : start.start();
                return HostEditor.cut(now, s, now.editRange(a, solid ? now.caretAt(end) : start.end(), a));
            }
        }
        DomPoint p = DomSelectionNav.focusPoint(sel);
        return HostEditor.cut(now, s, now.editRange(p, p, p));
    }

    /** 始めに選んでいた物を、頁が中身を変えないまま組み直して、同じ所を選び直しただけか。 */
    private boolean same(EditText now, HtmlSelection sel) {
        return start.dropped() && now.offsetOf(DomSelectionNav.startPoint(sel)) == from && now.offsetOf(DomSelectionNav.endPoint(sel)) == to && redrawn(now);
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
            things = List.of();
            start = new HostTaken(host, editor.document(), now.caretAt(from));
            solid = false;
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
            text = plain(now.text(a, b));
            cursor = Math.min(cursor, text.length());
        } else if (b - a != to - from) {
            return;
        }
        mark(now, a, b);
    }
}
