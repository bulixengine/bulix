package io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Ends;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Hidden;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Run;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Cut;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Level;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Row;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 平文の範囲 {@code [from, to)} を DOM から消す（BX-381）。どの消し方（Backspace・Delete・単語・切り取り・上書き・移動）もここを通る。
 *
 * <p>約束は 1 つ: 消した後の平文は、前の平文からその範囲を除いたもの。違うのは、つながらない行の間に改行が残ることだけ（表のセルはどれも残り、行を
 * セルの外とはつながない。1 行を占める物は自分の行に残る）。残る形は Chrome の実測どおり。</p>
 *
 * <p>隣の物との間にある、平文に出ない節（描かれない要素・注釈・中身の無い要素）は、利用者の削除なら一緒に消える（Chrome と同じ）。{@code exact} なら、範囲の外の
 * 平文に出ない節は残す（変換の約束。{@code Composition}。BX-394）。</p>
 *
 * <p>平文と箱を読むのは構築子だけで、その後は DOM を変えるだけ。範囲の端の 2 つの行のどちらが残るか・つながるか・何を外すかは、書き始める前に全て
 * 決まっている（節を割った後では、同じ節の指す中身が変わる）。</p>
 */
public final class EditDelete {
    /**
     * 終わる行の残りの引っ越し（2 つのブロックの行がつながるとき）: 残りを直に持つ所、始めの節（範囲のすぐ後ろの物か、その前の残す節）、行の終わりで中身の終わる
     * 行内の塊（置き場ごと丸ごと移す。無ければ null）、行を渡して空になるブロック（空になる外側も含めて一番外。無ければ null）、行き先の空白の扱いでも同じに見えるよう書き直す文字の種類（無ければ
     * -1）、行き先で見えてしまう、描かれない空白、空になるブロックの中の、行より後ろの残す節。
     */
    private record Move(HtmlNode source, HtmlNode first, @Nullable HtmlNode closed, @Nullable HtmlNode emptied, byte rewrites, List<Hidden> hidden, List<HtmlNode> behind) { }

    /** 範囲の物だけを消すときの、範囲の両端の点。{@code start} より前と {@code end} より後ろの、平文に出ない節は残す（{@code start} が null なら、前は全て範囲の中）。 */
    private record Bounds(@Nullable DomPoint start, DomPoint end) { }

    /** 書き手（{@link #removed} の下見なら null）。 */
    @Nullable
    private final EditTree tree;
    private final HtmlNode root;
    /** 範囲の始まる行と終わる行、その中の範囲の端、行を直に持つブロック。 */
    private final Row head, tail;
    private final int a, b;
    /** 範囲の物だけを消すか（範囲の外の、平文に出ない節を残す）と、その時、文字が無くなっても残す、文字を包む要素（無ければ null）。 */
    private final boolean exact;
    @Nullable
    private final Predicate<HtmlNode> keeps;
    private final HtmlNode headBlock, tailBlock;
    /** 端の行に残る、範囲のすぐ前の物とすぐ後ろの物（行のその側が空なら null。範囲が 1 行を占める物の横で始まるか終わるなら、その物）。 */
    @Nullable
    private final Item prior, next;
    /** 終わる行を終える物（改行か、空の行の置き場。段落の終わりなら null）。 */
    @Nullable
    private final Item ending;
    /**
     * 行が 2 つか、終わりの行を始めの行へつなぐか、それぞれの行が残るか、終わる行のブロックが始めの行のブロックに吸われるか、終わる行が（行を終える物も）
     * 丸ごと消えるか。
     */
    private final boolean across, join, headStays, tailStays, lines, whole;
    /** 範囲の外で一番近い、残る物の節（始めの行の側と、終わる行より後ろ。無ければ null）。 */
    @Nullable
    private final HtmlNode lead, follow;
    /** 残る行と、同じブロックの前と後ろの行内の中身とを分けている、中身の無いブロック（{@code a<div></div>b}。無ければ null）。 */
    @Nullable
    private final HtmlNode above, below;
    /** 外す所の両端の点と、その間の外す節。 */
    private final DomPoint lo, hi;
    private final List<HtmlNode> gone = new ArrayList<>();
    /**
     * その間にあっても残す、範囲の外の節（{@link Bounds}）: そのままの所に残すものと、空のまま残ると行や物に見える入れ物（ブロック・行内の塊）が外れるので、消した所へ
     * 移すもの。
     */
    private final List<HtmlNode> spared = new ArrayList<>(0), carried = new ArrayList<>(0);
    /** 中身が全て消えるセル（範囲の端の無いもの）。 */
    private final List<HtmlNode> cleared = new ArrayList<>();
    /** 残った行の入る所。 */
    private final HtmlNode into;
    @Nullable
    private final Move move;
    /** 空になった始めの行と、別のセルに残る終わりの行に、置き場が要るか。 */
    private final boolean holds, tailHolds;
    /** 残った行と前の行・次の行との境目に、改行が要るか（境目だった物かブロックが消えて、行内の中身どうしが隣り合う）。 */
    private final boolean opens, divides;
    /** 始めの行のブロックにほかの中身が無くなるか、範囲が空の行で終わるか、空になれば外す属性の無い {@code div} の列のすぐ外。 */
    private final boolean alone, hollow;
    private final HtmlNode bare;
    /** 端の行に残る、範囲のすぐ前とすぐ後ろの空白（無ければ null）と、その両側がふつうの空白の消える端か。 */
    @Nullable
    private final Run left, right;
    private final boolean leftStart, leftEnd, rightStart, rightEnd;
    /** {@code right} の後ろの描かれない空白。 */
    private final List<Hidden> beyond;

