package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Clear;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l1_base.text.Graphemes;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;

/**
 * インラインの内容の内在サイズ（Engine v3 BX-170・BX-181）。{@link InlineLineBuilder} と同じ規則（{@link TextRun} の割り方と
 * {@link InlineFlow} の境目の機会）で測る。
 *
 * <ul>
 *   <li>max-content: 強制改行の間を 1 行に並べた幅の最大（行末の畳まれる空白・無条件にぶら下がる空白は数えない。{@code pre-wrap} の
 *       保った空白は数える）。行の中の float は同じ行に並べた幅を足す（BX-345 ⑱。以前は前後で行を割って 1 つずつ数えた）。</li>
 *   <li>min-content: 折り返しの機会で区切った塊の幅の最大（塊の後ろのぶら下がる空白は数えない）と、float 1 つずつの幅の最大。</li>
 * </ul>
 */
final class InlineMeasure implements TextRun.Sink {
    private final LayoutSession s;
    private final Style container;
    /** 今の塊の頭の、まだ中身を置いていない箱の開始端の幅（前で割れば、箱と一緒に次の行へ移る）。 */
    private float head;
    /** 原子の内容の内在サイズの文脈（{@link MinMaxContext}。BX-320）。 */
    private final MinMaxContext ctx;
    private float min, max, line, chunk, pending, chunkHang, lineHang;
    private boolean any, pendingWraps;
    /** 今の文字の項目の直後に閉じる箱の数と、改行の直後に閉じる箱のうちまだ閉じていない数。 */
    private int closes, closing;
    /** 今の行に並ぶ float の幅の和と、最後の float が右へ寄るか（{@code clear} が前の float の側なら、その float までで並びを終える）。 */
    private float floats;
    private boolean onRight;
    /** 前の内容との境目の機会（{@link LineBoundary}。行を組む側と同じ規則。{@link #measure} が作る）。 */
    private LineBoundary seam;
    private InlineItems items;
    private TextRun.Metrics run;
    /** 段落の双方向の段（右から左の範囲は描く順で測る。行を組む側と同じ幅。BX-308 ①）。無ければ null。 */
    private final InlineBidi bidi;

    /** 流れの向きが右から左か（float の {@code inline-start}・{@code inline-end} を左右へ写す）。 */
    private final boolean rtl;

    InlineMeasure(Style container, MinMaxContext ctx, InlineBidi bidi, LayoutSession s) {
        this.container = container;
        this.rtl = LineAlign.rtl(container);
        this.ctx = ctx;
        this.bidi = bidi;
        this.s = s;
    }

    /** 項目の列 {@code items} を先頭から測る。 */
    MinMaxSizes measure(InlineItems items, boolean firstLine) {
        if (firstLine) line = chunk = InlineFlow.textIndent(container, Float.NaN, s); // 字下げは最初の行の幅に入る（% は 0。CSS Text 3 §8.1）
        this.items = items;
        seam = new LineBoundary(items);
        float[] endEdge = new float[8]; // 開いているインライン要素の終了端の幅（内側が後ろ）
        int depth = 0;
        for (int i = 0; i < items.size(); i++) {
            BoxNode n = items.box(i);
            switch (items.kind(i)) {
                case InlineItems.TEXT -> text(i, n);
                case InlineItems.FLOAT -> floating(n);
                case InlineItems.SPLIT -> { // インラインの中のブロック: 前後で行が割れ、自分は 1 行を占める（CSS 2.1 §9.2.1.1）
                    endLine();
                    MinMaxSizes c = BoxSizing.outerContribution(n, ctx, s);
                    min = Math.max(min, c.min);
                    max = Math.max(max, c.max);
                }
                case InlineItems.BREAK -> breakLine(items.closingAfterBreak(i, 0));
                case InlineItems.WBR -> {
                    if (items.whiteSpace(i).wraps()) seam.placedSpace(true);
                }
                case InlineItems.ATOM -> { // 割れない塊: 親への寄与（余白込み）
                    MinMaxSizes c = BoxSizing.outerContribution(n, ctx, s);
                    boolean breakable = any && (pending > 0 ? pendingWraps : seam.afterWrapSpace || items.whiteSpace(i).wraps());
                    put(c.max, c.min, 0, breakable);
                    seam.placedAtom(i);
                }
                case InlineItems.OPEN -> {
                    float[] e = InlineFlow.edges(n, Float.NaN, s);
                    line += e[0];
                    chunk += e[0];
                    head += e[0];
                    if (depth == endEdge.length) endEdge = java.util.Arrays.copyOf(endEdge, depth * 2);
                    endEdge[depth++] = e[1];
                }
                case InlineItems.CLOSE -> {
                    float e = endEdge[--depth];
                    line += e;
                    chunk += e;
                    head = 0; // 閉じた箱は中身と同じく行に残る
                    if (closing > 0 && --closing == 0) endLine();
                }
                default -> { } // 流れの外の箱は寄与しない
            }
        }
        return result();
    }

