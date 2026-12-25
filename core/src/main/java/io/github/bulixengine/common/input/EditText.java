package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.EditBlock.Place;
import io.github.bulixengine.common.input.EditParagraph.Item;
import io.github.bulixengine.core.box.BoxKind;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集の根の平文と、その位置と DOM の境界点の対応（M6a-9）。キャレットの移動・単語・行・削除の範囲・ドラッグの移動・{@code EditState} と、
 * 描いた行からキャレットを出す {@link EditLines} が、全てこの 1 つの型から位置を引く。
 *
 * <p>レイアウトの入力の箱（{@link BoxNode}）の純粋な関数で、不変。空白がまとまるか・何がブロックか・何が 1 つの物かは箱の値で決まるので、
 * 画面に見える文字と平文の文字は必ず 1 対 1 になる。箱の木は変わらない部分木を同じ参照で使い回すので、同じ箱のブロックは前回のものを使い、1 回の
 * 編集で作り直すのは変わった段落と祖先だけ（{@link EditBlock}）。</p>
 *
 * <p>平文は、見える文字・行を割る改行・物を表す {@link EditParagraph#OBJECT} を文書の順につないだもの。段落の間には境目の改行が 1 つある。空の行の置き場
 * （後ろに何も続かないので行を割らない {@code <br>}）は文字を足さない。こうすると平文の 1 つの位置が、見える 1 つのキャレットの位置に当たる。</p>
 */
final class EditText {
    /**
     * 平文の {@code [from, to)} を消すことと、{@code beforeinput} へ渡すその範囲。{@code fills} なら、消した所へ文字が入る（丸ごと覆った表も 1 つの物として
     * 消さず、セルを残す）。
     */
    record Cut(int from, int to, boolean fills, DomPoint start, DomPoint end) { }

    /** ある位置までのブロックの列の 1 つ: ブロック、その始めの平文の位置、位置のある部分の番号。 */
    record Level(EditBlock block, int base, int index) {
        EditPart part() {
            return block.parts[index];
        }

        /** 位置のある部分の始めの平文の位置。 */
        int partBase() {
            return base + block.start[index];
        }

        int end() {
            return base + block.length();
        }

        HtmlNode node() {
            return block.box.node;
        }

        /** 表のセルか見出しか（中の行は、外の行とつながらない）。 */
        boolean isCell() {
            return block.box.kind == BoxKind.TABLE_CELL || block.box.kind == BoxKind.TABLE_CAPTION;
        }
    }

    /**
     * 範囲の端の行: 行を直に持つブロック {@code block} の {@code index} 番目の部分（段落か、範囲が丸ごと覆う表）と、その始めの平文の位置。
     * {@code cell} は行のあるセル（無ければ編集の根）、{@code depth} は編集の根からのブロックの深さ。
     */
    record Row(EditBlock block, int index, int base, HtmlNode cell, int depth) {
        EditPart part() {
            return block.parts[index];
        }

        EditParagraph line() {
            return (EditParagraph) part();
        }

        int end() {
            return base + part().length();
        }

        boolean isTable() {
            return part() instanceof EditBlock;
        }

        /** 1 行を占める物の行か（{@link #solid} は、丸ごと消す表も数える）。 */
        boolean object() {
            return !isTable() && line().solid;
        }

        boolean solid() {
            return isTable() || line().solid;
        }

        boolean island() {
            return !isTable() && line().island;
        }

        /** 同じブロックの、すぐ前（{@code dir} が負）か後ろの段落（無ければ null）。 */
        @Nullable
        private EditParagraph beside(int dir) {
            int i = index + dir;
            return i >= 0 && i < block.parts.length && block.parts[i] instanceof EditParagraph p ? p : null;
        }

        /** 同じブロックの、すぐ前（{@code dir} が負）か後ろが行内の中身か。 */
        boolean inline(int dir) {
            EditParagraph p = beside(dir);
            return p != null && !p.solid;
        }

        /**
         * 1 行を占める物のこの行と、すぐ前（{@code dir} が負）か後ろの行内の中身との境目が、物があるために生じただけの改行か（物が消えれば無くなる。前の行が
         * 自分の {@code <br>} で終わっていれば、その改行は残る）。
         */
        boolean abuts(int dir) {
            return inline(dir) && (dir > 0 || !beside(dir).closed());
        }

        /** 平文の {@code at} が、同じセルの中の位置か。 */
        boolean reaches(EditText text, int at) {
            return at >= 0 && at <= text.length() && text.cell(at) == cell;
        }
    }

    final EditBlock root;

    private EditText(EditBlock root) {
        this.root = root;
    }

    /** 箱 {@code host} の編集の根の平文。{@code prev} は前回のもの（箱が同じ部分をそのまま使う）。 */
    static EditText of(BoxNode host, @Nullable EditText prev) {
        EditBlock b = EditBlock.host(host, prev != null && prev.host() == host.node ? prev.root : null);
        return prev != null && prev.root == b ? prev : new EditText(b);
    }

    HtmlNode host() {
        return root.box.node;
    }

    int length() {
        return root.length();
    }

    Place place(int offset) {
        return root.place(Math.clamp(offset, 0, length()), 0);
    }

    /** 位置 {@code offset} の段落までのブロックの列（外側から。最後のブロックが段落を直に持つ）。 */
    List<Level> levels(int offset) {
        List<Level> out = new ArrayList<>(4);
        EditBlock b = root;
        for (int base = 0; ; ) {
            int i = b.partAt(offset - base);
            out.add(new Level(b, base, i));
            base += b.start[i];
            if (!(b.parts[i] instanceof EditBlock inner)) return out;
            b = inner;
        }
    }

    /** 範囲 {@code [from, to)} の端 {@code offset} の行（範囲が丸ごと覆う表の中なら、一番外のその表の行）。 */
    Row row(int offset, int from, int to) {
        List<Level> levels = levels(offset);
        HtmlNode cell = host();
        for (int i = 0; ; i++) {
            Level l = levels.get(i);
            if (l.isCell()) cell = l.node();
            int base = l.partBase();
            boolean table = l.part() instanceof EditBlock b && EditBlock.isTable(b.box.kind) && from < to && from <= base && base + b.length() <= to;
            if (table || i == levels.size() - 1) return new Row(l.block(), l.index(), base, cell, i);
        }
    }

    /** 位置 {@code offset} のある、一番内側の表のセルか見出し（無ければ編集の根）。 */
    HtmlNode cell(int offset) {
        return row(offset, 0, 0).cell();
    }

    /** 編集の根の中の節 {@code node} の箱（DOM を変える前だけ引ける。箱の子は DOM の子と同じ順に並ぶ）。 */
    BoxNode box(HtmlNode node) {
        return node == host() ? root.box : box(node.parent()).children.get(node.indexInParent());
    }

    /** 節 {@code node} を囲む、ブロック {@code block} の中の一番内側の行内の塊（{@code node} 自身も。無ければ null。DOM を変える前だけ引ける）。 */
    @Nullable
    HtmlNode cluster(HtmlNode node, HtmlNode block) {
        HtmlNode n = node;
        while (n != block && !box(n).kind.atomicInline()) n = n.parent();
        return n == block ? null : n;
    }

    /** 節 {@code from} と {@code to}（{@code from} の後ろ）の間の、中身が無くても行を分けるブロック（{@code a<div></div>b}。無ければ null）。 */
    @Nullable
    HtmlNode divider(HtmlNode from, HtmlNode to) {
        for (HtmlNode n = DomSelectionNav.following(from, false); n != null && n != to; n = DomSelectionNav.following(n, true)) {
            BoxNode b = box(n);
            if (b.kind == BoxKind.NONE) return null;
            if (EditBlock.isBlock(b) && !EditBlock.isAside(b) && !DomSelectionNav.isInside(n, to)) return n;
        }
        return null;
    }

    /**
     * 節 {@code n} から {@code stop} の手前までの、平文に出ない節（描かれない要素・注釈・中身の無い要素。描かれない空白は除く）を、文書の順に {@code out} へ足す。
     * {@code n} と {@code stop} の間に、平文に出る物は無いこと。{@code stop} を囲む要素は、中だけを見る。
     */
    static void unseen(@Nullable HtmlNode n, @Nullable HtmlNode stop, List<HtmlNode> out) {
        while (n != null && n != stop) {
            boolean around = stop != null && DomSelectionNav.isInside(n, stop);
            if (!around && !EditParagraph.blank(n)) out.add(n);
            n = DomSelectionNav.following(n, around);
        }
    }

    /** 平文の {@code [from, to)} の中の最初の物（{@code dir} が負なら最後の物。段落の境目だけなら null）。 */
    @Nullable
    Item item(int from, int to, int dir) {
        for (int k = dir < 0 ? to - 1 : from; from <= k && k < to; k += dir) {
            Place p = place(k);
            if (p.at() < p.line().length()) return p.line().item(p.at());
        }
        return null;
    }

    /** 平文の {@code [from, to)} の中の、平文の文字では見分けの付かない節: 1 つの物（どれも {@link EditParagraph#OBJECT}）と、間の平文に出ない節。文書の順。 */
    List<HtmlNode> things(int from, int to) {
        List<HtmlNode> out = new ArrayList<>(0);
        HtmlNode prev = null;
        for (int k = from, end; k < to; k = end) {
            Place p = place(k);
            Item it = p.line().item(p.at());
            end = Math.max(k + 1, p.base() + p.line().runEnd(p.at()));
            if (it == null || it.node() == prev) continue;
            if (prev != null) unseen(DomSelectionNav.following(prev, false), it.node(), out);
            if (it.isObject()) out.add(it.node());
            prev = it.node();
        }
        return out;
    }

    /** 平文の {@code at} の物（段落の終わりなら、最後の物か空の行の置き場）の節。範囲の外なら null。 */
    @Nullable
    HtmlNode nodeAt(int at) {
        if (at < 0 || at > length()) return null;
        Place p = place(at);
        Item it = p.line().item(p.at());
        return (it != null ? it : p.line().item(p.at() - 1)).node();
    }

    /**
     * 位置 {@code at} で中身の終わる（{@code dir} が負: 前の物か空の行の置き場を含み、後ろの物を含まない）か始まる（後ろの物を含み、前の物を含まない）、
     * 一番外の行内の塊（無ければ null）。
     */
    @Nullable
    HtmlNode clusterAt(int at, int dir) {
        Place p = place(at);
        boolean ends = p.at() == p.line().length();
        Item here = p.line().item(p.at()), in = dir > 0 || ends && here != null ? here : p.line().item(p.at() - 1);
        HtmlNode out = nodeAt(dir > 0 ? at - 1 : ends ? at + 1 : at), outer = null, n = in == null ? null : in.box();
        for (; n != null && (out == null || !DomSelectionNav.isInside(n, out)); n = cluster(n.parent(), p.block().box.node)) outer = n;
        return outer;
    }

    /** {@code [from, to)} の始めから、同じ行の 1 つの文字の節の中に続く分の終わり（物や段落の境目から始まるなら {@code from}）。 */
    int sameText(int from, int to) {
        Place p = place(from);
        return p.base() + p.line().sameText(p.at(), Math.min(p.line().length(), to - p.base()));
    }

    /** 平文の {@code [from, to)}。 */
    String text(int from, int to) {
        StringBuilder out = new StringBuilder(Math.max(0, to - from));
        for (int at = from; at < to; ) {
            Place p = place(at);
            int end = Math.min(p.line().length(), to - p.base());
            out.append(p.line().text, p.at(), end);
            at = p.base() + end;
            if (at < to) {
                out.append('\n'); // 段落の境目
                at++;
            }
        }
        return out.toString();
    }

    String text() {
        return text(0, length());
    }

    /** 平文の {@code at} 番目の文字（段落の境目は改行）。 */
    char charAt(int at) {
        Place p = place(at);
        return p.at() < p.line().length() ? p.line().text.charAt(p.at()) : '\n';
    }

    // ---- 位置 ↔ DOM ----

    /**
     * 位置 {@code offset} のキャレットの境界点（同じ行の前の文字の終わりを先に選ぶ。行の始めなら後ろの文字の始め、空の行なら {@code <br>} の前、
     * 隣に文字が無ければ物の後ろか前。Chrome と同じ）。
     */
    DomPoint caretAt(int offset) {
        return pointAt(offset, true);
    }

    /** 位置 {@code offset} の境界点。{@code before} なら前の文字の終わり、でなければ後ろの文字の始めを先に選ぶ（同じ行の中だけ）。 */
    DomPoint pointAt(int offset, boolean before) {
        Place p = place(offset);
        return p.line().point(p.at(), before);
    }

    /** 編集の根の先頭または末尾のキャレットの境界点。 */
    DomPoint edge(boolean end) {
        return caretAt(end ? length() : 0);
    }

    /** 境界点 {@code pt} の段落と位置。 */
    Place place(DomPoint pt) {
        return root.locate(pt, 0);
    }

    /** 境界点 {@code pt} の平文の位置。 */
    int offsetOf(@Nullable DomPoint pt) {
        return pt == null ? 0 : place(pt).offset();
    }

    /** 境界点 {@code pt} が 1 つの物（画像・編集できない部分ほか）の中なら、その物の平文の位置（無ければ -1）。 */
    int objectAround(DomPoint pt) {
        Place p = place(pt);
        for (int k = Math.max(0, p.at() - 1); k <= p.at(); k++) {
            Item it = p.line().item(k);
            if (it != null && it.isObject() && DomSelectionNav.isInside(it.node(), pt.node())) return p.base() + k;
        }
        return -1;
    }

    /** 画像ほかの物の中の点なら、その物の手前（中身の始め）か後ろの点（ほかはそのまま。編集できない部分の中の点も）。 */
    private DomPoint outside(DomPoint pt) {
        int at = DomSelectionNav.editable(host(), pt.node()) ? objectAround(pt) : -1;
        if (at < 0) return pt;
        Place p = place(at);
        Item it = p.line().item(p.at());
        return pt.node() == it.node() && pt.offset() == 0 ? EditParagraph.before(it) : EditParagraph.after(it);
    }

    /** 選択 {@code sel} の {@link #editRange(DomPoint, DomPoint, DomPoint)}。 */
    DomPoint @Nullable [] editRange(HtmlSelection sel) {
        return editRange(DomSelectionNav.startPoint(sel), DomSelectionNav.endPoint(sel), DomSelectionNav.anchorPoint(sel));
    }

    /**
     * 選択 {@code start}〜{@code end} のうち編集が変える範囲 {始点, 終点}（Chrome の実測どおり）: 終点が編集できない部分（島）の中なら、その島の手前まで（見えて
     * いる選択の終わりと同じ所）。始点か {@code anchor} が島の中なら、編集は何も変えない（null）。
     */
    DomPoint @Nullable [] editRange(DomPoint start, DomPoint end, DomPoint anchor) {
        DomPoint s = outside(start), e = outside(end);
        if (!DomSelectionNav.editable(host(), s.node()) || !DomSelectionNav.editable(host(), anchor.node())) return null;
        if (!DomSelectionNav.editable(host(), e.node())) {
            int island = objectAround(e);
            if (island < 0) return null;
            e = caretAt(island);
            if (DomSelectionNav.compare(s, e) > 0) e = s;
        }
        return new DomPoint[] {s, e};
    }

    // ---- 行 ----

    /** 位置 {@code at} の行の始め。 */
    int lineStart(int at) {
        Place p = place(at);
        return p.base() + p.line().lineStart(p.at());
    }

    /** 位置 {@code at} の行の終わり。 */
    int lineEnd(int at) {
        Place p = place(at);
        return p.base() + p.line().lineEnd(p.at());
    }

    /** 位置 {@code at} の行に何も無いか。 */
    boolean isEmptyLine(int at) {
        return lineStart(at) == lineEnd(at);
    }

    // ---- 移動 ----

    /** 1 文字（コードポイント）進む。 */
    private int step(int at, int dir) {
        Place p = place(at);
        int to = p.base() + TextEditing.step(p.line().text, p.at(), dir);
        return to != at ? to : Math.clamp((long) at + dir, 0, length()); // 段落の端からは隣の段落へ
    }

    /**
     * 矢印のキーで {@code at} から 1 つ進んだ位置（進めなければ {@code at}）。1 行を占める編集できない部分の隣には止まらない（Chrome と同じ）。
     * 隣の行の端と同じ境界点でしか表せない位置（{@code <hr>} と画像の間）も、そちらの位置に数えて飛ばす。
     */
    int move(int at, int dir) {
        for (int from = at, to = step(at, dir); to != from; from = to, to = step(to, dir)) {
            if (!place(to).line().island && offsetOf(caretAt(to)) == to) return to;
        }
        return at;
    }

    /**
     * 単語 1 つ進む（Windows の Chrome）: 後ろは単語の始め、前は次の単語の始め（語とその後ろの空白を越える。空白の上なら空白だけ）。行の始めと
     * 終わりでは止まり、そこからは隣の行へ 1 つだけ移る。
     */
    int stepWord(int at, int dir) {
        Place p = place(at);
        String s = p.line().text;
        if (dir < 0) {
            int from = p.line().lineStart(p.at());
            return p.at() == from ? move(at, -1) : p.base() + from + TextEditing.wordStart(s.substring(from, p.at()), p.at() - from);
        }
        int to = p.line().lineEnd(p.at()), i = p.at();
        if (i == to) return move(at, 1);
        if (!EditParagraph.isSpace(s.charAt(i))) i += TextEditing.wordEnd(s.substring(i, to), 0);
        while (i < to && EditParagraph.isSpace(s.charAt(i))) i++;
        return p.base() + i;
    }

    /** {@code at} を含む単語の範囲（ダブルクリック。行をまたがない）。 */
    int[] wordRange(int at) {
        Place p = place(at);
        int from = p.line().lineStart(p.at());
        int[] r = TextEditing.wordRange(p.line().text.substring(from, p.line().lineEnd(p.at())), p.at() - from);
        return new int[] {p.base() + from + r[0], p.base() + from + r[1]};
    }

    // ---- 削除の範囲 ----

    /**
     * キャレット {@code at} から {@code dir} の向きへ 1 つ（{@code word} なら 1 語）消す範囲（消す物が無いか、表のセルの境目なら null）。
     */
    @Nullable
    Cut deletion(int at, int dir, boolean word) {
        int to = step(at, dir), lo = Math.min(at, to), hi = Math.max(at, to);
        if (to == at || cell(lo) != cell(hi)) return null;
        Place a = place(lo), b = place(hi);
        if (a.line().solid || b.line().solid) return objectDeletion(dir, a, b);
        if (a.line() != b.line()) return new Cut(lo, hi, true, caretAt(lo), b.startsBlock() ? new DomPoint(b.block().box.node, 0) : caretAt(hi));
        Item it = a.line().item(a.at());
        if (it.isObject()) return new Cut(lo, hi, true, EditParagraph.before(it), EditParagraph.after(it));
        if (word && charAt(lo) != '\n') {
            to = stepWord(at, dir);
            lo = Math.min(at, to);
            hi = Math.max(at, to);
        }
        return new Cut(lo, hi, true, pointAt(lo, false), caretAt(hi));
    }

    /**
     * {@link #deletion} のうち、1 行を占める物に触れるもの: 同じ行の物か、隣り合う行 {@code a} と {@code b} の境目を越える。境目の改行は、物と一緒にしか
     * 消えない。隣の行が空なら、物ではなくその行が消え、物の横から物と反対の向きへは、隣の行の端へ移るだけ（範囲は空）。{@code <hr>} だけは、どちらでも
     * {@code <hr>} の方が消える（Chrome と同じ）。
     */
    private Cut objectDeletion(int dir, Place a, Place b) {
        boolean crosses = a.line() != b.line(), next = dir > 0 ? b.line().solid : !a.line().solid; // next: 消す物は後ろの行
        Place own = !crosses || !next ? a : b, other = own == a ? b : a;
        Item it = own.line().item(0);
        if (crosses && !other.line().solid && !own.line().island && !"hr".equals(it.node().tag)) {
            boolean empty = isEmptyLine(other.offset());
            if (empty || dir < 0 == next) return new Cut(empty ? a.offset() : other.offset(), empty ? b.offset() : other.offset(), true, caretAt(a.offset()), caretAt(b.offset()));
        }
        Row row = row(own.base(), 0, 0);
        boolean above = crosses && next; // 前の行との境目を越える
        int[] r = objectLines(row, row, crosses ? next : row.abuts(-1), row.island() || row.inline(1) && (above ? row.inline(-1) : row.abuts(-1)));
        return new Cut(r[0], r[1], true, EditParagraph.before(it), EditParagraph.after(it));
    }

    /**
     * 行 {@code p} から {@code q} までが消えたとき、残る両側（物の行なら、その外側の隣）が同じブロックの行内の中身で、1 つの行につながるか（表の両側は
     * つながない）。
     */
    private boolean meets(Row p, Row q) {
        return p.block() == q.block() && !p.isTable() && !q.isTable() && (!p.solid() || p.abuts(-1)) && (!q.solid() || q.inline(1));
    }

    /**
     * 1 行を占める物の行 {@code p} から {@code q} まで（同じ行でもよい）を消す範囲。{@code meet} なら、両側の 2 つの行をつなぐ（編集できない物の隣には
     * 止まれないので、1 つだけなら必ずつなぐ）。ほかは行ごと消し、キャレットは次の行の始めに残る（{@code back} なら前の行の終わり。その側に行が無ければ反対の
     * 側で、前の行が自分の {@code <br>} で終わっていれば、空の行に残る。どれも Chrome の実測どおり）。
     */
    private int[] objectLines(Row p, Row q, boolean back, boolean meet) {
        int from = p.base(), to = q.end();
        boolean first = !p.reaches(this, from - 1), last = !q.reaches(this, to + 1), closed = p.inline(-1) && !p.abuts(-1);
        return new int[] {!first && (meet || back || last && !closed) ? from - 1 : from, !last && (meet || !back || first) ? to + 1 : to};
    }

    /**
     * 選択 {@code [from, to)} を文字列 {@code in} に替える編集（消すだけなら空）が消す範囲（消す物が無ければ、キャレットの残る位置）。{@code start}・
     * {@code end} は {@code beforeinput} へ渡す範囲。
     */
    Cut selected(int from, int to, String in, DomPoint start, DomPoint end) {
        boolean fills = !in.isEmpty() && in.charAt(0) != '\n';
        int[] r = from < to ? selected(from, to, in, fills) : new int[] {from, from};
        return new Cut(r[0], r[1], fills, start, end);
    }

    /**
     * {@link #selected} の範囲。選んだ範囲そのもので、違うのは 1 行を占める物の横だけ（Chrome のキーボードの選択の実測どおり）:
     * <ul>
     *   <li>物で始まり物で終わる選択は、行ごと消す（{@link #objectLines}）。丸ごと選んだ表は、空の行を残す。</li>
     *   <li>覆った物の両側に残るのが同じブロックの行内の中身なら、前後の行はつながる。</li>
     *   <li>物の隣の改行は物と一緒にしか消えないので、物の後ろから始まる選択は次の行の始めから。その行に何も残らなければ、行ごと消える（前の物の手前で
     *   終わる選択も同じ）。入れる文字の行を物と分ける改行は残す。2 つの物の間から始まる選択は、後ろの物の前から。</li>
     * </ul>
     */
    private int[] selected(int from, int to, String in, boolean fills) {
        Row p = edge(from, from, to, fills), q = edge(to, from, to, fills);
        if (p.object() && from == p.end() && p.beside(1) != null && !p.inline(1)) return selected(from + 1, to, in, fills);
        if (from == to) return new int[] {from, from};
        boolean left = p.object() && from == p.base(), right = q.object() && to == q.end();
        if (left && right) return objectLines(p, q, p.abuts(-1), p.part() == q.part() && p.island() || meets(p, q));
        boolean meet = left == p.object() && right == q.object() && meets(p, q);
        boolean rest = q.object() ? !right : !q.isTable() && to < lineEnd(to), ends = !in.isEmpty() && !in.endsWith("\n"); // ends: 入れる文字が、終わりの行の前に来る
        int lo = from, hi = to;
        if (left && meet) lo = beyond(p, from, -1);
        else if (!left && p.object() && (rest || fills)) lo = beyond(p, from, 1);
        if (right && meet) hi = beyond(q, to, 1);
        else if (!right && q.object() && ends) hi = beyond(q, to, -1);
        return lo <= hi ? new int[] {lo, hi} : new int[] {from, from};
    }

    /** 範囲 {@code [from, to)} の端 {@code offset} の行（{@code fills} なら、丸ごと覆う表も中のセルの行）。 */
    Row edge(int offset, int from, int to, boolean fills) {
        return fills ? row(offset, 0, 0) : row(offset, from, to);
    }

    /** 1 行を占める物の行 {@code r} の端 {@code at} の隣の行の端（同じセルに行が無ければ {@code at}）。 */
    private int beyond(Row r, int at, int dir) {
        return r.reaches(this, at + dir) ? at + dir : at;
    }
}