    public static void run(EditTree tree, EditText text, Cut cut) {
        run(tree, text, cut, cut.from(), false, null);
    }

    /**
     * 範囲 {@code cut} の {@code from} から後ろを消す（{@code cut.fills} なら、始めの行は空になっても残す）。{@code exact} なら、範囲の物だけを消す。{@code keeps} があれば、
     * 範囲は文字だけで、それに当たる、文字を包む要素は空のまま残す。
     */
    public static void run(EditTree tree, EditText text, Cut cut, int from, boolean exact, @Nullable Predicate<HtmlNode> keeps) {
        if (from < cut.to()) new EditDelete(tree, text, cut, from, exact, keeps).run();
    }

    /** 消すと文書から無くなる節: 中身ごと外すもの（{@code moved} は、その中から移して残す）と、中身を移してから外すもの。 */
    record Removed(List<HtmlNode> whole, List<HtmlNode> moved, List<HtmlNode> emptied) { }

    /** 範囲 {@code cut} の {@code from} から後ろを、範囲の物だけを消す消し方で消すと、文書から無くなる節。何も変えない。 */
    static Removed removed(EditText text, Cut cut, int from) {
        return from < cut.to() ? new EditDelete(null, text, cut, from, true, null).removed() : new Removed(List.of(), List.of(), List.of());
    }

