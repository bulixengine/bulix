package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 空白をまとめる節に書く空白（BX-381）。編集の後もどの空白も 1 つずつ見えるように、まとめられて消える所（ふつうの空白の後ろ・行の始めと終わり）の
 * 空白だけを改行しない空白で書く。規則は Chrome の実測どおり。
 */
public final class EditSpaces {
    /** 改行しない空白。 */
    public static final String HARD = "\u00A0";
    private static final char NBSP = '\u00A0';

    private EditSpaces() { }

    /** 1 つの節の中で続く、見える空白 {@code count} 個（読んだ時の、節の文字列の {@code [raw, rawEnd)} と、その中身 {@code was}）。 */
    public record Run(HtmlText node, int raw, int rawEnd, int count, String was) { }

    /** 前の空白とまとまって描かれない空白: 節の頭の {@code count} 文字。前の空白が消えない書き方に変わるか、間に文字が入ると見えてしまう。 */
    public record Hidden(HtmlText node, int count) { }

    /** 書いた文字列と、その中の、新しい文字の終わりの位置。 */
    public record Joined(String text, int end) { }

    /** 書く空白の端が、行の端・節の端にあるか。 */
    public record Ends(boolean line, boolean node) {
        /** 行の中で、節の中。 */
        static final Ends INSIDE = new Ends(false, false);
        /** 行の端（節がそこで終わらなくても、ふつうの空白は消える）。 */
        public static final Ends LINE = new Ends(true, true);

        public static Ends of(boolean line) {
            return line ? LINE : INSIDE;
        }
    }

    /** 段落 {@code line} の位置 {@code at} のすぐ前（{@code dir} が負）か後ろの空白の並び（空白をまとめる節の空白が無ければ null）。 */
    @Nullable
    public static Run beside(EditParagraph line, int at, int dir) {
        int n = line.spaces(at, dir);
        if (n == 0) return null;
        Item first = line.item(dir < 0 ? at - n : at), last = line.item(dir < 0 ? at - 1 : at + n - 1);
        HtmlText t = (HtmlText) first.node();
        return new Run(t, first.raw(), last.rawEnd(), n, t.getData().substring(first.raw(), last.rawEnd()));
    }

    /** 平文で隣り合う物 {@code prev} と {@code next} の間の、描かれない空白（描かれない要素の中には触らない）。 */
    public static List<Hidden> between(EditText text, @Nullable Item prev, @Nullable Item next) {
        if (prev == null || next == null || prev.node() == next.node()) return List.of();
        List<Hidden> out = new ArrayList<>(0);
        for (HtmlNode n = DomSelectionNav.following(prev.node(), false); n != null && n != next.node(); ) {
            boolean shown = n instanceof HtmlText || text.box(n).kind != BoxKind.NONE;
            if (EditParagraph.blank(n)) out.add(new Hidden((HtmlText) n, ((HtmlText) n).getLength()));
            n = DomSelectionNav.following(n, shown);
        }
        if (next.isText() && next.raw() > 0) out.add(new Hidden((HtmlText) next.node(), next.raw()));
        return out;
    }

    /** 段落 {@code line} の {@code [from, to)} の物の始めから節 {@code last} の終わりまでの、描かれない空白だけの節（物を出した節の中の分は入らない）。 */
    public static List<Hidden> within(EditText text, EditParagraph line, int from, int to, HtmlNode last) {
        List<Hidden> out = new ArrayList<>(0);
        HtmlNode stop = DomSelectionNav.following(last, false);
        int k = from;
        for (HtmlNode n = line.item(from).node(); n != null && n != stop; ) {
            int first = k;
            while (k < to && line.item(k).node() == n) k++;
            if (first == k && EditParagraph.blank(n)) out.add(new Hidden((HtmlText) n, ((HtmlText) n).getLength()));
            n = DomSelectionNav.following(n, n instanceof HtmlText || text.box(n).kind != BoxKind.NONE && !EditBlock.isAtom(text.box(n)));
        }
        return out;
    }

    /** 段落 {@code line} の位置 {@code at} から始まる空白 {@code r} のすぐ後ろの、描かれない空白。 */
    public static List<Hidden> after(EditText text, EditParagraph line, int at, @Nullable Run r) {
        int end = at + count(r);
        return r == null || end == line.lineEnd(at) ? List.of() : between(text, line.item(end - 1), line.item(end));
    }

    /** 書いた空白 {@code s} の終わりが、後ろの空白をまとめないか（{@link #after} が見えてしまう）。 */
    public static boolean hard(String s) {
        return s.endsWith(HARD);
    }

    public static int count(@Nullable Run r) {
        return r == null ? 0 : r.count;
    }

    /** 前の空白 {@code left}・新しい文字 {@code s}（保つ改行を含むことがある）・後ろの空白 {@code right} をつないだ、どの空白も 1 つずつ見える文字列。 */
    public static Joined join(@Nullable Run left, String s, @Nullable Run right, Ends start, Ends end) {
        int n = s.length(), i = 0, j = n;
        while (i < n && EditParagraph.isSpace(s.charAt(i))) i++;
        if (i == n) {
            String all = run(left, s, right, start, end);
            return new Joined(all, all.length() - count(right));
        }
        while (EditParagraph.isSpace(s.charAt(j - 1))) j--;
        String head = run(left, s.substring(0, i), null, start, Ends.of(s.charAt(i) == '\n')) + visibleIn(s.substring(i, j));
        String tail = run(null, s.substring(j), right, Ends.of(s.charAt(j - 1) == '\n'), end);
        return new Joined(head + tail, head.length() + (n == j ? 0 : tail.length() - count(right)));
    }

    /**
     * 1 続きの空白。前からある空白 1 つだけなら、行の端に来たときだけ書き直す（節の端では、隣の節の文字が続くので消えない）。
     */
    private static String run(@Nullable Run left, String s, @Nullable Run right, Ends start, Ends end) {
        int n = count(left) + s.length() + count(right);
        if (n == 1 && s.isEmpty() && !start.line && !end.line) {
            String was = (left != null ? left : right).was;
            if (!was.contains(HARD)) return was;
        }
        return visible(" ".repeat(count(left)) + s + " ".repeat(count(right)), start.line || start.node, end.line || end.node);
    }

    /** 空白の並び {@code run} を、全てが 1 つずつ見える書き方にする（{@code start}・{@code end} は両端が行か節の端か）。 */
    private static String visible(String run, boolean start, boolean end) {
        int n = run.length();
        StringBuilder out = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            boolean hard = i > 0 ? out.charAt(i - 1) != NBSP : n > 1 || start;
            char c = run.charAt(i);
            out.append(hard || i == n - 1 && end ? NBSP : c == NBSP ? ' ' : c);
        }
        return out.toString();
    }

    /** 文字列 {@code s} の中の空白の並びの全部を、1 つずつ見える書き方にする（両端と改行の隣の空白は、行の端として扱う）。 */
    public static String visibleIn(String s) {
        StringBuilder out = null;
        for (int i = 0, n = s.length(); i < n; ) {
            int j = i;
            while (j < n && EditParagraph.isSpace(s.charAt(j))) j++;
            if (j == i) {
                if (out != null) out.append(s.charAt(i));
                i++;
                continue;
            }
            if (out == null) out = new StringBuilder(n).append(s, 0, i);
            out.append(visible(s.substring(i, j), i == 0 || s.charAt(i - 1) == '\n', j == n || s.charAt(j) == '\n'));
            i = j;
        }
        return out == null ? s : out.toString();
    }
}
