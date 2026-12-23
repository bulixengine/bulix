package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 編集の根の平文と、その位置と DOM の境界点の対応（M6f-11）。キャレットの移動・単語・削除・ドラッグの移動・{@code EditState} が引く。
 *
 * <p>平文は、文字の節の文字、行を割る {@code <br>} の改行、ブロックの境目の改行をつないだもの。空の行の置き場（後ろに何も続かないので行を
 * 割らない {@code <br>}）は幅 0 の区間で、文字を足さずにキャレットだけが止まる。こうすると平文の 1 つの位置が、見える 1 つのキャレットの
 * 位置に当たる。</p>
 */
final class EditText {
    /** 区間の種類。 */
    private enum Kind { TEXT, BREAK, HOLDER, BLOCK }

    /** 平文の {@code [start, end)} と、それを出した節（ブロックの境目なら null）。 */
    private record Span(Kind kind, @Nullable HtmlNode node, int start, int end) {}

    private final HtmlNode host;
    private final StringBuilder out = new StringBuilder();
    private final List<Span> spans = new ArrayList<>();
    private boolean blockEdge;
    private final String text;
    /** 節 → その区間（文字の節と {@code <br>}）。 */
    private final Map<HtmlNode, Span> byNode = new IdentityHashMap<>();

    private EditText(HtmlNode host) {
        this.host = host;
        collect(host);
        closeLine();
        text = out.toString();
        for (Span sp : spans) if (sp.node() != null) byNode.put(sp.node(), sp);
    }

    static EditText of(HtmlNode host) {
        return new EditText(host);
    }

    String text() {
        return text;
    }

    // ---- 組み立て ----

    private void collect(HtmlNode node) {
        for (HtmlNode child : node.children()) {
            if (child.nodeType == NodeType.TEXT) {
                String data = ((HtmlText) child).getData();
                if (data.isEmpty() || isFormatting(child, data)) continue;
                open();
                add(Kind.TEXT, child, data);
            } else if (child.nodeType == NodeType.ELEMENT) {
                boolean block = DomSelectionNav.isBlock(child);
                if (block) edge();
                if (!EditableDom.isContentEditable(child)) {
                    if (!block) breakPending(); // 編集できない行内の中身は止まる所を持たないが、前の <br> の行は割る
                } else if (DomSelectionNav.isBr(child)) {
                    open();
                    add(Kind.HOLDER, child, ""); // 行を割るかは、後ろに何か続いたときに決まる
                } else if (child.children().isEmpty()) {
                    if (!block) breakPending(); // 画像ほか
                } else {
                    collect(child);
                }
                if (block) edge();
            }
        }
    }

    /** 行に中身が続く: ブロックの境目の改行と、直前の {@code <br>} の改行を出す。 */
    private void open() {
        breakPending();
        if (blockEdge && !spans.isEmpty()) add(Kind.BLOCK, null, "\n");
        blockEdge = false;
    }

    /** 直前の {@code <br>} の後ろに同じ行の続きがある: 行を割る改行にする。 */
    private void breakPending() {
        if (blockEdge || spans.isEmpty()) return;
        Span last = spans.getLast();
        if (last.kind() != Kind.HOLDER) return;
        spans.removeLast();
        add(Kind.BREAK, last.node(), "\n");
    }

    private void edge() {
        closeLine();
        blockEdge = true;
    }

    /** ブロックの終わり: 空白を保つ文字の最後の改行は行を割らず、空の行の置き場になる。 */
    private void closeLine() {
        if (blockEdge || spans.isEmpty()) return;
        Span last = spans.getLast();
        if (last.kind() != Kind.TEXT || out.charAt(last.end() - 1) != '\n' || !preservesSpace(last.node())) return;
        spans.removeLast();
        out.setLength(last.end() - 1);
        spans.add(new Span(Kind.TEXT, last.node(), last.start(), last.end() - 1));
    }

    private void add(Kind kind, @Nullable HtmlNode node, String s) {
        int start = out.length();
        out.append(s);
        spans.add(new Span(kind, node, start, out.length()));
    }

