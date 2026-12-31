package io.github.bulixengine.core.l2_document.dom.ranges_and_selection;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 文字の印（BX-393）: 文書の中のある文字を、内容ではなく由来で指す。編集が入れた文字と頁の書いた文字は、文字列も位置も長さも同じになり得るので、変わった後の文字列から
 * どちらかを当てることはできない。印は、文字の変わるたびに、変わった所を受け取って動く（{@link LivePositions}）。
 *
 * <ul>
 *   <li>指すのは、文字の節の文字・文字でない節（{@code <br>} や画像）・欄の値の範囲。空の範囲は、値の中の位置を指す。文字でない節の中身は見ない。</li>
 *   <li>すぐ前とすぐ後ろへ入った文字は、印の外。印の中へ入った文字も印ではなく、印が 2 つに割れる。{@code splitText} で分かれた文字は、分かれた先の節で指し、利用者の編集が隣の節へまとめた
 *   文字は、まとめた先の節で指す。</li>
 *   <li>一部でも消えるか書き替わった印は、もう何も指さない（同じ文字に書き替えても、書いたのは頁）。ただし、印より広い所を同じ文字列で書き直したのは、何も
 *   変わっていない。利用者の編集が消した分は、印が縮む（{@code HtmlText#edit}・{@link HtmlNode#taken}）。</li>
 *   <li>節は実体で指すので、節を動かしても、包んでも付いて行く。別の文書の節になれば、何も指さない。</li>
 *   <li>知らせの無い書き換え（欄の値の代入ほか）は、聞かれた時の文字全体が最後に知ったものと違うことで分かる。元の値に戻れば、また指す。</li>
 * </ul>
 */
public final class TextMark {
    /** 印の切れ 1 つ: 持ち主（文字の節か欄。文字でない節なら空の範囲）の {@code [start, end)} と、最後に知った持ち主の文字全体。 */
    private static final class Piece {
        final HtmlNode holder;
        String all;
        int start, end;

        Piece(HtmlNode holder, String all, int start, int end) {
            this.holder = holder;
            this.all = all;
            this.start = start;
            this.end = end;
        }
    }

    private final List<Piece> pieces = new ArrayList<>(1);
    private boolean lost;

    /** 文書 {@code document} の、まだ何も指さない印（{@link #add} で足す）。 */
    public TextMark(NodeDocument document) {
        LivePositions.of(document).add(this);
    }

    /** 欄 {@code field} の値の {@code [from, to)}。 */
    public TextMark(HtmlNode field, int from, int to) {
        this((NodeDocument) field.getOwnerDocument());
        add(field, from, to);
    }

    /** 節 {@code holder} の {@code [from, to)} を足す（文書の順に。文字でない節なら 0 と 0）。 */
    public void add(HtmlNode holder, int from, int to) {
        Piece last = pieces.isEmpty() ? null : pieces.getLast();
        if (last != null && last.holder == holder && from <= last.end) last.end = Math.max(last.end, to);
        else pieces.add(new Piece(holder, text(holder), from, to));
    }

    /** 持ち主の今の文字（文字でない節なら空）。 */
    private static String text(HtmlNode holder) {
        return holder.nodeType == NodeType.TEXT ? holder.text() : holder.definition().textEntry() ? holder.getAttributeOr("value", "") : "";
    }

    // ---- 聞く ----

    /** 指した文字が、{@code root} の中に、間に何も挟まずに全て残っているか。 */
    public boolean stands(HtmlNode root) {
        if (lost || pieces.isEmpty()) return false;
        Piece before = null;
        for (Piece p : pieces) {
            if (!root.contains(p.holder) || !p.all.equals(text(p.holder)) || before != null && !joined(before, p)) return false;
            before = p;
        }
        return true;
    }

    /** 指した文字の節が、文字を替えられないまま、{@code root} から外されたか（頁が節ごと組み直した）。 */
    public boolean dropped(HtmlNode root) {
        return !lost && pieces.stream().anyMatch(p -> !root.contains(p.holder));
    }

    /** {@code a} のすぐ後ろが {@code b} か: 間にあるのは、{@code b} を包む要素の始まりと、空の文字の節だけ。 */
    private static boolean joined(Piece a, Piece b) {
        if (a.holder == b.holder) return a.end == b.start;
        if (a.holder.nodeType == NodeType.TEXT && a.end < a.all.length() || b.start > 0) return false; // 欄は、ほかの節と並べば 1 つの物
        HtmlNode n = after(a.holder);
        while (n != null && n != b.holder && (n.contains(b.holder) || n.nodeType == NodeType.TEXT && n.text().isEmpty())) {
            n = n.children().isEmpty() ? after(n) : n.children().getFirst();
        }
        return n == b.holder;
    }

    /** 文書の順で、{@code n} とその中身の次の節。 */
    @Nullable
    private static HtmlNode after(HtmlNode n) {
        for (HtmlNode up = n; up != null; up = up.parent()) if (up.getNextSibling() != null) return (HtmlNode) up.getNextSibling();
        return null;
    }

    /** 指した文字を、利用者の編集が全部消したか（頁が壊した印は、そうではない）。 */
    public boolean emptied() {
        return !lost && pieces.isEmpty();
    }

    /** 指している文字の数。 */
    public int length() { return pieces.stream().mapToInt(p -> p.end - p.start).sum(); }

    public HtmlNode startNode() { return pieces.getFirst().holder; }

    public int start() { return pieces.getFirst().start; }

    public HtmlNode endNode() { return pieces.getLast().holder; }

    public int end() { return pieces.getLast().end; }

    // ---- 知らせ（{@link LivePositions}） ----

    void replaced(HtmlNode holder, String was, int from, int to, String s) {
        for (int i = pieces.size() - 1; i >= 0 && !lost; i--) if (pieces.get(i).holder == holder) replaced(i, was, from, to, s);
        join();
    }

    /** 間の文字が消えて隣り合った切れを、1 つに戻す（同じ文字の書き直しが印より広いかは、続いた文字の全体で見る）。 */
    private void join() {
        for (int i = pieces.size() - 1; i > 0; i--) {
            Piece a = pieces.get(i - 1), b = pieces.get(i);
            if (a.holder == b.holder && a.end == b.start) a.end = pieces.remove(i).end;
        }
    }

    private void replaced(int i, String was, int from, int to, String s) {
        Piece p = pieces.get(i);
        if (!p.all.equals(was)) { // 知らせの無い書き換えの後
            lost = true;
            return;
        }
        p.all = was.substring(0, from) + s + was.substring(to);
        int d = s.length() - (to - from);
        if (d == 0 && was.startsWith(s, from)) { // 同じ文字に書き直した
            boolean whole = from == 0 && to == was.length(), wider = from <= p.start && p.end <= to && (from < p.start || p.end < to);
            if (whole || wider) return;
        }
        if (to <= p.start && (to < p.start || from < to || p.start < p.end)) { // 前（空の範囲の所へ入った文字は、その後ろ）
            p.start += d;
            p.end += d;
        } else if (from < p.end) {
            if (from < to || from <= p.start) {
                lost = true;
                return;
            }
            Piece tail = new Piece(p.holder, p.all, from + s.length(), p.end + s.length());
            p.end = from;
            pieces.add(i + 1, tail);
        }
    }

    void moved(HtmlNode node, int start, HtmlNode to, int at) {
        for (int i = pieces.size() - 1; i >= 0; i--) {
            Piece p = pieces.get(i);
            if (p.holder != node || p.end <= start) continue;
            lost |= !p.all.equals(text(node));
            pieces.add(i + 1, new Piece(to, text(to), Math.max(0, p.start - start) + at, p.end - start + at));
            if (p.start < start) p.end = start;
            else pieces.remove(i);
        }
        join();
    }

    void taken(HtmlNode node, int from, int to) {
        for (int i = pieces.size() - 1; i >= 0; i--) {
            Piece p = pieces.get(i);
            if (p.holder != node || p.end <= from || to <= p.start || from == to) continue;
            if (to < p.end) pieces.add(i + 1, new Piece(node, p.all, to, p.end));
            if (p.start < from) p.end = from;
            else if (node.nodeType != NodeType.TEXT && pieces.size() == 1) p.start = p.end = from; // 欄: あった所を指す
            else pieces.remove(i);
        }
    }

    void taken(HtmlNode subtree) {
        pieces.removeIf(p -> subtree.contains(p.holder));
    }

    void left(HtmlNode node) {
        for (Piece p : pieces) lost |= p.holder == node;
    }
}