    private EditDelete(@Nullable EditTree tree, EditText text, Cut cut, int from, boolean exact, @Nullable Predicate<HtmlNode> keeps) {
        int to = cut.to();
        boolean fills = cut.fills();
        this.tree = tree;
        this.exact = exact;
        this.keeps = keeps;
        root = text.host();
        head = text.edge(from, from, to, fills);
        tail = text.edge(to, from, to, fills);
        a = from - head.base();
        b = to - tail.base();
        headBlock = head.block().box.node;
        tailBlock = tail.block().box.node;
        prior = head.isTable() || a == head.line().lineStart(a) ? null : head.line().item(a - 1);
        next = tail.isTable() || b == tail.line().lineEnd(b) ? null : tail.line().item(b);
        across = head.part() != tail.part();
        boolean cell = head.cell() == tail.cell();
        hollow = !tail.solid() && tail.line().lineStart(b) == b;
        boolean rest = next != null || hollow && cell && head.solid() && prior == null; // 物の行だけが消えるなら、後ろの空の行はそのまま残る
        // 空になった行へ、もっと深いブロックの行はつながない（空になった行の方が消える。空の行の後ろのリストで Delete など）
        join = across && cell && !head.solid() && !tail.solid() && !(prior == null && next != null && tail.depth() > head.depth());
        int end = tail.solid() ? tail.end() : tail.base() + tail.line().lineEnd(b);
        tailStays = across && !join && (rest || !cell && empties(text.levels(to), end));
        headStays = !tailStays || prior != null || !cell && (fills || head.cell() != root);
        lines = across && headBlock != tailBlock && !tailStays;
        whole = lines || across && !tailStays && head.solid() && prior != null;
        lead = text.nodeAt(from - 1);
        follow = text.nodeAt(end + 1);
        boolean upper = prior == null && touches(text.levels(from), headStays ? head.block() : tail.block(), from, -1);
        boolean lower = touches(text.levels(to), tailStays ? tail.block() : head.block(), end, 1);
        above = upper ? text.divider(lead, head.isTable() ? table(head) : head.line().item(0).node()) : null;
        below = lower ? text.divider(tail.isTable() ? table(tail) : text.nodeAt(end), follow) : null;
        ending = tail.solid() ? null : tail.line().item(tail.line().lineEnd(b));

        DomPoint start = start(), stop = end();
        lo = widen(start, headStays ? headBlock : head.cell(), false);
        hi = widen(stop, !across ? headBlock : tailStays ? tailBlock : tail.cell(), true);
        Bounds own = exact ? bounds(text, cut, from) : null;
        collect(text, !cell, own);
        into = DomSelectionNav.isAncestor(headBlock, tailBlock) ? common(start.node(), tailBlock) : headBlock;
        move = join && next != null && lines ? move(text, stop, own) : null;
        holds = headStays && prior == null && (across ? !join || next == null : next == null) && (lines || tailStays || ending == null);
        tailHolds = tailStays && next == null && ending == null;
        opens = upper && above == null && (headStays ? head.solid() : !tail.solid());
        divides = lower && below == null && !tailStays && !holds && !head.solid() && (move != null ? !closes() : prior != null && next == null && (whole || tail.solid()));
        List<Level> levels = text.levels(from);
        int top = head.depth();
        alone = !tailStays && levels.get(top).base() == from && levels.get(top).end() <= end;
        while (alone && top > 0 && "div".equals(levels.get(top).node().tag) && !levels.get(top).node().hasAttributes()
                && levels.get(top).node().parent() == levels.get(top - 1).node() && levels.get(top - 1).base() == from && levels.get(top - 1).end() <= end) top--;
        bare = levels.get(top).node();

        boolean seam = !across || join;
        left = prior == null ? null : EditSpaces.beside(head.line(), a, -1);
        right = next == null || move != null && move.rewrites == next.kind() ? null : EditSpaces.beside(tail.line(), b, 1);
        leftStart = left != null && head.line().edge(a - left.count(), -1, prior.box());
        leftEnd = prior == null || next == null || !seam || tail.line().edge(b, 1, prior.box());
        rightStart = prior == null || next == null || !seam || head.line().edge(a, -1, next.box());
        rightEnd = right != null && tail.line().edge(b + right.count(), 1, next.box());
        beyond = right == null ? List.of() : EditSpaces.after(text, tail.line(), b, right);
    }

    // ---- 読む ----

    /** 終わる行のセルに、ほかの行が残らないか（始めの行も、後ろの行も中に無い。セルは無くならないので、空の行を残す）。 */
    private boolean empties(List<Level> levels, int end) {
        for (Level l : levels) if (l.node() == tail.cell()) return l.isCell() && l.end() == end && !DomSelectionNav.isInside(l.node(), headBlock);
        return false;
    }

    private static HtmlNode table(Row row) {
        return ((EditBlock) row.part()).box.node;
    }

    private DomPoint start() {
        if (prior != null) return EditParagraph.end(prior);
        if (head.isTable()) return DomSelectionNav.beforeNode(table(head));
        return head.line().opening(a);
    }

    /** 範囲の後ろの点。行が丸ごと無くなるなら、行を終える物も消える。 */
    private DomPoint end() {
        if (next != null) return EditParagraph.before(next);
        if (tail.isTable()) return DomSelectionNav.afterNode(table(tail));
        if (ending == null) return EditParagraph.end(tail.line().item(b - 1));
        return whole ? EditParagraph.end(ending) : EditParagraph.before(ending);
    }

    /** 節 {@code n} に、消した後も残る物があるか。 */
    private boolean stays(HtmlNode n) {
        return holds(n, lead) || holds(n, follow) || holds(n, above) || holds(n, below) || next != null && holds(n, next.node()) || headStays && holds(n, headBlock)
                || tailStays && holds(n, tailBlock) || ending != null && !whole && holds(n, ending.node());
    }