    /** ブロックの兄弟の間の、描かれない空白だけの節（HTML の字下げと改行）か。 */
    private static boolean isFormatting(HtmlNode node, String data) {
        return data.isBlank() && (DomSelectionNav.isBlock((HtmlNode) node.getPreviousSibling())
                || DomSelectionNav.isBlock((HtmlNode) node.getNextSibling())) && data.indexOf('\u00A0') < 0 && !preservesSpace(node);
    }

    /** 文字の節 {@code node} の空白が、まとめられずにそのまま残るか（{@code white-space}）。 */
    static boolean preservesSpace(HtmlNode node) {
        if (!(node.getOwnerDocument() instanceof HtmlDocument doc) || !(node.parent() instanceof HtmlElement parent)) return false;
        String ws = doc.computedStyle(parent).getPropertyValue("white-space");
        return ws.startsWith("pre") && !ws.equals("pre-line") && !ws.startsWith("preserve-breaks") || ws.startsWith("break-spaces");
    }

    // ---- 位置 → DOM ----

    /**
     * 位置 {@code offset} のキャレットの境界点（同じ行の前の文字の終わりを先に選ぶ。行の始めなら後ろの文字の始め、空の行なら {@code <br>} の前。
     * Chrome と同じ）。
     */
    DomPoint caretAt(int offset) {
        return pointAt(offset, true);
    }

    /** 編集の根の先頭または末尾のキャレットの境界点。 */
    DomPoint edge(boolean end) {
        return caretAt(end ? text.length() : 0);
    }

    /** 位置 {@code offset} の境界点。{@code before} なら前の文字の終わり、でなければ後ろの文字の始めを先に選ぶ（同じ行の中だけ）。 */
    DomPoint pointAt(int offset, boolean before) {
        int at = Math.clamp(offset, 0, text.length());
        DomPoint ends = null, starts = null;
        HtmlNode br = null;
        for (Span sp : spans) {
            if (sp.start() > at) break;
            if (sp.kind() == Kind.TEXT) {
                if (at > sp.start() && at < sp.end()) return new DomPoint(sp.node(), at - sp.start());
                if (at == sp.end()) ends = new DomPoint(sp.node(), at - sp.start());
                if (at == sp.start() && starts == null) starts = new DomPoint(sp.node(), 0);
            } else if (sp.node() != null && sp.start() == at && br == null) {
                br = sp.node();
            }
        }
        boolean lineStart = at == lineStart(at);
        if (ends != null && !lineStart && (before || starts == null)) return ends;
        if (starts != null) return starts;
        if (br != null) return DomSelectionNav.beforeNode(br);
        return ends != null ? ends : new DomPoint(host, 0);
    }

    // ---- DOM → 位置 ----

    /** 境界点 {@code pt} の平文の位置。 */
    int offsetOf(@Nullable DomPoint pt) {
        if (pt == null || spans.isEmpty()) return 0;
        if (pt.node().nodeType == NodeType.TEXT) {
            Span sp = byNode.get(pt.node());
            if (sp != null) return Math.min(sp.end(), sp.start() + Math.max(0, pt.offset()));
        }
        int k = Math.max(0, seek(host, pt, 0) ^ FOUND);
        Span prev = k > 0 ? spans.get(k - 1) : null;
        if (k >= spans.size()) return text.length();
        Span next = spans.get(k);
        if (next.kind() == Kind.BLOCK) next = spans.get(k + 1);
        // 要素の終わりの点は、その要素の中の最後の位置（後ろの要素の始めへ移さない）
        boolean leaving = prev != null && prev.node() != null && DomSelectionNav.isAncestor(pt.node(), prev.node())
                && !DomSelectionNav.isAncestor(pt.node(), next.node());
        return leaving ? prev.end() : next.start();
    }

    /** {@link #seek} が点に着いた印（区間の番号は負にならない）。 */
    private static final int FOUND = Integer.MIN_VALUE;