    private void floating(BoxNode n) {
        MinMaxSizes c = BoxSizing.outerContribution(n, ctx, s);
        min = Math.max(min, c.min);
        Clear clear = n.style.box.clear;
        if (floats > 0 && clear != null && (clear == Clear.BOTH || clear == (onRight ? Clear.RIGHT : Clear.LEFT)
                || clear == (onRight == rtl ? Clear.INLINE_START : Clear.INLINE_END))) {
            max = Math.max(max, line - lineHang + floats);
            floats = 0;
        }
        floats += Math.max(0, c.max); // 負の余白で外へ出る float は内容の幅を減らさない
        onRight = FloatSpace.right(n.style, rtl);
    }

    private void text(int item, BoxNode box) {
        if (box.text.isEmpty()) return;
        closes = items.closingAfterBreak(item, box.text.length() - 1);
        seam.enterText(item);
        run = TextRun.Metrics.of(box, box.style, bidi, bidi == null ? -1 : bidi.offset(item), s);
        TextRun.scan(run, this);
        run = null;
    }

    /** 内容を置く（{@code lineW} は 1 行に並べたときの幅、{@code chunkW} は割れない塊への寄与）。 */
    private void put(float lineW, float chunkW, float hang, boolean breakable) {
        float gap = any ? pending : 0;
        if (breakable) {
            closeChunk();
            line += gap + lineW;
            chunk += chunkW;
        } else {
            line += gap + lineW;
            chunk += gap + chunkW;
        }
        head = 0;
        chunkHang = hang;
        lineHang = hang;
        pending = 0;
        pendingWraps = false;
        any = true;
    }

    /** 割れない塊を終える（頭の開始端だけの分は次の塊へ移す。BX-345 ⑲。以前は前の塊に足し、後ろの語の塊が箱の端の分だけ狭かった）。 */
    private void closeChunk() {
        min = Math.max(min, chunk - head - chunkHang);
        chunk = head;
        chunkHang = 0;
    }

    // ---- TextRun.Sink ----

    @Override
    public boolean triesWhole() {
        return false;
    }

    @Override
    public boolean fits(float w) {
        return false;
    }

    @Override
    public void space(float w, boolean wraps, int at) {
        pending = Math.max(pending, w);
        pendingWraps |= wraps;
    }

