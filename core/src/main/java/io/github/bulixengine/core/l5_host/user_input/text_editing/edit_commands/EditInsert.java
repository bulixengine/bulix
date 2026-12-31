package io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Ends;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Hidden;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Joined;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Run;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock.Place;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 平文の 1 つの位置へ、文字と行内の改行を入れる（BX-381）。打鍵・IME・貼り付け・ドロップ・Shift+Enter・行を割れない所の Enter がここを通る。
 *
 * <p>約束は 1 つ: 入れた後の平文は、前の平文のその位置に文字列を挟んだもの（空白は、普通の空白か改行しない空白のどちらかで見える）。入れる節は、
 * 同じ行の前の文字の節・後ろの文字の節・新しい節の順に選ぶ（Chrome の実測どおり）。1 つの文字の節の中の範囲は、同じ節の中で置き換える（太字や
 * リンクの中の選択に打った文字は、その中に残る）。平文と箱は構築子が読み終え、その後は DOM を変えるだけ。</p>
 */
public final class EditInsert {
    private final EditTree tree;
    private final EditParagraph line;
    /** 段落を直に持つブロック。 */
    private final HtmlNode block;
    /** 段落の中の、置き換える範囲（同じ値なら挿す位置）。 */
    private final int at, till;
    /** 同じ行の、すぐ前とすぐ後ろの物（行の端なら null）と、行の中に限らないすぐ前の物・すぐ後ろの物（空の行の置き場も）。 */
    @Nullable
    private final Item prior, next, before, after;
    /** 書く所と、それを囲む行内の塊（無ければ null）と、空白の扱い。{@code raw} なら改行を文字のまま入れる。 */
    private final DomPoint point;
    @Nullable
    private final HtmlNode cluster;
    private final WhiteSpace space;
    private final boolean raw;
    /** 前後の物の間の描かれない空白と、後ろの空白 {@code right} の後ろのもの。 */
    private final List<Hidden> hidden, beyond;
    /** 空の行の置き場 {@code after} が、文字が入れば要らないか（ブロックで始まる塊の手前の改行は、塊を次の行へ送っているので残す）。 */
    private final boolean spare;
    /** 1 行を占める物のすぐ後ろへ、新しい行として入れるか（物が行を終えているので、始めの改行は要らない）。 */
    private final boolean below;
    /** すぐ前とすぐ後ろの空白（空白をまとめない節なら null）。 */
    @Nullable
    private final Run left, right;

    private EditInsert(EditTree tree, EditText text, int from, int to) {
        this.tree = tree;
        int offset = from < to ? from : beside(text, from);
        Place p = text.place(offset);
        line = p.line();
        block = p.block().box.node;
        at = p.at();
        till = at + to - from;
        below = line.solid && at > 0;
        before = line.item(at - 1);
        after = line.item(till);
        prior = at > line.lineStart(at) ? before : null;
        next = till < line.lineEnd(till) ? after : null;
        HtmlNode follow = text.nodeAt(p.base() + till + 1), box = follow == null || !DomSelectionNav.isInside(block, follow) ? null : text.cluster(follow, block);
        spare = at == till && prior == null && next == null && after != null && after.kind() == EditParagraph.HOLDER
                && (box == null || DomSelectionNav.isInside(box, after.node()));
        point = from < to ? EditParagraph.before(line.item(at)) : offset > from ? after(text.place(from)) : point();
        cluster = text.cluster(point.node(), block);
        space = text.box(point.node()).style.facts.whiteSpace;
        raw = EditableDom.isPlaintextOnly(text.host()) && space.preservesNewlines();
        left = prior == null ? null : EditSpaces.beside(line, at, -1);
        right = next == null ? null : EditSpaces.beside(line, till, 1);
        hidden = EditSpaces.between(text, at < till ? line.item(till - 1) : offset > from ? text.place(from).line().item(0) : prior, after);
        beyond = EditSpaces.after(text, line, till, right);
    }

