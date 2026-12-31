package io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.jetbrains.annotations.Nullable;

/**
 * 段落 1 つの平文と、その各文字を出した節（BX-381。{@link EditText} の葉）: ブロックの境目の間に続く行内の中身。不変。
 *
 * <p>平文は見えている文字だけで（まとめて描かれない空白は入らない）、改行は行を割る {@code <br>} か保った改行、{@link #OBJECT} は画像や
 * 編集できない要素などの 1 つの物。文字は「区間」の並びが出す。1 つの区間の中では、平文・節の文字列・箱の中身（{@code BoxNode#text}）の 3 つの
 * 位置が 1 字ずつ進む。まとめた空白と長さの変わる大文字は、1 字だけの区間が元の範囲を持つ。</p>
 */
public final class EditParagraph implements EditPart {
    /** 文字でない 1 つの物を表す文字（U+FFFC。Chrome の編集の平文と同じ）。 */
    static final char OBJECT = '\uFFFC';
    /**
     * 区間の種類: 節の文字・行を割る {@code <br>}・1 つの物・行を割らない最後の改行（幅 0）・中身の無いブロック（幅 0）・空白をまとめない節の文字・行の外に
     * 置く 1 つの物（float・絶対配置。行の空白のまとまり方に関わらない）。
     */
    public static final byte TEXT = 0, BREAK = 1, ATOM = 2, HOLDER = 3, EMPTY = 4, KEPT = 5, ASIDE = 6;
    /** 区間ごとの値: 平文の始め、節の文字列の始めと終わり、箱の中身の始めと終わり。 */
    private static final int FLAT = 0, RAW = 1, RAW_END = 2, SHOWN = 3, SHOWN_END = 4, STRIDE = 5;

    public final String text;
    private final byte[] kinds;
    private final HtmlNode[] nodes;
    private final int[] spans;
    /** 区間を行に並べる箱の節（行内の塊〔{@code inline-block}〕の中の区間だけが持つ。無い区間は null。1 つも無ければ配列ごと null）。 */
    @Nullable
    private final HtmlNode[] boxes;
    /** 1 行を占める物（{@code <hr>}・編集できないブロック・ブロックの画像）だけの段落か。 */
    public final boolean solid;
    /** {@link #solid} の物が編集できない部分か（隣にキャレットは止まらない。Chrome と同じ）。 */
    public final boolean island;

    private EditParagraph(Builder b, boolean solid, boolean island) {
        this.text = b.text.toString();
        this.kinds = java.util.Arrays.copyOf(b.kinds, b.count);
        this.nodes = java.util.Arrays.copyOf(b.nodes, b.count);
        this.spans = java.util.Arrays.copyOf(b.spans, b.count * STRIDE);
        this.boxes = b.boxes == null ? null : java.util.Arrays.copyOf(b.boxes, b.count);
        this.solid = solid;
        this.island = island;
    }

    /**
     * 平文の 1 文字（か幅 0 の置き場）を出した物: 節の文字列の {@code [raw, rawEnd)}（文字でなければ負）、箱の中身の {@code [shown, shownEnd)}。
     * {@code box} は行に並べる箱の節（null なら段落のブロック）。
     */
    public record Item(byte kind, HtmlNode node, int raw, int rawEnd, int shown, int shownEnd, @Nullable HtmlNode box) {
        public boolean isText() {
            return kind == TEXT || kind == KEPT;
        }

        /** 中へ入らない 1 つの物か。 */
        public boolean isObject() {
            return kind == ATOM || kind == ASIDE;
        }
    }

    @Override
    public int length() {
        return text.length();
    }

    // ---- 区間 ----

    private int flat(int i) {
        return spans[i * STRIDE + FLAT];
    }

    private int flatEnd(int i) {
        return i + 1 < kinds.length ? flat(i + 1) : text.length();
    }

    private int value(int i, int what) {
        return spans[i * STRIDE + what];
    }

    /** 区間 {@code i} の 3 つの位置が 1 字ずつ進むか（そうでなければ平文の 1 字が元の範囲の全体に当たる）。 */
    private boolean even(int i) {
        int n = flatEnd(i) - flat(i);
        return value(i, RAW_END) - value(i, RAW) == n && value(i, SHOWN_END) - value(i, SHOWN) == n;
    }

