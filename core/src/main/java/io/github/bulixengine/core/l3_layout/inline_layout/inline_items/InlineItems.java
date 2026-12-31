package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.BoxGeomStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Insets;
import java.util.Arrays;
import java.util.List;

/**
 * インライン整形の文脈（IFC）の内容を、文書の順に平らに並べた項目の列（BX-308 ②。Chrome の {@code InlineItem} の列に当たる）。
 * {@code InlineItemsBuilder} が IFC ごとに 1 回作る不変の値で、行を組む側（{@code InlineLineBuilder}）・内在サイズ（{@code InlineMeasure}）・
 * 段落の双方向の段（{@code InlineBidi}）の 3 つが同じ列を先頭から読む（以前は 3 つがそれぞれ箱の木を再帰で辿り、辿り方の規則を写していた）。
 *
 * <p>項目の種類: 文字の節 {@link #TEXT}・インライン要素の開始 {@link #OPEN} と終了 {@link #CLOSE}・インライン水準の原子 {@link #ATOM}・
 * {@code <br>} {@link #BREAK}・{@code <wbr>} {@link #WBR}・流れの外の箱 {@link #OOF}・行を割るブロック {@link #SPLIT}
 * （CSS 2.1 §9.2.1.1）・行の中で置く float {@link #FLOAT}（行を割らず、折り返しの機会も作らない。{@code LineFloats}。BX-345 ⑱）。
 * {@code display: contents} は項目を作らず中身を続けて並べ、{@code display: none} は並べない。
 * {@link #whiteSpace} は項目の親（インラインの持ち主）の {@code white-space}（原子の前後と {@code <wbr>} の機会を決める）。</p>
 *
 * <p>区間（インラインの中のブロックで割った内容。区間 {@code k} は {@code k} 番目の {@link #SPLIT} の後ろ）は添字の範囲
 * {@code [segmentStart(k), segmentEnd(k))} で、区間の頭で開いているインライン要素は {@link #openIn} の続き。</p>
 */
public final class InlineItems {
    public static final byte TEXT = 0, OPEN = 1, CLOSE = 2, ATOM = 3, BREAK = 4, WBR = 5, OOF = 6, SPLIT = 7, FLOAT = 8;
    /** {@link #code} の種類のビットの数。 */
    private static final int KIND_BITS = 4;

    private static final int[] NO_SPLITS = new int[0];

    /**
     * 項目ごとの種類（下の {@link #KIND_BITS} ビット）と、対になる項目の添字 + 1（上のビット。{@link #OPEN} は自分の {@link #CLOSE}、{@link #CLOSE} は自分の
     * {@link #OPEN}。他は 0）。1 本の配列に詰める（IFC を組むたびに作るので、物と配列の数を減らす。容量は子の数から始め、足りなければ倍）。
     */
    private int[] code;
    private BoxNode[] box;
    /** 親の {@code white-space} が容器（{@link #containerWs}）と違う項目が出るまで null（多くの IFC は作らない）。 */
    private WhiteSpace[] ws;
    private final WhiteSpace containerWs;
    /** {@link #SPLIT} の添字（文書の順）。 */
    private int[] splits = NO_SPLITS;
    /** {@link #SPLIT} の所で開いているインライン要素の開始の項目（外側が先。{@link #openIn}）。 */
    private int[][] opens;
    private int nSplits;
    /** 項目の数。{@code InlineItemsBuilder} が並べ終えた後は変えない（列は不変の値として読む）。 */
    int size;

    public int size() { return size; }

    public InlineItems(int capacity, WhiteSpace containerWs) {
        code = new int[capacity];
        box = new BoxNode[capacity];
        this.containerWs = containerWs;
    }

    /** 項目を足す（{@code InlineItemsBuilder} だけが並べる間に呼ぶ）。添字を返す。 */
    public int append(byte kind, BoxNode b, WhiteSpace parentWs) {
        int n = size;
        if (n == code.length) {
            code = Arrays.copyOf(code, n * 2);
            box = Arrays.copyOf(box, n * 2);
            if (ws != null) ws = Arrays.copyOf(ws, n * 2);
        }
        if (ws == null && parentWs != containerWs) {
            ws = new WhiteSpace[code.length];
            Arrays.fill(ws, 0, n, containerWs);
        }
        if (ws != null) ws[n] = parentWs;
        code[n] = kind;
        box[n] = b;
        if (kind == SPLIT) {
            if (nSplits == splits.length) {
                splits = Arrays.copyOf(splits, Math.max(2, nSplits * 2));
                opens = opens == null ? new int[splits.length][] : Arrays.copyOf(opens, splits.length);
            }
            opens[nSplits] = open(nSplits == 0 ? NO_SPLITS : opens[nSplits - 1], segmentStart(nSplits), n);
            splits[nSplits++] = n;
        }
        size = n + 1;
        return n;
    }