    /**
     * 1 行を占める物の隣へ入れる文字は、同じブロックの行内の中身がすぐ隣にあればその行の端に加わり、でなければ物の隣の新しい行になる（Chrome と同じ。自分の
     * {@code <br>} で終わる行の後ろなら、その次の行）。
     */
    private static int beside(EditText text, int offset) {
        Place p = text.place(offset);
        if (!p.line().solid) return offset;
        int dir = p.at() == 0 ? -1 : 1, to = offset + dir;
        if (!text.row(offset, 0, 0).abuts(dir)) return offset;
        HtmlNode own = p.line().item(0).node(), side = text.nodeAt(to);
        return text.divider(dir < 0 ? side : own, dir < 0 ? own : side) == null ? to : offset;
    }

    /** 1 行を占める物 {@code p} のすぐ後ろの、書く所（隣の文字の節の始めか、要素の子の間。次の行の太字やリンクの中には入れない。Chrome と同じ）。 */
    private static DomPoint after(Place p) {
        DomPoint out = EditParagraph.after(p.line().item(0));
        return EditTree.childAt(out) instanceof HtmlText t ? new DomPoint(t, 0) : out;
    }

    /**
     * 平文の {@code [from, to)}（空か、1 つの文字の節の中。{@link EditText#sameText}）を {@code s} に替え、入れた物の終わりの境界点を返す。改行は、
     * 編集の根が平文だけなら文字のまま、でなければ {@code <br>} で入れる。行の終わりへ入れた最後の改行には、次の空の行の置き場も足す。
     */
    public static DomPoint text(EditTree tree, EditText text, int from, int to, String s) {
        EditInsert e = new EditInsert(tree, text, from, to);
        boolean holder = e.raw && s.endsWith("\n") && e.endsParagraph();
        String shown = e.raw && e.below && s.startsWith("\n") ? s.substring(1) : s;
        return e.run(e.raw ? new String[] {holder ? shown + "\n" : shown} : s.split("\n", -1), holder ? 1 : 0);
    }

    /** 位置 {@code offset} で行を割る。 */
    public static void newline(EditTree tree, EditText text, int offset) {
        new EditInsert(tree, text, offset, offset).run(new String[] {"", ""}, 0);
    }

    /** 段落の終わりへ入れるか（最後に入れた改行は、後ろに何も続かないので行を割らない）。 */
    private boolean endsParagraph() {
        return next == null && (after == null || after.kind() == EditParagraph.EMPTY);
    }

    private HtmlNode newline() {
        return raw ? tree.text("\n") : tree.element("br");
    }

    /** {@code trailing} は、最後の行の終わりにある、置き場の改行の長さ。 */
    private DomPoint run(String[] lines, int trailing) {
        String first = lines[0], last = lines[lines.length - 1];
        boolean fills = spare && !last.isEmpty() && !last.endsWith("\n");
        HtmlText t = point.node() instanceof HtmlText own ? own : tree.text("");
        if (t != point.node()) tree.insert(point, t);
        tree.drop(hidden, t);
        if (fills && after.raw() < 0) tree.remove(after.node());
        boolean balance = space.collapses();
        Run left = balance && this.left != null && this.left.node() == t ? this.left : null;
        Run right = balance && this.right != null && this.right.node() == t ? this.right : null;
        // 節の中の、前の見える文字の後ろから、後ろの見える文字の前まで（空白と、描かれない空白）を書き直す
        int lo = left != null ? left.raw() : before != null && before.node() == t ? before.rawEnd() : 0;
        int hi = right != null ? right.rawEnd() : after != null && after.node() == t && after.raw() >= 0 ? fills ? after.rawEnd() : after.raw() : t.getLength();
        Ends start = new Ends(line.edge(at - EditSpaces.count(left), -1, cluster), lo == 0);
        Ends end = new Ends(line.edge(till + EditSpaces.count(right), 1, cluster), endsNode(t, hi));
        if (lines.length == 1) {
            if (left == null && first.startsWith("\n")) harden(this.left, false);
            if (right == null && first.endsWith("\n")) harden(this.right, true);
            Joined all = balance ? EditSpaces.join(left, first, right, start, end) : new Joined(first, first.length());
            tree.rewrite(t, lo, hi, all.text());
            if (EditSpaces.hard(all.text())) tree.drop(beyond, null);
            return new DomPoint(t, lo + all.end() - trailing);
        }
        if (left == null && first.isEmpty()) harden(this.left, false);
        if (right == null && last.isEmpty()) harden(this.right, true);
        Joined tail = balance ? EditSpaces.join(null, last, right, Ends.LINE, end) : new Joined(last, last.length());
        if (EditSpaces.hard(tail.text())) tree.drop(beyond, null);
        String rest = tail.text() + t.getData().substring(hi);
        tree.rewrite(t, lo, t.getLength(), balance ? EditSpaces.join(left, first, null, start, Ends.LINE).text() : first);
        return divide(t, lines, rest, tail.end());
    }

