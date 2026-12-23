package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.EditingBounds;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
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
 * 割らない {@code <br>}）は幅 0 の区間で、文字を足さずにキャレットだけが止まる。画像・編集できない要素・{@code <hr>} は 1 つの物として
 * {@link #OBJECT} の 1 文字に数える（Chrome の編集の平文と同じ）。こうすると平文の 1 つの位置が、見える 1 つのキャレットの位置に当たり、
 * 文字の無い行の位置も、その行の物の隣に決まる。</p>
 */
final class EditText {
    /** 区間の種類。 */
    private enum Kind { TEXT, BREAK, HOLDER, BLOCK, ATOM }

    /** 文字でない 1 つの物を表す文字（U+FFFC）。 */
    static final char OBJECT = '\uFFFC';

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
                if (DomSelectionNav.isAtom(child)) {
                    open();
                    add(Kind.ATOM, child, String.valueOf(OBJECT));
                } else if (DomSelectionNav.isBr(child)) {
                    open();
                    add(Kind.HOLDER, child, ""); // 行を割るかは、後ろに何か続いたときに決まる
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
     * 位置 {@code offset} のキャレットの境界点（同じ行の前の文字の終わりを先に選ぶ。行の始めなら後ろの文字の始め、空の行なら {@code <br>} の前、
     * 隣に文字が無ければ物の後ろか前。Chrome と同じ）。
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
        DomPoint ends = null, starts = null, beside = null;
        HtmlNode br = null;
        for (Span sp : spans) {
            if (sp.start() > at) break;
            if (sp.kind() == Kind.TEXT) {
                if (at > sp.start() && at < sp.end()) return new DomPoint(sp.node(), at - sp.start());
                if (at == sp.end()) ends = new DomPoint(sp.node(), at - sp.start());
                if (at == sp.start() && starts == null) starts = new DomPoint(sp.node(), 0);
            } else if (sp.kind() == Kind.ATOM) {
                if (beside == null) beside = at == sp.end() ? afterNode(sp.node()) : at == sp.start() ? DomSelectionNav.beforeNode(sp.node()) : null;
            } else if (sp.node() != null && sp.start() == at && br == null) {
                br = sp.node();
            }
        }
        boolean lineStart = at == lineStart(at);
        if (ends != null && !lineStart && (before || starts == null)) return ends;
        if (starts != null) return starts;
        if (br != null) return DomSelectionNav.beforeNode(br);
        return beside != null ? beside : ends != null ? ends : new DomPoint(host, 0); // 最後は、止まる所の無い（空の）編集の根
    }

    private static DomPoint afterNode(HtmlNode node) {
        DomPoint before = DomSelectionNav.beforeNode(node);
        return new DomPoint(before.node(), before.offset() + 1);
    }

    // ---- DOM → 位置 ----

    /** 境界点 {@code pt} の平文の位置。 */
    int offsetOf(@Nullable DomPoint at) {
        if (at == null || spans.isEmpty()) return 0;
        DomPoint pt = outside(at);
        if (pt.node().nodeType == NodeType.TEXT) {
            Span sp = byNode.get(pt.node());
            if (sp != null) return Math.min(sp.end(), sp.start() + Math.max(0, pt.offset()));
        }
        int k = Math.max(0, seek(host, pt, 0) ^ FOUND);
        Span prev = k > 0 ? spans.get(k - 1) : null;
        if (k >= spans.size()) return text.length();
        Span next = spans.get(k);
        if (next.kind() == Kind.BLOCK) {
            if (prev != null && prev.kind() != Kind.HOLDER && follows(pt, prev)) return prev.end(); // 次の行の手前の、行の中身のすぐ後ろ
            next = spans.get(k + 1);
        }
        // 要素の終わりの点は、その要素の中の最後の位置（後ろの要素の始めへ移さない）
        boolean leaving = prev != null && prev.node() != null && DomSelectionNav.isAncestor(pt.node(), prev.node())
                && !DomSelectionNav.isAncestor(pt.node(), next.node());
        return leaving ? prev.end() : next.start();
    }

    /** 中身の無い物（画像・{@code <hr>}）の中の点なら、その物の手前（始め）か後ろの点（ほかはそのまま）。 */
    private static DomPoint outside(DomPoint pt) {
        HtmlNode n = pt.node();
        if (!n.children().isEmpty() || n.parent() == null || !DomSelectionNav.isAtom(n) || !EditableDom.isContentEditable(n)) return pt;
        return pt.offset() == 0 ? DomSelectionNav.beforeNode(n) : afterNode(n);
    }

    /**
     * 点 {@code pt} のすぐ前の子が、最後の区間 {@code last} を持つ行内の要素か、{@code <hr>} か（編集できないブロックの後ろの点は、止まる所の無い
     * その行でなく、次の行の始め）。
     */
    private static boolean follows(DomPoint pt, Span last) {
        if (last.node() == null || pt.offset() == 0 || pt.offset() > pt.node().children().size()) return false;
        HtmlNode child = pt.node().children().get(pt.offset() - 1);
        return (!DomSelectionNav.isBlock(child) || child == last.node() && EditableDom.isContentEditable(child)) && DomSelectionNav.isInside(child, last.node());
    }

    /**
     * 選択のうち編集が変える範囲 {始点, 終点}（Chrome の実測どおり）: 終点が編集できない部分（島）の中なら、その島の手前まで（見えている選択の
     * 終わり {@link EditingBounds} と同じ所）。始点か anchor が島の中なら、編集は何も変えない（null）。
     */
    static DomPoint @Nullable [] editRange(HtmlNode host, HtmlSelection sel) {
        DomPoint s = outside(DomSelectionNav.startPoint(sel)), e = outside(DomSelectionNav.endPoint(sel));
        if (!DomSelectionNav.editable(host, s.node()) || !DomSelectionNav.editable(host, DomSelectionNav.anchorPoint(sel).node())) return null;
        if (!DomSelectionNav.editable(host, e.node())) {
            HtmlNode island = EditingBounds.nested(host, e.node());
            if (island == null) return null;
            EditText flat = of(host);
            Span sp = flat.byNode.get(island);
            e = sp != null ? flat.caretAt(sp.start()) : DomSelectionNav.beforeNode(island);
            if (DomSelectionNav.compare(s, e) > 0) e = s;
        }
        return new DomPoint[] {s, e};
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

    /**
     * 1 文字の削除が {@code at} から届く位置。隣の行が編集できないブロックなら、行の境目だけは消せないので、そのブロックごと次の行の端まで
     * （Chrome と同じ）。
     */
    int deleteStep(int at, int dir) {
        int to = step(at, dir), object = dir < 0 ? to - 1 : to;
        if (to == at || text.charAt(Math.min(at, to)) != '\n' || object < 0 || object >= text.length() || text.charAt(object) != OBJECT) return to;
        return blockAtom(object) != null ? Math.clamp(to + 2 * dir, 0, text.length()) : to;
    }

    /** 1 文字（コードポイント）進む。 */
    private int step(int at, int dir) {
        return TextEditing.step(text, at, dir);
    }

    /** 位置 {@code at} のすぐ前か後ろにある、1 行を占める物（編集できないブロック・{@code <hr>}。無ければ null）。 */
    @Nullable
    private HtmlNode blockAtom(int at) {
        for (Span sp : spans) if (sp.kind() == Kind.ATOM && (at == sp.start() || at == sp.end()) && DomSelectionNav.isBlock(sp.node())) return sp.node();
        return null;
    }

    /** {@code from..to} が、1 行を占める物（{@link #blockAtom}）ちょうど 1 つで、ほかにも行があるか（消すと行ごと無くなる）。 */
    boolean isWholeRule(int from, int to) {
        return to == from + 1 && text.length() > 1 && text.charAt(from) == OBJECT && blockAtom(from) != null;
    }

    /**
     * 矢印のキーで {@code at} から 1 つ進んだ位置（進めなければ {@code at}）。止まるのは、境界点にしても同じ位置に戻る所だけ（同じ点で表す 2 つの
     * 位置の間で行き来しない）。編集できないブロックの隣には止まらない（Chrome と同じ）。
     */
    int move(int at, int dir) {
        for (int to = step(at, dir), from = at; to != from; from = to, to = step(to, dir)) {
            HtmlNode line = blockAtom(to);
            if ((line == null || EditableDom.isContentEditable(line)) && offsetOf(caretAt(to)) == to) return to;
        }
        return at;
    }

    /**
     * 単語 1 つ進む（Windows の Chrome）: 後ろは単語の始め、前は次の単語の始め（語とその後ろの空白を越える。空白の上なら空白だけ）。行の始めと
     * 終わりでは止まり、そこからは隣の行へ 1 つだけ移る。
     */
    int stepWord(int at, int dir) {
        if (dir < 0) {
            int from = lineStart(at);
            return at == from ? move(at, -1) : from + TextEditing.wordStart(text.substring(from, at), at - from);
        }
        int to = lineEnd(at);
        if (at == to) return move(at, 1);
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