    /** 平文の {@code k} 番目の文字を出した区間。 */
    private int spanAt(int k) {
        int lo = 0, hi = kinds.length - 1;
        while (lo < hi) {
            int m = (lo + hi + 1) >>> 1;
            if (flat(m) <= k) lo = m;
            else hi = m - 1;
        }
        return lo;
    }

    /** 平文の {@code k} 番目の文字（{@code k == length()} なら最後の幅 0 の置き場。無ければ null）を出した物。 */
    @Nullable
    public Item item(int k) {
        if (k < 0) return null;
        int i = k < text.length() ? spanAt(k) : kinds.length - 1;
        if (k == text.length() && kinds[i] != HOLDER && kinds[i] != EMPTY) return null;
        boolean even = even(i);
        int d = even ? k - flat(i) : 0, raw = value(i, RAW) + d, shown = value(i, SHOWN) + d;
        return new Item(kinds[i], nodes[i], raw, even ? raw + 1 : value(i, RAW_END), shown, even ? shown + 1 : value(i, SHOWN_END), boxes == null ? null : boxes[i]);
    }

    /** 平文の {@code k} 番目の文字と同じ節から続けて出た文字の終わり（{@code k == length()} なら {@code k}）。 */
    public int runEnd(int k) {
        int i = k < text.length() ? spanAt(k) + 1 : kinds.length;
        return i < kinds.length ? flat(i) : text.length();
    }

    // ---- 位置 → DOM ----

    /** 物 {@code it} のすぐ前の境界点。 */
    public static DomPoint before(Item it) {
        if (it.kind() == EMPTY) return new DomPoint(it.node(), 0);
        return it.raw() >= 0 ? new DomPoint(it.node(), it.raw()) : DomSelectionNav.beforeNode(it.node());
    }

    /** 物 {@code it} のすぐ後ろの境界点（まとめた空白は最初の 1 字の後ろ。Chrome と同じ）。 */
    public static DomPoint after(Item it) {
        return it.raw() >= 0 ? new DomPoint(it.node(), it.raw() + 1) : DomSelectionNav.afterNode(it.node());
    }

    /** 物 {@code it} の中身の全部の後ろの境界点（まとめた空白なら、元の空白の終わり）。 */
    public static DomPoint end(Item it) {
        return it.raw() >= 0 ? new DomPoint(it.node(), it.rawEnd()) : DomSelectionNav.afterNode(it.node());
    }

    /**
     * 位置 {@code at} の境界点。{@code before} なら同じ行の前の文字の終わり、でなければ後ろの文字の始めを先に選ぶ。文字が隣に無ければ、改行の前・
     * 物の後ろか前（Chrome と同じ）。
     */
    public DomPoint point(int at, boolean before) {
        Item prev = at > lineStart(at) ? item(at - 1) : null, next = item(at);
        boolean ends = prev != null && prev.isText(), starts = next != null && next.isText() && !breaks(at);
        if (ends && (before || !starts)) return after(prev);
        if (next != null && (starts || !next.isObject())) return before(next);
        return prev != null ? after(prev) : before(next);
    }

    /** 自分の改行（後ろに何も続かないので行を割らない、最後の {@code <br>}）で終わるか。次の物が消えても、次の行とはつながらない。 */
    public boolean closed() {
        return item(text.length()) != null;
    }

    /** 平文の {@code at} 番目が改行か。 */
    boolean breaks(int at) {
        return at < text.length() && text.charAt(at) == '\n';
    }

    /** 空白だけの文字の節か（空の節も）。 */
    public static boolean blank(HtmlNode n) {
        return n instanceof HtmlText t && t.getData().chars().allMatch(c -> c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f');
    }

    public static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\u00A0';
    }

    /** 段落の終わりのふつうの空白（ブロックで始まる塊の手前なので見えている。段落が塊と分かれると消える。無ければ null）。 */
    @Nullable
    public Item trailing() {
        Item last = text.isEmpty() || text.charAt(text.length() - 1) != ' ' ? null : item(text.length() - 1);
        return last != null && last.kind() == TEXT ? last : null;
    }