    /** {@code open}（{@link #OPEN}）と {@code close}（{@link #CLOSE}）を対にする。 */
    public void pair(int open, int close) {
        code[open] |= (close + 1) << KIND_BITS;
        code[close] |= (open + 1) << KIND_BITS;
    }

    public byte kind(int i) {
        return (byte) (code[i] & (1 << KIND_BITS) - 1);
    }

    public BoxNode box(int i) {
        return box[i];
    }

    /** 項目 {@code i} の親（インラインの持ち主）の {@code white-space}。 */
    public WhiteSpace whiteSpace(int i) {
        return ws == null ? containerWs : ws[i];
    }

    /**
     * 項目 {@code from}（文字・原子）と後ろの項目 {@code to} の最も近い共通の祖先の {@code white-space}（CSS Text 3 §5.1: 2 字の境目の
     * 折り返しの機会は共通の祖先の {@code white-space} が決める。BX-345 ⑰。以前は後ろの節の値で、{@code <span style="white-space:pre">X</span>&#x200B;<span
     * style="white-space:pre">X</span>} の ZWSP の後ろで割らなかった）。間で閉じる箱のうち最も外の箱の親が共通の祖先。{@code from} が負なら
     * {@code to} の親の値。
     */
    public WhiteSpace commonWhiteSpace(int from, int to) {
        if (from < 0) return whiteSpace(to);
        WhiteSpace out = whiteSpace(from);
        if (ws == null) return out; // 親の値が全て容器と同じ
        for (int j = from + 1, depth = 0, min = 0; j < to; j++) {
            byte k = kind(j);
            if (k == OPEN) depth++;
            else if (k == CLOSE && --depth < min) {
                min = depth;
                out = whiteSpace(j); // 閉じた箱の親（項目の親は箱の外）
            }
        }
        return out;
    }

    /** 区間 {@code k} の最初の項目の添字（0 は列の頭、{@code k > 0} は {@code k - 1} 番目の割る箱の後ろ。区間が無ければ {@link #size}）。 */
    public int segmentStart(int k) {
        if (k == 0) return 0;
        return k - 1 < nSplits ? splits[k - 1] + 1 : size;
    }

    /** 区間 {@code k} の終わり（{@code k} 番目の割る箱の添字。無ければ {@link #size}）。 */
    public int segmentEnd(int k) {
        return k < nSplits ? splits[k] : size;
    }

    /** 区間 {@code k}（1 以上）の頭で開いたままのインライン要素の開始の項目（外側が先）。 */
    public int[] openIn(int k) {
        return opens[k - 1];
    }

    /**
     * 並べる途中で、まだ閉じていない（{@link #pair} の前の）開始の項目: {@code before}（前の {@link #SPLIT} の所の分）の残りと {@code [from, to)} の分。
     * 前の区間から続けるので、区間の数を掛けた見直しをしない（BX-369。以前は区間ごとに列の頭から探した）。
     */
    private int[] open(int[] before, int from, int to) {
        int n = 0;
        int[] out = Arrays.copyOf(before, before.length + 2);
        for (int o : before) if (code[o] >>> KIND_BITS == 0) out[n++] = o;
        for (int i = from; i < to; i++) {
            if (code[i] != OPEN) continue; // 閉じた要素は対の添字を持つ
            if (n == out.length) out = Arrays.copyOf(out, n * 2);
            out[n++] = i;
        }
        return Arrays.copyOf(out, n);
    }

    /** 項目 {@code i} の直後に続けて閉じるインライン要素の数（最後の語と一緒に行に入る終了端の数）。 */
    public int closingAfter(int i) {
        int n = 0;
        for (int j = i + 1; j < size && kind(j) == CLOSE; j++) n++;
        return n;
    }

    /**
     * 改行（{@code <br>} の項目 {@code i}・改行を保った文字の項目 {@code i} の {@code at} 番目の字）の直後に続けて閉じるインライン要素の数。その
     * 終了端は改行と同じ行に入る（BX-345 ⑲）。改行の後ろに同じ項目の字があれば 0。
     */
    public int closingAfterBreak(int i, int at) {
        return kind(i) == TEXT && at < box(i).text.length() - 1 ? 0 : closingAfter(i);
    }