    /** 別の節にあって、入れた改行の隣（{@code start} なら後ろ）に来た空白を、消えない書き方にする。 */
    private void harden(@Nullable Run r, boolean start) {
        if (r == null) return;
        String s = EditSpaces.join(start ? null : r, "", start ? r : null, Ends.of(start), Ends.of(!start)).text();
        tree.rewrite(r.node(), start ? 0 : r.raw(), start ? r.rawEnd() - r.raw() : r.rawEnd(), s);
        if (start && EditSpaces.hard(s)) tree.drop(beyond, null);
    }

    /** 文字の節 {@code t} の後ろへ、改行と 2 行目からの文字を並べる。{@code rest} は最後の行の文字（元からある、後ろの文字を含む）。 */
    private DomPoint divide(HtmlText t, String[] lines, String rest, int end) {
        HtmlNode parent = t.parent(), ref = (HtmlNode) t.getNextSibling();
        for (int i = 1; i < lines.length; i++) {
            if (i > 1 || !below || !lines[0].isEmpty()) tree.insert(parent, newline(), ref);
            if (i < lines.length - 1 && !lines[i].isEmpty()) tree.insert(parent, tree.text(space.collapses() ? EditSpaces.visibleIn(lines[i]) : lines[i]), ref);
        }
        if (t.getLength() == 0) tree.remove(t);
        if (!rest.isEmpty()) {
            HtmlText last = tree.text(rest);
            tree.insert(parent, last, ref);
            return new DomPoint(last, end);
        }
        HtmlNode holder = endsParagraph() ? newline() : null;
        if (holder != null) tree.insert(parent, holder, ref);
        HtmlNode follows = holder != null ? holder : ref;
        return follows != null ? DomSelectionNav.beforeNode(follows) : new DomPoint(parent, parent.children().size());
    }

    // ---- 書く所 ----

    /** 同じ行の前の文字の終わり、後ろの文字の始め、でなければ要素の子の間。リンクの始めと終わりでは、リンクの外（Chrome と同じ）。 */
    private DomPoint point() {
        HtmlNode ends = edge(prior, after), starts = prior == null ? edge(next, before) : null;
        if (ends != null) return next != null && next.isText() && ends.getNextSibling() == next.node() ? EditParagraph.before(next) : DomSelectionNav.afterNode(ends);
        return starts != null ? DomSelectionNav.beforeNode(starts) : line.point(at, true);
    }

    /** 物 {@code in} を含む段落の中のリンクで、隣の物 {@code out} を含まないもの（リンクの端。無ければ null）。 */
    @Nullable
    private HtmlNode edge(@Nullable Item in, @Nullable Item out) {
        for (HtmlNode n = in == null ? block : in.node(); n != block; n = n.parent()) {
            if ("a".equals(n.tag) && n.hasAttribute("href")) return out != null && DomSelectionNav.isInside(n, out.node()) ? null : n;
        }
        return null;
    }

    /** 書き直す所の終わりが節の終わりで、後ろの空白が消えうるか（すぐ後ろの節が文字で始まるなら消えない）。 */
    private boolean endsNode(HtmlText t, int hi) {
        if (hi < t.getLength()) return false;
        int k = till + EditSpaces.count(right);
        Item beyond = k < line.lineEnd(till) ? line.item(k) : null;
        return beyond == null || beyond.node() != t.getNextSibling() || !beyond.isText() || EditParagraph.isSpace(line.text.charAt(k));
    }
}