    private static boolean holds(HtmlNode n, @Nullable HtmlNode inner) {
        return inner != null && DomSelectionNav.isInside(n, inner);
    }

    /** 端の点を、残る物の無い入れ物の外まで広げる（{@code limit} の外へは出ない）。 */
    private DomPoint widen(DomPoint at, HtmlNode limit, boolean end) {
        while (at.node() != limit && !stays(at.node())) at = end ? DomSelectionNav.afterNode(at.node()) : DomSelectionNav.beforeNode(at.node());
        return at;
    }

    /**
     * 範囲の両端: 範囲の端の物。端が段落の境目なら、そこには物が無いので、編集の範囲の端の点（中の物より内側へは入らない）。{@code cut} の途中の {@code from} から消すなら、
     * 前の節は全て範囲の中。
     */
    private Bounds bounds(EditText text, Cut cut, int from) {
        Item first = text.item(from, cut.to(), 1), last = text.item(from, cut.to(), -1);
        DomPoint start = first == null ? cut.start() : EditParagraph.before(first), end = last == null ? cut.end() : EditParagraph.end(last);
        if (head.isTable()) start = DomSelectionNav.beforeNode(table(head));
        else if (a == head.line().length() && DomSelectionNav.compare(cut.start(), start) < 0) start = cut.start();
        if (tail.isTable()) end = DomSelectionNav.afterNode(table(tail));
        else if (b == 0 && DomSelectionNav.compare(end, cut.end()) < 0) end = cut.end();
        return new Bounds(from == cut.from() ? start : null, end);
    }

    private static HtmlNode common(HtmlNode a, HtmlNode b) {
        HtmlNode n = a;
        while (!DomSelectionNav.isInside(n, b)) n = n.parent();
        return n;
    }

    /** 両端の点の間の節を {@link #gone} に集める。{@code cells} なら、範囲はセルをまたぐ（端の表は、セルの中身だけを外す）。{@code own} があれば、その外の節を残す。 */
    private void collect(EditText text, boolean cells, @Nullable Bounds own) {
        HtmlNode a = lo.node(), b = hi.node();
        if (a == b && a instanceof HtmlText) return;
        HtmlNode top = common(a, b), from = a instanceof HtmlText ? null : EditTree.childAt(lo), to = b instanceof HtmlText ? null : EditTree.childAt(hi);
        for (HtmlNode n = a; n != top; n = n.parent()) {
            take(from, null, gone, spared, text, cells, own);
            from = (HtmlNode) n.getNextSibling();
        }
        List<HtmlNode> after = new ArrayList<>(), kept = new ArrayList<>(0);
        for (HtmlNode n = b; n != top; n = n.parent()) {
            List<HtmlNode> level = new ArrayList<>(0);
            if (!(n instanceof HtmlText)) take(n.children().isEmpty() ? null : n.children().getFirst(), to, after, level, text, cells, own);
            kept.addAll(0, level);
            to = n;
        }
        take(from, to, gone, spared, text, cells, own);
        gone.addAll(after);
        spared.addAll(kept);
    }

    /** 兄弟 {@code [n, end)} を、外す物 {@code out} に足す。範囲 {@code own} の外の節は {@code left} に足して残し、それを囲む行内の要素も残す。 */
    private void take(@Nullable HtmlNode n, @Nullable HtmlNode end, List<HtmlNode> out, List<HtmlNode> left, EditText text, boolean cells, @Nullable Bounds own) {
        for (; n != null && n != end; n = (HtmlNode) n.getNextSibling()) {
            boolean ends = own != null && (holds(n, own.end.node()) || own.start != null && holds(n, own.start.node()) || ending != null && holds(n, ending.node()));
            if (own != null && !ends && isOutside(n, own)) {
                (EditParagraph.blank(n) ? out : left).add(n);
                continue;
            }
            if ((ends || keeps != null) && !n.children().isEmpty()) {
                List<HtmlNode> inner = new ArrayList<>(), kept = new ArrayList<>(0);
                take(n.children().getFirst(), null, inner, kept, text, cells, own);
                boolean stays = keeps != null && keeps.test(n);
                BoxKind k = kept.isEmpty() ? null : text.box(n).kind;
                if (stays || k == BoxKind.INLINE || k == BoxKind.CONTENTS) {
                    out.addAll(inner);
                    left.addAll(stays ? List.of(n) : kept);
                    continue;
                }
                carried.addAll(kept);
            }
            BoxNode b = cells ? text.box(n) : null;
            if (b == null || !isTablePart(b.kind)) out.add(n);
            else if (b.kind == BoxKind.TABLE_CELL || b.kind == BoxKind.TABLE_CAPTION) {
                out.addAll(n.children());
                cleared.add(n);
            } else for (HtmlNode c : n.children()) if (!(c instanceof HtmlText)) take(c, (HtmlNode) c.getNextSibling(), out, left, text, true, own);
        }
    }