    /** 位置 {@code at} の前（{@code dir} が負）か後ろに続く、空白をまとめる 1 つの節の中の見える空白の数（同じ行の中だけ）。 */
    int spaces(int at, int dir) {
        int n = 0;
        HtmlNode node = null;
        for (int k = dir < 0 ? at - 1 : at; k >= 0 && k < text.length() && isSpace(text.charAt(k)); k += dir, n++) {
            Item it = item(k);
            if (it.kind() != TEXT || node != null && it.node() != node) break;
            node = it.node();
        }
        return n;
    }

    /**
     * 行内の塊 {@code cluster}（塊の外なら null）の中の位置 {@code at} の前（{@code dir} が負）か後ろが、ふつうの空白の消える端か: 行の端か、塊の中の
     * 行の端。行の外に置く物は数えない。
     */
    public boolean edge(int at, int dir, @Nullable HtmlNode cluster) {
        int end = dir < 0 ? lineStart(at) : lineEnd(at);
        for (int k = at; k != end; k += dir) {
            Item it = item(dir < 0 ? k - 1 : k);
            if (it.kind() != ASIDE) return cluster != null && (it.box() == null || !DomSelectionNav.isInside(cluster, it.box()));
        }
        return true;
    }

    /** {@code [at, end)} の始めから、同じ行の 1 つの文字の節の中に続く分の終わり（文字でない物から始まるなら {@code at}）。 */
    int sameText(int at, int end) {
        end = Math.min(end, lineEnd(at));
        if (at >= end) return at;
        int i = spanAt(at);
        HtmlNode node = nodes[i];
        if (kinds[i] != TEXT && kinds[i] != KEPT) return at;
        while (i + 1 < kinds.length && nodes[i + 1] == node && flatEnd(i) < end && kinds[i + 1] != HOLDER) i++;
        return Math.min(end, flatEnd(i));
    }

    /** {@code at} 番目の物の手前で節を割る点（節の中で、前にあるのが描かれない空白だけなら節の始め）。 */
    public DomPoint opening(int at) {
        Item it = item(at), prev = item(at - 1);
        return it.raw() > 0 && (prev == null || prev.node() != it.node()) ? new DomPoint(it.node(), 0) : before(it);
    }

    /** {@code at} 番目の物の後ろで節を割る点（節の中で、後ろにあるのが描かれない空白だけなら節の終わり）。 */
    public DomPoint closing(int at) {
        Item it = item(at), next = item(at + 1);
        return it.raw() >= 0 && (next == null || next.node() != it.node())
                ? new DomPoint(it.node(), ((HtmlText) it.node()).getLength()) : end(it);
    }

    // ---- DOM → 位置 ----

    /** 段落の始めの境界点。 */
    DomPoint start() {
        return startOf(0);
    }

    private DomPoint startOf(int i) {
        if (kinds[i] == EMPTY) return new DomPoint(nodes[i], 0);
        return value(i, RAW) >= 0 ? new DomPoint(nodes[i], value(i, RAW)) : DomSelectionNav.beforeNode(nodes[i]);
    }

    /** 境界点 {@code p} より前にある平文の文字の数。 */
    int offsetOf(DomPoint p) {
        int lo = 0, hi = kinds.length; // 始めが p より前にある区間の数
        while (lo < hi) {
            int m = (lo + hi) >>> 1;
            if (DomSelectionNav.compare(startOf(m), p) < 0) lo = m + 1;
            else hi = m;
        }
        if (lo == 0) return 0;
        int i = lo - 1;
        if (p.node() != nodes[i]) return flatEnd(i);
        if (value(i, RAW) < 0) return p.offset() == 0 ? flat(i) : flatEnd(i); // 画像ほかの中の点: 手前か後ろ
        return even(i) ? Math.min(flatEnd(i), flat(i) + p.offset() - value(i, RAW)) : flatEnd(i);
    }

    /** 文字の節 {@code node} の箱の中身の {@code shown} 番目の文字の前の位置（節の文字がこの段落に無ければ -1）。 */
    public int offsetOfShown(HtmlNode node, int shown) {
        int i = spanAt(offsetOf(new DomPoint(node, 0)));
        if (nodes[i] != node) return -1;
        while (i + 1 < kinds.length && nodes[i + 1] == node && value(i + 1, SHOWN) <= shown) i++;
        int d = shown - value(i, SHOWN);
        if (d <= 0) return flat(i);
        return even(i) ? Math.min(flatEnd(i), flat(i) + d) : flatEnd(i);
    }