    /** 行を割る箱（インラインの内容の中にある、流れの中のブロック水準の箱。流れの外の箱と float は割らない）か。 */
    public static boolean splits(BoxNode n) {
        return n.kind.blockLevel() && !n.outOfFlowPositioned() && !FloatSpace.isFloat(n);
    }

    /** 流れの外の箱 {@code n} の元の {@code display}（ブロック化の前の算出値）がインライン水準か（宣言なしの初期値は inline）。 */
    public static boolean originallyInline(BoxNode n) {
        var d = n.style.box.display;
        return d == null || d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.INLINE;
    }

    /** インライン要素（{@code display: contents} を含む）として中へ降りる箱か（文字・原子・ブロック水準の箱・流れの外の箱でないもの）。 */
    public static boolean descends(BoxNode k) {
        return k.kind != BoxKind.NONE && k.kind != BoxKind.TEXT && !k.kind.atomicInline() && !k.outOfFlowPositioned() && !k.kind.blockLevel();
    }

    /**
     * インライン要素 {@code n} が行を割るブロックで終わり、その後ろに続く分（終了端・畳まれる空白・中身の無いインラインの箱）が次の行に何も足さないか。
     * 流れの外の箱（同じ連なりの項目）が続かなければ、そこで連なりを閉じても行は変わらない（BX-369: ブロックを包むリンクの並びを塊に分ける。以前は並びの全体が 1 つの連なりで、1 件の編集が全ての
     * 行とブロックを組み直した）。{@code container} は行の持ち主のスタイル、{@code cw} は % の辺の基準。
     */
    public static boolean endsWithBlock(BoxNode n, Style container, float cw, LayoutSession s) {
        if (!descends(n)) return false;
        for (int i = n.flow.size() - 1; i >= 0; i--) {
            BoxNode k = n.flow.get(i);
            if (k.kind == BoxKind.NONE || k.collapsibleWhitespace()) continue;
            return (splits(k) || endsWithBlock(k, container, cw, s)) && (n.kind == BoxKind.CONTENTS || !adds(n.style, container, cw, s));
        }
        return false;
    }

    /** 中身の無いインラインの箱の続きが行に効くか（行の向きの縁・行の高さと揃え・包含ブロックになる箱の範囲）。 */
    private static boolean adds(Style st, Style container, float cw, LayoutSession s) {
        if (st.facts.positioned || st.box.verticalAlign != BoxGeomStyle.DEFAULT.verticalAlign) return true;
        if (st.facts.lineHeightKind != container.facts.lineHeightKind || st.facts.lineHeightValue != container.facts.lineHeightValue
                || !st.facts.fontStyle.equals(container.facts.fontStyle) || s.face(st) != s.face(container)) return true;
        BoxGeometry g = new BoxGeometry(st, cw, s);
        return g.mL != 0 || g.bL != 0 || g.pL != 0 || g.mR != 0 || g.bR != 0 || g.pR != 0;
    }

    /**
     * インライン要素 {@code n} の内容にある行を割るブロックを、文書の順に {@code out} へ足す（項目の列と同じ規則）。{@code rel} には
     * 同じ順に、箱を囲むインライン要素（{@code n} を含む）の相対位置のずれの和 {dx, dy}（無ければ null）を足す: 相対位置のインラインのずれは
     * 中のブロックにも掛かる（CSS 2.1 §9.2.1.1。BX-345 ⑮）。% の基準は行の持ち主の内容ボックス {@code cbw}・{@code cbh}（行の中の箱と同じ）。
     */
    public static void collect(BoxNode n, List<BoxNode> out, List<float[]> rel, float dx, float dy, float cbw, float cbh, LayoutSession s) {
        float[] own = Insets.relative(n.style, cbw, cbh, s);
        if (own != null) { dx += own[0]; dy += own[1]; }
        for (int i = 0, c = n.flow.size(); i < c; i++) {
            BoxNode k = n.flow.get(i);
            if (k.kind == BoxKind.NONE || k.outOfFlowPositioned()) continue;
            if (splits(k)) {
                out.add(k);
                rel.add(dx == 0 && dy == 0 ? null : new float[]{dx, dy});
            } else if (descends(k)) collect(k, out, rel, dx, dy, cbw, cbh, s);
        }
    }
}