    /** 節 {@code n} の全体が、範囲 {@code own} の外にあるか。 */
    private static boolean isOutside(HtmlNode n, Bounds own) {
        return own.start != null && DomSelectionNav.compare(DomSelectionNav.afterNode(n), own.start) <= 0 || DomSelectionNav.compare(own.end, DomSelectionNav.beforeNode(n)) <= 0;
    }

    private static boolean isTablePart(BoxKind k) {
        return switch (k) {
            case TABLE_ROW_GROUP, TABLE_ROW, TABLE_CELL, TABLE_CAPTION, TABLE_COLUMN -> true;
            default -> false;
        };
    }

    private Move move(EditText text, DomPoint stop, @Nullable Bounds own) {
        Item stops = tail.line().item(tail.line().lineEnd(b) - 1);
        HtmlNode closed = null, emptied = null;
        for (HtmlNode n = (ending != null && ending.kind() == EditParagraph.HOLDER ? ending : stops).box(); n != null && !holds(n, follow) && !holds(n, headBlock); ) {
            closed = n;
            n = text.cluster(n.parent(), tailBlock);
        }
        HtmlNode last = closed != null ? closed : stops.node();
        for (HtmlNode n = tailBlock; n != tail.cell() && !holds(n, lead) && !holds(n, follow) && !holds(n, headBlock); n = n.parent()) emptied = n;
        WhiteSpace was = tail.block().box.style.facts.whiteSpace, now = text.box(into).style.facts.whiteSpace;
        boolean shows = was.collapses() && !now.collapses() || !was.preservesNewlines() && now.preservesNewlines();
        byte rewrites = shows ? EditParagraph.TEXT : now.collapses() && !was.collapses() ? EditParagraph.KEPT : -1;
        HtmlNode source = DomSelectionNav.isAncestor(tailBlock, headBlock) ? common(common(stop.node(), headBlock), last) : tailBlock, first = next.node();
        for (HtmlNode n : spared.reversed()) if (holds(source, n) && DomSelectionNav.compare(own.end, DomSelectionNav.beforeNode(n)) <= 0) first = n;
        return new Move(source, first, closed, emptied, rewrites,
                shows ? EditSpaces.within(text, tail.line(), b, tail.line().lineEnd(b), last) : List.of(), own != null && emptied != null ? behind(last, emptied) : List.of());
    }

    /** 外すブロック {@code emptied} の中の、移す行の最後の節 {@code last} より後ろの、平文に出ない節（行を終える物は除く）。 */
    private List<HtmlNode> behind(HtmlNode last, HtmlNode emptied) {
        List<HtmlNode> out = new ArrayList<>(0);
        HtmlNode from = DomSelectionNav.following(last, false), stop = DomSelectionNav.following(emptied, false);
        if (ending != null && !holds(last, ending.node())) {
            EditText.unseen(from, ending.node(), out);
            from = DomSelectionNav.following(ending.node(), false);
        }
        EditText.unseen(from, stop, out);
        return out;
    }

    /** 移す行を終える物が、丸ごと移す塊の中にあるか（一緒に移り、後ろに次の行が来れば、そのまま行を割る）。 */
    private boolean closes() {
        return ending != null && move.closed != null && holds(move.closed, ending.node());
    }

