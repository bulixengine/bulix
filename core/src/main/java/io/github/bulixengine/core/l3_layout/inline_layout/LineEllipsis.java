package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.text.BidiText;
import io.github.bulixengine.core.l1_base.text.Graphemes;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LineCut;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.FirstLine;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.LineAtoms;
import java.util.List;

/**
 * {@code text-overflow}（CSS Overflow 4 §4.1。BX-345 ㉒）: 行からあふれた中身のどこまでを見せ、代わりの文字列をどこに描くかを決める。
 * レイアウトの片・原子・箱の分は変えず（キャレット・当たり・スクロールの範囲は元の並びのまま）、描く側が読む切り方（{@link LineCut}）だけを行に
 * 記録する。
 *
 * <p>決め方は Chrome の {@code LineTruncator} と同じで、並べ替えた後の見た目の順に、行の終わりの側から見る: 代わりの文字列と一緒に行に入る
 * 最初の物の後ろに置く。文字は書記素クラスタの境目で切り、原子は切らずに余白ごと隠す。行の最初の物は入らなくても見せる（文字は 1 つの
 * クラスタ。箱の端で切れる）。畳んだ空白も物で、入れば代わりの文字列はその後ろに付く。代わりの文字列は容器の書式で描き、{@code ::first-line} は
 * 効かない（Chrome と同じ）。</p>
 */
final class LineEllipsis {
    private final LinePiece[] pieces;
    private final boolean[] rtl;
    private final boolean back;
    private final Style container, firstLine;
    private final LayoutSession s;
    /** 行の頭の側から並べた物（{@link #pieces} の添字。原子はその後ろの番号、空白は {@code pieces.length + 原子の数}）と、頭からの位置・大きさ。 */
    private final int[] item;
    private final float[] at, size;
    private int n;

    private LineEllipsis(Style container, Style firstLine, LinePiece[] pieces, boolean[] rtl, int atoms, LayoutSession s) {
        this.container = container;
        this.firstLine = firstLine;
        this.pieces = pieces;
        this.rtl = rtl;
        this.back = LineAlign.rtl(container);
        this.s = s;
        int most = 2 * (pieces.length + atoms);
        item = new int[most];
        at = new float[most];
        size = new float[most];
    }

    /**
     * 行の内容の右の端が幅を超えた行の切り方（切らなければ null）。{@code firstLine} は最初の行の {@code ::first-line}（無ければ null）、
     * {@code pieces}・{@code rtl} は相対位置のずれを足す前の片と右から左の印（見た目の順）、{@code pc}・{@code order} はその前の空白、{@code aPos} は
     * 原子の置き場所（{@link LineAtoms#at}）、{@code left}・{@code width} は行の座標での見える範囲、{@code base} は行の上端からベースラインまで。
     */
    static LineCut cut(Style container, Style firstLine, LinePiece[] pieces, boolean[] rtl, LinePieces pc, int[] order, List<float[]> aPos,
                                float left, float width, float base, LayoutSession s) {
        String mark = container.facts.overflowMark;
        if (mark == null) return null;
        int k = pieces.length, atoms = aPos.size();
        LineEllipsis e = new LineEllipsis(container, firstLine, pieces, rtl, atoms, s);
        for (int i = 0; i < k + atoms; i++) {
            float[] a = i < k ? null : aPos.get(i - k);
            int p = i < k ? order == null ? i : order[i] : -1;
            e.add(i, a == null ? pieces[i].x() : a[LineAtoms.OUTER_X], a == null ? pieces[i].width() : a[LineAtoms.OUTER_W], left, width);
            float gapAt = a == null ? pc.gapAt[p] : a[LineAtoms.GAP_X], gap = a == null ? pc.gapWidth(p) : a[LineAtoms.GAP_W];
            if (gap > 0 && !Float.isNaN(gapAt)) e.add(k + atoms, gapAt, gap, left, width);
        }
        String text = BidiText.toVisual(mark, e.back);
        TextRun.Metrics m = TextRun.Metrics.of(new BoxNode(null, container, BoxKind.TEXT, text, BoxChunk.EMPTY), container, null, -1, s);
        return e.place(text, m, atoms, left, width, base);
    }