    /** 物だけの段落（{@link #solid}）の、物の中の節か。 */
    boolean holds(HtmlNode node) {
        return solid && DomSelectionNav.isInside(nodes[0], node);
    }

    // ---- 行 ----

    public int lineStart(int at) {
        return text.lastIndexOf('\n', at - 1) + 1;
    }

    public int lineEnd(int at) {
        int e = text.indexOf('\n', at);
        return e < 0 ? text.length() : e;
    }

    /** 段落 1 つの作業域（文字を足す順は文書の順）。 */
    static final class Builder {
        private final StringBuilder text = new StringBuilder();
        private byte[] kinds = new byte[4];
        private HtmlNode[] nodes = new HtmlNode[4];
        private int[] spans = new int[4 * STRIDE];
        private HtmlNode[] boxes;
        private int count;

        boolean isEmpty() {
            return count == 0;
        }

        /**
         * 節 {@code node} の文字列の {@code [raw, rawEnd)}（箱の中身では {@code [shown, shownEnd)}）が出す文字 {@code chars[from, to)}。{@code kind} は
         * {@link #TEXT} か {@link #KEPT}。
         */
        void text(byte kind, HtmlNode node, @Nullable HtmlNode box, CharSequence chars, int from, int to, int raw, int rawEnd, int shown,
                  int shownEnd) {
            int n = to - from, last = count - 1;
            boolean even = rawEnd - raw == n && shownEnd - shown == n;
            if (even && last >= 0 && kinds[last] == kind && nodes[last] == node && spans[last * STRIDE + RAW_END] == raw
                    && spans[last * STRIDE + SHOWN_END] == shown && evenLast(last)) { // 前の区間の続き
                spans[last * STRIDE + RAW_END] = rawEnd;
                spans[last * STRIDE + SHOWN_END] = shownEnd;
            } else {
                span(kind, node, box, raw, rawEnd, shown, shownEnd);
            }
            text.append(chars, from, to);
        }

        private boolean evenLast(int i) {
            int n = text.length() - spans[i * STRIDE + FLAT];
            return spans[i * STRIDE + RAW_END] - spans[i * STRIDE + RAW] == n && spans[i * STRIDE + SHOWN_END] - spans[i * STRIDE + SHOWN] == n;
        }

        /** 節 {@code node} が出す 1 文字 {@code c}（行を割る {@code <br>} か、1 つの物）。 */
        void put(byte kind, HtmlNode node, @Nullable HtmlNode box, char c) {
            span(kind, node, box, -1, -1, 0, 0);
            text.append(c);
        }

        /** 幅 0 の置き場（{@code [raw, rawEnd)} は保った改行の位置。{@code <br>} とブロックは負）。 */
        void mark(byte kind, HtmlNode node, @Nullable HtmlNode box, int raw, int rawEnd, int shown) {
            span(kind, node, box, raw, rawEnd, shown, shown + 1);
        }

        private void span(byte kind, HtmlNode node, @Nullable HtmlNode box, int raw, int rawEnd, int shown, int shownEnd) {
            if (count == kinds.length) {
                kinds = java.util.Arrays.copyOf(kinds, count * 2);
                nodes = java.util.Arrays.copyOf(nodes, count * 2);
                spans = java.util.Arrays.copyOf(spans, count * 2 * STRIDE);
                if (boxes != null) boxes = java.util.Arrays.copyOf(boxes, count * 2);
            }
            kinds[count] = kind;
            nodes[count] = node;
            if (box != null) {
                if (boxes == null) boxes = new HtmlNode[kinds.length];
                boxes[count] = box;
            }
            int at = count++ * STRIDE;
            spans[at + FLAT] = text.length();
            spans[at + RAW] = raw;
            spans[at + RAW_END] = rawEnd;
            spans[at + SHOWN] = shown;
            spans[at + SHOWN_END] = shownEnd;
        }

        /** 段落を作り、作業域を空にする。 */
        EditParagraph build(boolean solid, boolean island) {
            EditParagraph p = new EditParagraph(this, solid, island);
            text.setLength(0);
            java.util.Arrays.fill(nodes, 0, count, null);
            boxes = null;
            count = 0;
            return p;
        }
    }
}