    /**
     * 残る行のあるブロック {@code home} に直に、行内の中身が隣り合うか: 範囲の端のある部分（{@code levels}）が、{@code dir} の側では範囲の外に何も残さず
     * （端は {@code at}）、その隣が行内の中身の段落。前の段落が空の行の置き場で終わるなら、それが行を割る。
     */
    private static boolean touches(List<Level> levels, EditBlock home, int at, int dir) {
        for (Level l : levels) {
            if (l.block() != home) continue;
            int i = l.index() + dir;
            return at == (dir < 0 ? l.partBase() : l.partBase() + l.part().length()) && i >= 0 && i < home.parts.length
                    && home.parts[i] instanceof EditParagraph p && !p.solid && (dir > 0 || !p.closed());
        }
        return false;
    }

    private Removed removed() {
        List<HtmlNode> emptied = new ArrayList<>(0);
        if (move != null && move.emptied != null) for (HtmlNode n = tailBlock; n != move.emptied.parent(); n = n.parent()) emptied.add(n);
        if (move != null && ending != null && ending.raw() < 0 && !closes()) emptied.add(ending.node());
        return new Removed(gone, carried, emptied);
    }

    // ---- 書く ----

    private void run() {
        for (HtmlNode n : carried) tree.insert(lo.node() instanceof HtmlText t ? DomSelectionNav.afterNode(t) : lo, n); // 節の残りは、範囲と一緒に消える
        clear();
        HtmlNode last = move == null ? null : move();
        if (holds) hold();
        else if (divides) tree.insert(last != null ? DomSelectionNav.afterNode(last) : tree.lift(EditParagraph.end(prior), into), tree.element("br"));
        if (opens) tree.insert(lo, tree.element("br"));
        if (tailHolds) tree.insert(new DomPoint(hi.node(), 0), tree.element("br")); // セルの中の、範囲の終わりより前には何も残らない
        for (HtmlNode cell : cleared) tree.insert(cell, tree.element("br"), null);
        respace();
    }

    private void clear() {
        if (lo.node() == hi.node() && lo.node() instanceof HtmlText t) {
            tree.replace(t, lo.offset(), hi.offset() - lo.offset(), "");
            return;
        }
        if (lo.node() instanceof HtmlText t) tree.replace(t, lo.offset(), t.getLength() - lo.offset(), "");
        if (hi.node() instanceof HtmlText t) tree.replace(t, 0, hi.offset(), "");
        for (HtmlNode n : gone) tree.remove(n);
    }

    /** 終わる行の残りを始めの行の後ろへ移し、最後に移した節を返す（行を終える改行は移さない）。 */
    private HtmlNode move() {
        EditParagraph line = tail.line();
        int end = line.lineEnd(b), cut = Math.max(next.raw(), 0); // cut: 範囲と一緒に消えた、次の節の始めの文字
        Item last = line.item(end - 1);
        int rest = last.rawEnd() - (last.node() == next.node() ? cut : 0);
        if (ending != null && !closes()) {
            if (ending.raw() < 0) tree.remove(ending.node());
            else tree.replace((HtmlText) ending.node(), ending.raw() - (ending.node() == next.node() ? cut : 0), ending.rawEnd() - ending.raw(), "");
        }
        if (last.isText() && (ending == null || ending.node() != last.node())) { // 後ろの描かれない空白は持っていかない
            HtmlText t = (HtmlText) last.node();
            tree.replace(t, rest, t.getLength() - rest, "");
        }
        if (end == line.length() && end > b + EditSpaces.count(right) && line.trailing() != null) {
            tree.replace((HtmlText) last.node(), rest - last.rawEnd() + last.raw(), last.rawEnd() - last.raw(), EditSpaces.HARD);
        }
        HtmlNode stop = EditTree.childAt(tree.lift(move.closed != null ? DomSelectionNav.afterNode(move.closed) : last.isText()
                ? new DomPoint(last.node(), Math.min(rest, ((HtmlText) last.node()).getLength())) : DomSelectionNav.afterNode(last.node()), move.source));
        DomPoint first = tree.lift(move.first instanceof HtmlText ? new DomPoint(move.first, 0) : DomSelectionNav.beforeNode(move.first), move.source);
        if (move.rewrites >= 0) convert(line, b, end); // 行の後ろの文字は、もう別の節にある
        HtmlNode ref = EditTree.childAt(tree.lift(prior != null ? EditParagraph.end(prior) : lo, into)), moved = null;
        for (HtmlNode n = EditTree.childAt(first), after; n != stop; n = after) {
            after = (HtmlNode) n.getNextSibling();
            tree.insert(into, n, ref);
            moved = n;
        }
        for (HtmlNode n : move.behind) tree.insert(into, n, ref);
        if (move.emptied != null) tree.remove(move.emptied);
        return moved;
    }