    /** 物 {@code i}（左端 {@code x}、幅 {@code w}）を、行の頭からの位置の順に入れる（片は見た目の順に来るので、動かすのは原子と空白の前後だけ）。 */
    private void add(int i, float x, float w, float left, float width) {
        float from = back ? left + width - x - w : x - left;
        int j = n++;
        for (; j > 0 && at[j - 1] > from; j--) {
            at[j] = at[j - 1];
            size[j] = size[j - 1];
            item[j] = item[j - 1];
        }
        at[j] = from;
        size[j] = w;
        item[j] = i;
    }

    private LineCut place(String text, TextRun.Metrics m, int atoms, float left, float width, float base) {
        float mark = text.isEmpty() ? 0 : m.advance(0, text.length());
        int k = pieces.length;
        for (int last = n - 1; last >= 0; last--) {
            float room = width - at[last];
            if (room <= 0) continue; // 見える範囲の外
            room += InlineFlow.EPS - mark;
            int i = item[last];
            float shown = size[last];
            int from = i < k ? pieces[i].start() : 0, to = i < k ? pieces[i].end() : 0;
            if (room < shown) {
                if (i >= k) { // 原子と空白は切らない
                    if (last > 0) continue;
                } else {
                    boolean same = same(i);
                    TextRun.Metrics run = metrics(i);
                    int cut = fit(run, i, same, room);
                    if (cut < 0 && last > 0) continue;
                    if (cut < 0) cut = first(i, same);
                    if (same) to = cut;
                    else from = cut;
                    shown = run.advance(from, to, rtl(i));
                }
            }
            float end = at[last] + shown, x = back ? left + width - end : left + end;
            boolean partial = i < k && (from != pieces[i].start() || to != pieces[i].end());
            boolean[] hidden = null; // 片は見た目の順なので、隠すのは終わりの側の続き
            int shownPieces = 0;
            for (int j = 0; j < n; j++) {
                if (item[j] < k) {
                    if (j <= last) shownPieces++;
                } else if (j > last && item[j] < k + atoms) {
                    if (hidden == null) hidden = new boolean[atoms];
                    hidden[item[j] - k] = true;
                }
            }
            float dx = partial && back ? pieces[i].width() - shown : 0;
            return new LineCut(text, back ? x - mark : x, base - m.ascent(), mark, m.ascent() + m.descent(), m.glyphBase(),
                    back ? k - shownPieces : 0, back ? k : shownPieces, partial ? i : -1, from, to, dx, shown, hidden);
        }
        return null; // 見せる物が無い
    }

    private boolean rtl(int i) {
        return rtl != null && rtl[i];
    }

    /** 片 {@code i} の字が行の頭から終わりへ進むか。 */
    private boolean same(int i) {
        return rtl(i) == back;
    }

    private TextRun.Metrics metrics(int i) {
        BoxNode box = pieces[i].text();
        return TextRun.Metrics.of(box, firstLine == null ? box.style : FirstLine.of(box.style, container, firstLine), null, -1, s);
    }

    /** 片 {@code i} の、行の頭の側から幅 {@code room} に入る所の切れ目（1 つも入らなければ -1）。 */
    private int fit(TextRun.Metrics run, int i, boolean same, float room) {
        LinePiece p = pieces[i];
        if (room <= 0) return -1;
        int[] b = Graphemes.boundaries(p.text().text, p.start(), p.end());
        int lo = -1, hi = b.length - 2; // same なら頭からの、逆なら後ろからの、入る最も多いクラスタの数 - 1
        while (lo < hi) {
            int c = (lo + hi + 1) >>> 1;
            float w = same ? run.advance(p.start(), b[c], rtl(i)) : run.advance(b[b.length - 2 - c], p.end(), rtl(i));
            if (w <= room) lo = c;
            else hi = c - 1;
        }
        return lo < 0 ? -1 : same ? b[lo] : b[b.length - 2 - lo];
    }

    /** 片 {@code i} の、行の頭の側の最初の書記素クラスタの切れ目。 */
    private int first(int i, boolean same) {
        LinePiece p = pieces[i];
        int[] b = Graphemes.boundaries(p.text().text, p.start(), p.end());
        return same ? b[0] : b.length > 1 ? b[b.length - 2] : p.start();
    }
}