    /** 文書順に {@code pt} まで進み、それより前にある区間の数を返す（着いたら {@link #FOUND} を立てる）。 */
    private int seek(HtmlNode node, DomPoint pt, int k) {
        List<HtmlNode> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            if (node == pt.node() && i >= pt.offset()) return k | FOUND;
            HtmlNode child = children.get(i);
            if (child == pt.node() && child.nodeType == NodeType.TEXT) return k | FOUND; // 区間を持たない文字の節（字下げ）
            int here = k < spans.size() && spans.get(k).kind() == Kind.BLOCK ? k + 1 : k;
            if (here < spans.size() && spans.get(here).node() == child) k = here + 1;
            if (!child.children().isEmpty() || child == pt.node()) {
                k = seek(child, pt, k);
                if ((k & FOUND) != 0) return k;
            }
        }
        return node == pt.node() ? k | FOUND : k;
    }

    // ---- 行・空の行 ----

    /** 位置 {@code at} の行の始め。 */
    int lineStart(int at) {
        return text.lastIndexOf('\n', at - 1) + 1;
    }

    /** 位置 {@code at} の行の終わり。 */
    int lineEnd(int at) {
        int e = text.indexOf('\n', at);
        return e < 0 ? text.length() : e;
    }

    /** {@code br} が空の行の置き場（行の中のただ 1 つの中身で、行を割らない）か。 */
    boolean isEmptyLineHolder(HtmlNode br) {
        Span sp = byNode.get(br);
        return sp != null && sp.kind() == Kind.HOLDER && lineStart(sp.start()) == sp.start();
    }

    /** 位置 {@code at} が空の行の置き場か。 */
    boolean isEmptyLineHolderAt(int at) {
        for (Span sp : spans) {
            if (sp.kind() == Kind.HOLDER && sp.start() == at && lineStart(at) == at) return true;
        }
        return false;
    }

    /** 位置 {@code at} が、文字の無い行（空のブロックの {@code <br>}・続けた {@code <br>}・空白を保つ文字の空の行）か。 */
    boolean isEmptyLine(int at) {
        if (lineStart(at) != at || lineEnd(at) != at) return false;
        for (Span sp : spans) {
            if (sp.kind() != Kind.BLOCK && sp.start() <= at && at <= sp.end()) return true;
        }
        return false;
    }

    /** 文字の無い行の位置（描かれた行を数えるとき、文字の断片が無い行を補う）。 */
    List<Integer> emptyLines() {
        List<Integer> r = new ArrayList<>();
        for (int at = 0; at <= text.length(); at = lineEnd(at) + 1) if (isEmptyLine(at)) r.add(at);
        return r;
    }

    /** 位置 {@code at} を含むブロックの行の並びの始め（ブロックの境目の直後）。 */
    int runStart(int at) {
        int from = 0;
        for (Span sp : spans) if (sp.kind() == Kind.BLOCK && sp.end() <= at) from = sp.end();
        return from;
    }

    /** 文字の節 {@code t} のうち平文に出ている長さ（ブロックの終わりの、行を割らない改行を除く）。 */
    int shownLength(HtmlText t) {
        Span sp = byNode.get(t);
        return sp != null ? sp.end() - sp.start() : t.getLength();
    }

    // ---- 移動 ----

    /** 1 文字（コードポイント）進む。 */
    int step(int at, int dir) {
        return TextEditing.step(text, at, dir);
    }

    /**
     * 単語 1 つ進む（Windows の Chrome）: 後ろは単語の始め、前は次の単語の始め（語とその後ろの空白を越える。空白の上なら空白だけ）。行の始めと
     * 終わりでは止まり、そこからは隣の行へ 1 つだけ移る。
     */
    int stepWord(int at, int dir) {
        if (dir < 0) {
            int from = lineStart(at);
            return at == from ? step(at, -1) : from + TextEditing.wordStart(text.substring(from, at), at - from);
        }
        int to = lineEnd(at);
        if (at == to) return step(at, 1);
        int i = at;
        if (!isSpace(text.charAt(at))) i += TextEditing.wordEnd(text.substring(at, to), 0);
        while (i < to && isSpace(text.charAt(i))) i++;
        return i;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\u00A0';
    }

    /** {@code at} を含む単語の範囲（ダブルクリック。行をまたがない）。 */
    int[] wordRange(int at) {
        int from = lineStart(at);
        int[] r = TextEditing.wordRange(text.substring(from, lineEnd(at)), at - from);
        return new int[] {from + r[0], from + r[1]};
    }
}