    /** 移す文字を、空白の扱いの違うブロックでも同じに見える文字列にする。 */
    private void convert(EditParagraph line, int from, int to) {
        tree.drop(move.hidden, null);
        for (int k = from, end; k < to; k = end) {
            Item it = line.item(k);
            end = k + 1;
            while (end < to && line.item(end).node() == it.node()) end++;
            if (it.kind() != move.rewrites) continue;
            HtmlText t = (HtmlText) it.node();
            String shown = line.text.substring(k, end);
            tree.rewrite(t, 0, t.getLength(), move.rewrites == EditParagraph.KEPT ? EditSpaces.visibleIn(shown) : shown);
        }
    }

    // ---- 空の行 ----

    /**
     * 空になった行に、キャレットの置き場の {@code <br>} を置く。残ったのが属性の無い {@code div} だけなら、その {@code div} も外す（Chrome と同じ。
     * 行内の要素の中の {@code div} は残す: {@code <br>} だけにすると、前の行に加わる）。
     */
    private void hold() {
        HtmlNode br = tree.element("br");
        tree.insert(lo.node() instanceof HtmlText t ? tree.lift(lo, t.parent()) : lo, br);
        if (!alone) return;
        dropBlanks(br);
        if (hollow || exact && !only(br)) return; // 空の行で終わった選択か、ブロックに残す節がある
        for (HtmlNode b = headBlock; b != bare && only(b); b = br.parent()) {
            tree.insert(b.parent(), br, b);
            tree.remove(b);
            dropBlanks(br);
        }
    }

    /** {@code n} の兄弟のうち、描かれない空白の節を外す。 */
    private void dropBlanks(HtmlNode n) {
        for (HtmlNode c : List.copyOf(n.parent().children())) if (c != n && EditParagraph.blank(c)) tree.remove(c);
    }

    private static boolean only(HtmlNode n) {
        for (HtmlNode c : n.parent().children()) if (c != n && !EditParagraph.blank(c)) return false;
        return true;
    }

    // ---- 空白 ----

    /** つながった所・行の端に来た所の空白を、消えない書き方にする。 */
    private void respace() {
        if (prior != null && prior.isText() && next != null && next.isText() && (!across || join)) {
            HtmlText p = (HtmlText) prior.node(), n = (HtmlText) next.node();
            boolean beside = p.getNextSibling() == n;
            if (beside) { // 隣に来た文字の節は 1 つにまとめる
                tree.join(p, n);
            }
            if (beside || p == n) {
                int at = prior.rawEnd(), from = left != null ? left.raw() : at, to = right != null ? at + right.rawEnd() - right.raw() : at;
                Ends start = new Ends(left != null ? leftStart : rightStart, from == 0), end = new Ends(right != null ? rightEnd : leftEnd, to == p.getLength());
                String s = EditSpaces.join(left, "", right, start, end).text();
                tree.rewrite(p, from, to, s);
                if (EditSpaces.hard(s)) tree.drop(beyond, null);
                return;
            }
        }
        boolean soft = false; // 前の空白が、後ろの空白をまとめて消すか
        if (left != null) {
            String s = EditSpaces.join(left, "", null, Ends.of(leftStart), Ends.of(leftEnd)).text();
            soft = !leftEnd && !EditSpaces.hard(s);
            tree.rewrite(left.node(), left.raw(), left.rawEnd(), s);
        }
        if (right != null) {
            int at = lo.node() == right.node() ? lo.offset() : 0; // 節の中の、範囲より前の描かれない空白の後ろ
            String s = EditSpaces.join(null, "", right, Ends.of(rightStart || soft), Ends.of(rightEnd)).text();
            tree.rewrite(right.node(), at, at + right.rawEnd() - right.raw(), s);
            if (EditSpaces.hard(s)) tree.drop(beyond, null);
        }
    }
}
