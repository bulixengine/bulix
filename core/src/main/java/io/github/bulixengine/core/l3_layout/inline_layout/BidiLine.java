package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans.Open;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans.SpanAt;

import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.LineAtoms;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * 1 行の双方向の並べ替え（UAX #9 の L2。CSS Writing Modes 3 §2.4。BX-308 ①）。{@link InlineLineBuilder} の作業域で、行に置いた項目
 * （文字の片・原子・畳まれた空白・字下げとタブ）を論理の順に段つきで覚え、行を閉じるときに視覚の順へ並べ直して左から置き直す。
 *
 * <p>インライン要素の箱は並べ替えの単位にしない（Chrome の LayoutNG と同じ）: 並べ替えた後、箱の中身の項目が視覚の順で続く範囲ごとに
 * 箱の分を作り、行の左の縁（余白・枠線・padding）と右の縁を範囲の外側に付ける。左の縁を持つのは、左から右の箱なら開始端の行、
 * 右から左の箱なら終了端の行（CSS Writing Modes 3 §2.4.2・CSS Break 3 §5.4 の {@code slice}）。中身が並べ替えで離れた箱は
 * 範囲ごとに分かれ、左の縁は最も左の範囲、右の縁は最も右の範囲だけが持つ。中身の無い箱は開いた位置の印（幅 0）で置く。</p>
 *
 * <p>段は {@link InlineBidi} が段落全体で決めた値。行の項目の段に奇数が無く段落が左から右なら並べ替えない（{@link #reorders}）。</p>
 */
final class BidiLine {
    private static final byte PIECE = 0, ATOM = 1, GAP = 2, FIXED = 3, MARK = 4, CUT = 5;

    private final byte base;
    private byte[] kind = new byte[16], level = new byte[16];
    private int[] ref = new int[16];
    private float[] width = new float[16], lead = new float[16];
    private boolean[] carry = new boolean[16];
    private Open[] owner = new Open[16];
    private int n;
    /** {@link #compose} の結果: 文字の片を視覚の順に並べた片の番号と、片ごと・原子ごとの右から左の印。 */
    int[] pieceOrder;
    boolean[] pieceRtl, atomRtl;

    BidiLine(byte base) {
        this.base = base;
    }

    /** 文字の片 {@code index}（行を組む側の片の配列の番号。幅は閉じるときに読む）。 */
    void piece(int index, byte lv, Open o) {
        add(PIECE, index, 0, 0, lv, o, false);
    }

    /** 原子 {@code index}（外側の幅 {@code outerW}、左の余白 {@code marginLeft}）。 */
    void atom(int index, float outerW, float marginLeft, byte lv, Open o) {
        add(ATOM, index, outerW, marginLeft, lv, o, false);
    }

    /** 畳まれた空白（両端揃えの機会）。{@code carried} は箱の開始端の前へ出した空白（行末なら行に数えない）。 */
    void gap(float w, byte lv, Open o, boolean carried) {
        if (w > 0) add(GAP, -1, w, 0, lv, o, carried);
    }

    /** 字下げ・タブ（段落の段。UAX #9 の L1 でタブは段落の段へ戻る）。 */
    void fixed(float w, Open o) {
        if (w > 0) add(FIXED, -1, w, 0, base, o, false);
    }

    /** 箱 {@code o} の中の改行（幅 0。段落の区切りは段落の段なので、箱の分が行の終わりの側にも出る。UAX #9 の L1）。 */
    void end(Open o) {
        add(FIXED, -1, 0, 0, base, o, false);
    }

    /** 箱 {@code o} を開いた位置の印（中身が無い箱だけが使う）。 */
    void mark(Open o, byte lv) {
        add(MARK, -1, 0, 0, lv, o, false);
    }

    /**
     * 次に足す項目の前にある分離の境目（囲む側の段 {@code lv}。無ければ -1 で、何もしない）。分離の書式文字は囲む側の中立の字なので、中と外の項目が
     * 同じ高さの段でも 1 続きに裏返さない（UAX #9 の X5a・L2。BX-345 ㉑）。並べ替えにだけ使い、行には残さない。
     */
    void cut(byte lv) {
        if (lv >= 0 && n > 0) add(CUT, -1, 0, 0, lv, null, false);
    }

    /** 行末の、箱の開始端の前へ出した空白を除く（行の幅に数えない）。 */
    void dropTrailingCarry() {
        for (int i = n - 1; i >= 0; i--) {
            if (kind[i] == GAP && carry[i]) {
                System.arraycopy(kind, i + 1, kind, i, n - i - 1);
                System.arraycopy(level, i + 1, level, i, n - i - 1);
                System.arraycopy(ref, i + 1, ref, i, n - i - 1);
                System.arraycopy(width, i + 1, width, i, n - i - 1);
                System.arraycopy(lead, i + 1, lead, i, n - i - 1);
                System.arraycopy(carry, i + 1, carry, i, n - i - 1);
                System.arraycopy(owner, i + 1, owner, i, n - i - 1);
                n--;
                return;
            }
            if (kind[i] < MARK && (kind[i] != FIXED || width[i] != 0)) return; // 幅 0 は箱の中の改行（end）
        }
    }

    /**
     * 行の終わりの空白・タブ（それを囲む・後ろに続く、中身の無い箱の印も）を段落の段へ戻す（UAX #9 の L1。BX-345 ⑲）。文字の片の末の空白は
     * 別の片に割る（{@code metrics} はその節の書式）。以前は空白が前の語の段のままで、右から左の段落の行末の空白が語の右に出た。
     */
    void settleTail(LinePieces pc, Function<BoxNode, TextRun.Metrics> metrics) {
        for (int i = n - 1; i >= 0; i--) {
            if (kind[i] == ATOM) return;
            if (kind[i] == PIECE) {
                int k = ref[i], c = pc.end[k];
                String t = pc.box.get(k).text;
                while (c > pc.start[k] && TextRun.breakSpace(t.charAt(c - 1))) c--;
                if (c > pc.start[k]) {
                    if (c == pc.end[k] || level[i] == base) return;
                    add(PIECE, pc.split(k, c, metrics.apply(pc.box.get(k))), 0, 0, base, owner[i], false);
                    for (int j = n - 1; j > i + 1; j--) swap(j, j - 1); // 割った空白は元の片のすぐ後ろ
                    return;
                }
            }
            level[i] = base;
        }
    }

    private void swap(int a, int b) {
        byte k = kind[a], lv = level[a];
        int r = ref[a];
        float w = width[a], l = lead[a];
        boolean c = carry[a];
        Open o = owner[a];
        kind[a] = kind[b];
        level[a] = level[b];
        ref[a] = ref[b];
        width[a] = width[b];
        lead[a] = lead[b];
        carry[a] = carry[b];
        owner[a] = owner[b];
        kind[b] = k;
        level[b] = lv;
        ref[b] = r;
        width[b] = w;
        lead[b] = l;
        carry[b] = c;
        owner[b] = o;
    }

    /** 行を並べ替えるか（段落が右から左、または奇数の段の項目がある）。 */
    boolean reorders() {
        if ((base & 1) != 0) return true;
        for (int i = 0; i < n; i++) if ((level[i] & 1) != 0) return true;
        return false;
    }

    void clear() {
        Arrays.fill(owner, 0, n, null);
        n = 0;
    }

    private void add(byte k, int r, float w, float l, byte lv, Open o, boolean c) {
        if (n == kind.length) {
            int cap = n * 2;
            kind = Arrays.copyOf(kind, cap);
            level = Arrays.copyOf(level, cap);
            ref = Arrays.copyOf(ref, cap);
            width = Arrays.copyOf(width, cap);
            lead = Arrays.copyOf(lead, cap);
            carry = Arrays.copyOf(carry, cap);
            owner = Arrays.copyOf(owner, cap);
        }
        kind[n] = k;
        ref[n] = r;
        width[n] = w;
        lead[n] = l;
        level[n] = lv;
        owner[n] = o;
        carry[n] = c;
        n++;
    }

    /** 箱の分の 1 つの範囲（視覚の順の項目 {@code [from, to]}）。 */
    private static final class Run {
        final int box, from;
        int to;
        boolean left, right;
        float l, r;

        Run(int box, int from) {
            this.box = box;
            this.from = from;
            this.to = from;
        }
    }

    /**
     * 行を視覚の順に置き直す。片 {@code pc}・原子 {@code aPos} の左端と前の空白を書き換え、{@code spanAt} を視覚の範囲ごとの箱の分に置き換え、行の
     * 幅（左の縁から右の縁まで）を返す。片の視覚の順は {@link #pieceOrder}。
     */
    float compose(LinePieces pc, List<float[]> aPos, List<SpanAt> spanAt) {
        int pieces = pc.size(), nb = spanAt.size();
        // 箱ごとの中身の項目の数（印を除く）。中身の無い箱だけが印を使う
        int[] content = new int[nb];
        for (int i = 0; i < n; i++) {
            if (kind[i] >= MARK) continue;
            for (Open o = owner[i]; o != null; o = o.parent) {
                int b = indexOf(spanAt, o);
                if (b >= 0) content[b]++;
            }
        }
        int[] keep = new int[n];
        boolean[] marked = new boolean[nb];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (kind[i] == MARK) {
                int b = indexOf(spanAt, owner[i]);
                if (b < 0 || content[b] > 0 || marked[b]) continue;
                marked[b] = true;
            }
            keep[m++] = i;
        }
        int[] ord = visualOrder(keep, m);
        int kept = 0;
        for (int p = 0; p < m; p++) if (kind[ord[p]] != CUT) ord[kept++] = ord[p];
        m = kept;
        List<Run> runs = boxRuns(ord, m, spanAt);
        // 範囲の始まり・終わりの位置ごとの範囲（始まりは外側の箱から、終わりは内側の箱から）
        List<List<Run>> starts = new ArrayList<>(m), ends = new ArrayList<>(m);
        for (int p = 0; p < m; p++) {
            starts.add(null);
            ends.add(null);
        }
        for (Run r : runs) {
            if (starts.get(r.from) == null) starts.set(r.from, new ArrayList<>(2));
            if (ends.get(r.to) == null) ends.set(r.to, new ArrayList<>(2));
            starts.get(r.from).add(r);
            ends.get(r.to).add(r);
        }
        pieceOrder = new int[pieces];
        pieceRtl = new boolean[pieces];
        atomRtl = new boolean[aPos.size()];
        int placed = 0;
        float x = 0, gapX = Float.NaN, gapW = 0;
        for (int p = 0; p < m; p++) {
            List<Run> s = starts.get(p);
            if (s != null) {
                s.sort((a, b) -> Integer.compare(spanAt.get(a.box).ob().depth, spanAt.get(b.box).ob().depth));
                for (Run r : s) {
                    BoxGeometry g = spanAt.get(r.box).ob().g;
                    if (r.left) x += g.mL;
                    r.l = x;
                    if (r.left) x += g.bL + g.pL;
                }
            }
            int i = ord[p];
            switch (kind[i]) {
                case PIECE -> {
                    int k = ref[i];
                    pc.x[k] = x;
                    pc.gap(k, gapX, gapW);
                    pieceRtl[k] = (level[i] & 1) != 0;
                    if (placed < pieces) pieceOrder[placed++] = k;
                    x += pc.w[k];
                    gapX = Float.NaN;
                }
                case ATOM -> {
                    float[] a = aPos.get(ref[i]);
                    a[0] = x + lead[i];
                    a[LineAtoms.OUTER_X] = x;
                    a[LineAtoms.GAP_X] = gapX;
                    a[LineAtoms.GAP_W] = gapW;
                    atomRtl[ref[i]] = (level[i] & 1) != 0;
                    x += width[i];
                    gapX = Float.NaN;
                }
                case GAP -> {
                    gapW = width[i] + (Float.isNaN(gapX) ? 0 : gapW);
                    if (Float.isNaN(gapX)) gapX = x;
                    x += width[i];
                }
                case FIXED -> {
                    x += width[i];
                    gapX = Float.NaN;
                }
                default -> { }
            }
            List<Run> e = ends.get(p);
            if (e != null) {
                e.sort((a, b) -> Integer.compare(spanAt.get(b.box).ob().depth, spanAt.get(a.box).ob().depth));
                for (Run r : e) {
                    BoxGeometry g = spanAt.get(r.box).ob().g;
                    if (r.right) x += g.pR + g.bR;
                    r.r = x;
                    if (r.right) x += g.mR;
                }
            }
        }
        if (placed < pieces) { // 記録の漏れ（起きない）: 残りの片を元の順で後ろへ
            boolean[] seen = new boolean[pieces];
            for (int j = 0; j < placed; j++) seen[pieceOrder[j]] = true;
            for (int k = 0; k < pieces; k++) if (!seen[k]) pieceOrder[placed++] = k;
        }
        List<SpanAt> out = new ArrayList<>(runs.size());
        for (Run r : runs) {
            SpanAt sa = spanAt.get(r.box);
            out.add(new SpanAt(sa.ob(), r.l, Math.max(r.l, r.r), r.left, r.right));
        }
        spanAt.clear();
        spanAt.addAll(out);
        return x;
    }

    /** 残した項目 {@code keep[0, m)} の視覚の順（UAX #9 の L2: 最も高い段から最も低い奇数の段まで、その段以上の連なりを逆にする）。 */
    private int[] visualOrder(int[] keep, int m) {
        int[] ord = Arrays.copyOf(keep, m);
        int max = 0, min = Integer.MAX_VALUE;
        for (int p = 0; p < m; p++) {
            int lv = level[ord[p]];
            max = Math.max(max, lv);
            min = Math.min(min, lv);
        }
        for (int lv = max, lowestOdd = min | 1; lv >= lowestOdd; lv--) { // 最も低い奇数の段は、行の最も低い段を奇数へ上げた段（ICU と同じ）
            for (int p = 0; p < m; ) {
                if (level[ord[p]] < lv) {
                    p++;
                    continue;
                }
                int q = p;
                while (q < m && level[ord[q]] >= lv) q++;
                for (int a = p, b = q - 1; a < b; a++, b--) {
                    int t = ord[a];
                    ord[a] = ord[b];
                    ord[b] = t;
                }
                p = q;
            }
        }
        return ord;
    }

    /** 箱ごとに、中身の項目が視覚の順で続く範囲を作り、左右の縁を最も左・最も右の範囲に付ける。 */
    private List<Run> boxRuns(int[] ord, int m, List<SpanAt> spanAt) {
        List<Run> runs = new ArrayList<>();
        for (int b = 0, nb = spanAt.size(); b < nb; b++) {
            SpanAt sa = spanAt.get(b);
            Run cur = null, first = null;
            for (int p = 0; p < m; p++) {
                if (!inside(ord[p], sa.ob())) continue;
                if (cur != null && cur.to == p - 1) {
                    cur.to = p;
                } else {
                    cur = new Run(b, p);
                    if (first == null) first = cur;
                    runs.add(cur);
                }
            }
            if (first == null) continue;
            boolean rtl = LineAlign.rtl(sa.ob().box.style);
            first.left = rtl ? sa.endEdge() : sa.startEdge();
            cur.right = rtl ? sa.startEdge() : sa.endEdge();
        }
        return runs;
    }

    private boolean inside(int item, Open box) {
        for (Open o = owner[item]; o != null; o = o.parent) if (o == box) return true;
        return false;
    }

    private static int indexOf(List<SpanAt> spanAt, Open o) {
        for (int b = 0, nb = spanAt.size(); b < nb; b++) if (spanAt.get(b).ob() == o) return b;
        return -1;
    }
}