    @Override
    public void word(int start, int end, float w, float hang, boolean first) {
        String t = run.box().text;
        boolean breakable;
        if (!first) breakable = run.ws().wraps();
        else if (!any) breakable = false;
        else if (pending > 0) breakable = pendingWraps;
        else breakable = seam.breaksBefore(t.codePointAt(start), run.wb(), run.style().facts.lineBreak);
        if (run.style().facts.overflowWrapAnywhere && run.ws().wraps()) {
            // 要素の境目も書記素クラスタの境目なら割れる（span-002 の {@code X</span><span>.}。BX-345 ⑰。以前は境目の UAX #14 だけを見て
            // 前の塊に続けたので、min-content が境目の数だけ広かった）
            if (first && any && !Graphemes.continuesCluster(t.codePointAt(start))) breakable = true;
            anywhere(start, end, w, hang, breakable);
        }
        else if (any && hang > 0 && w - hang <= InlineFlow.EPS) put(w, w, chunkHang + pending + hang, false); // ぶら下がる空白だけの語は前の空白と 1 続き
        else put(w, w, hang, breakable);
        // max-content の行の末は強制の改行か流れの終わりの前で、保った空白（pre-wrap）はそこでは条件つきでぶら下がるだけ（入るなら
        // ぶら下がらない）なので幅に数える（CSS Text 3 §4.1.3。BX-345 ⑬）。畳む型のその他の空白は無条件にぶら下がる
        if (!run.ws().collapses()) lineHang = 0;
        // ハイフンで割れる語: 割ったときに行の末に入るハイフンまでが割れない塊（CSS Text 3 §5.4。BX-308 ②）
        if (run.hyphenAfter(start, end)) min = Math.max(min, chunk - chunkHang + run.hyphenWidth());
        seam.placedText(t.codePointBefore(end), run.ws());
    }

    /**
     * {@code overflow-wrap: anywhere}（{@code word-break: break-word}）: 書記素クラスタの境目ごとに割れるので、min-content への寄与は最も
     * 幅の広いクラスタ（最初のクラスタは前の塊に続く。CSS Text 3 §5.5。BX-308 ②）。
     */
    private void anywhere(int start, int end, float w, float hang, boolean breakable) {
        int[] b = Graphemes.boundaries(run.box().text, start, end);
        float firstW = run.advance(start, b[0]);
        put(w, firstW, 0, breakable);
        for (int i = 1; i < b.length; i++) {
            closeChunk();
            chunk += run.advance(b[i - 1], b[i]);
        }
        chunkHang = Math.min(hang, chunk);
        lineHang = hang;
    }

    @Override
    public void tab(int at, boolean first) {
        float tabW = InlineFlow.tabWidth(run, container, s), gap = any ? pending : 0;
        boolean hangs = run.ws().wraps() && !run.ws().breaksSpaces(); // pre-wrap のタブは行末にぶら下がる
        line = InlineFlow.tabStop(line + gap, tabW, run.spaceW());
        boolean breakable = any && !hangs && (gap > 0 ? pendingWraps : run.ws().wraps() && run.style().facts.overflowWrapAnywhere
                || seam.breaksBefore('\t', run.wb(), run.style().facts.lineBreak));
        if (breakable) {
            closeChunk();
            gap = 0;
        }
        float to = InlineFlow.tabStop(chunk + gap, tabW, run.spaceW()); // 割れない塊は行の頭から始まる
        chunkHang = hangs ? chunkHang + to - chunk : 0;
        chunk = to;
        head = 0;
        pending = 0;
        pendingWraps = false;
        any = true;
        lineHang = 0;
        seam.placedTab(run.ws());
    }

    @Override
    public void forcedBreak(int at) {
        breakLine(at == run.box().text.length() - 1 ? closes : 0);
    }

    /** 改行で行を終える（直後に閉じる {@code n} 個の箱の終了端は同じ行に入る。行を組む側と同じ）。 */
    private void breakLine(int n) {
        closing = n;
        pending = 0;
        if (n == 0) endLine();
    }

    private void endLine() {
        head = 0;
        closeChunk();
        max = Math.max(max, line - lineHang + floats);
        floats = 0;
        line = 0;
        lineHang = 0;
        pending = 0;
        pendingWraps = false;
        any = false;
        seam.reset();
    }

    private MinMaxSizes result() {
        head = 0;
        closeChunk();
        max = Math.max(max, line - lineHang + floats);
        return new MinMaxSizes(LayoutUnit.snap(min), LayoutUnit.snap(Math.max(min, max)));
    }
}
