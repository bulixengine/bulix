package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.value.BoxKind;
import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l3_layout.fragment.InlineSpans.Open;
import io.github.bulixengine.core.l3_layout.fragment.InlineSpans.SpanAt;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l1_base.kernel.LayoutUnit;
import io.github.bulixengine.core.l1_base.text.Graphemes;
import io.github.bulixengine.core.l1_base.text.model.FontFace;
import io.github.bulixengine.core.l1_base.text.model.LineBreak;
import io.github.bulixengine.core.l1_base.text.model.WhiteSpace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 行を組む（Engine v3 BX-170・BX-181）。1 回の整形の間だけの可変の作業域で、結果は不変の {@link LineFragment} の列。
 * 行の高さはベースラインより上の最大 ＋ 下の最大（文字片も原子もベースラインへ揃える）。
 *
 * <p>文字は {@link TextRun} が割った単位で受け取り、折り返しの機会（{@link InlineFlow} の規則）で貪欲に折り返す。
 * float を避けた行の左端と幅は {@link LineFloats} が決める。行を閉じるときに {@link LineAlign} で揃える（両端揃えは片を割ってずらす）。</p>
 */
final class InlineLineBuilder implements TextRun.Sink {
    private static final float EPS = InlineFlow.EPS;

    private final float availW, shrink, indent;
    /** 原子の % の高さの基準（容器の確定した内容の高さ。不定なら NaN。CSS 2 §10.5）。 */
    private final float pctH;
    private final LineAlign align;
    private final LayoutSession s;
    /** 行の中の float と、float を避けた今の行の左端・幅。 */
    private final LineFloats floats;
    /** 前回の行の原子を引く表（前回の断片に行が無ければ null）。 */
    private final InlineSpans.PriorAtoms priorAtoms;
    /** 同じ箱の並びを前にも組んだか（文字の測定を覚える。{@link #keep}）。 */
    private final boolean again;
    private final List<LineFragment> lines = new ArrayList<>();
    /** 流れの外の箱の静的位置（{@link LineOof}。BX-344）。 */
    private final LineOof oof = new LineOof();
    /** 今の行の原子（最初の原子まで null）。 */
    private LineAtoms atoms;
    /** 今の行の文字片（BX-308 ② で分けた作業域）と、行の高さ・項目の縦の揃え。 */
    private final LinePieces pc;
    private final LineExtent ext;
    /** 行の最後に置いたのが文字の片か（ハイフンを描く条件。BX-308 ②）。 */
    private boolean textLast;
    private final Style container;
    // 開いているインライン要素の箱（外側が先）と、今の行に出したその分（行を閉じるときに縦の位置を決めて Span にする）
    private final List<Open> open = new ArrayList<>();
    private final List<SpanAt> spanAt = new ArrayList<>();
    private final InlineRelative relative = new InlineRelative();
    /**
     * 今の項目の直後に閉じるインライン要素の終了端の幅（右の padding・border・margin）と、後ろの項目へ割れずに続く分
     * （BX-345。後ろに項目の無い段落は null）。どちらも最後の語と一緒に行に入る。続く分は語の中で割る位置（overflow-wrap）には数えない。
     */
    private float trail;
    private LineContinuation ahead;
    /**
     * 最後に置いた語の末の、行末にぶら下がる空白の幅と、その語を置き終えた x（CSS Text 3 §4.1.3 の段階 II。BX-345）。行の終わりが
     * その x のままなら、揃えと両端揃えの幅に数えない（折り返した行と畳む空白では無条件、保つ空白の強制の改行の前では入らない分だけ）。
     */
    private float tailHang, tailHangX = Float.NaN;
    private boolean tailCollapses;
    /** 箱の開始端の前へ出した畳まれる空白の幅（行末なら行の幅に数えない）と、次の片の前に空白があった印（両端揃えの機会）。 */
    private float trailingSpace, gapCarryAt;
    private boolean gapCarry;
    // 今の行の位置と、折り返しの判定に要る直前の内容
    private float x, pending, cursor;
    private boolean hasContent, pendingWraps;
    /** 待っている畳まれる空白と、並べ替えの列に最後に足した物の終わりの、段落の位置（{@link InlineBidi}）。今の文字の項目。 */
    private int pendingAt, laidTo, textItem;
    /** 改行の直後に閉じる箱のうち、まだ閉じていない数（0 になったら行を終える。{@link #breakLine}）。 */
    private int closing;
    /** 前の内容との境目の機会（{@link LineBoundary}。測る側と同じ規則）。 */
    private final LineBoundary seam;
    /** 走査中の節の書式（1 行目なら {@code ::first-line} を掛けたスタイルで測る）。 */
    private TextRun.Metrics run;
    /** {@code ::first-line} のスタイル（無い・1 行目を閉じたら null）。 */
    private Style firstLine;
    /** IFC の項目の列と、組む区間（インラインの中のブロックで割った内容のどこか。{@link InlineItems}。0 が最初）。 */
    private final InlineItems items;
    private final int segment;
    /** 段落の双方向の段と、今の行の項目の記録（並べ替えの要らない内容は両方 null。BX-308 ①）。 */
    private final InlineBidi bidi;
    private final BidiLine bline;

    /**
     * @param around 避ける float・足す float の入力
     * @param shrink 折り返しの判定に使う幅から引く量（{@code text-wrap: balance} が行を揃えるために狭める。行の幅と揃えは元のまま）
     * @param items IFC の項目の列（{@link InlineItemsBuilder}）
     * @param segment 組む区間（インラインの中のブロックの前後。0 が最初）
     * @param indents 最初の行を字下げするか（容器の最初の行）
     * @param marker 容器の外側のマーカーの断片（容器の最初の行が高さに収める。無ければ null）
     * @param bidi 段落の双方向の段（{@link InlineBidi#of}。並べ替えの要らない内容は null）
     */
    InlineLineBuilder(Style container, Style firstLine, float availW, LayoutFragment prior, boolean again, Floats.Around around, float shrink,
                      float pctH, InlineItems items, int segment, boolean indents, LayoutFragment marker, InlineBidi bidi, LayoutSession s) {
        this.items = items;
        this.seam = new LineBoundary(items);
        this.segment = segment;
        this.bidi = bidi;
        this.bline = bidi == null ? null : new BidiLine(bidi.base);
        this.firstLine = firstLine;
        this.shrink = shrink;
        this.pctH = pctH;
        this.availW = availW;
        this.s = s;
        this.priorAtoms = prior == null || prior.lines == null ? null : new InlineSpans.PriorAtoms(prior.lines);
        this.again = again;
        this.container = container;
        this.pc = new LinePieces(container.facts.overflowMark != null);
        this.ext = new LineExtent(container, firstLine, s);
        if (indents) ext.first(marker);
        this.floats = new LineFloats(around, container, availW, ext.strut(), pctH, s);
        this.align = LineAlign.of(container);
        this.indent = indents ? InlineFlow.textIndent(container, availW, s) : 0; // % は内容ボックスの幅が基準
        this.x = indent;
        if (bline != null) bline.fixed(x, null); // 字下げは段落の始め（右から左の段落なら右）
        floats.line(0);
    }

    /**
     * 組む区間の項目を順に置く。区間の頭で開いているインライン要素は開始端の無い続きとして開き（外側から）、区間の終わり（次のブロック）で
     * 開いている要素は終了端の無い分として閉じる（内側から。行の折り返しで割れた箱と同じ）。
     */
    void run() {
        int from = items.segmentStart(segment), to = items.segmentEnd(segment);
        if (segment > 0) {
            for (int o : items.openIn(segment)) openBox(o, true);
        }
        for (int i = from; i < to; i++) item(i);
        if (to < items.size) {
            for (int k = open.size() - 1; k >= 0; k--) cut(open.get(k));
        }
    }

    private void item(int i) {
        BoxNode n = items.box(i);
        switch (items.kind(i)) {
            case InlineItems.TEXT -> {
                trail = closingEdges(i);
                int end = items.segmentEnd(segment);
                if (ahead == null && i + 1 < end) ahead = new LineContinuation(items, container, availW, bidi, floats, s);
                if (ahead != null) ahead.after(i, end);
                text(i);
            }
            case InlineItems.OPEN -> openBox(i, false);
            case InlineItems.CLOSE -> {
                closeBox(owner());
                if (closing > 0 && --closing == 0) newLine(false);
            }
            case InlineItems.ATOM -> {
                trail = closingEdges(i);
                atom(i, items.whiteSpace(i));
            }
            case InlineItems.BREAK -> breakLine(i, 0);
            case InlineItems.WBR -> {
                if (items.whiteSpace(i).wraps()) seam.placedSpace(true);
            }
            case InlineItems.FLOAT -> // 行の頭（前に中身も箱の端も無い。字下げは数えない）か、置いた中身の後ろ
                    floats.add(n, cursor, !hasContent && x == (lines.isEmpty() ? indent : 0), x - trailingSpace + closingEdges(i), owner());
            case InlineItems.OOF -> { // 今の行の今の位置（持ち主の子は外側で開いている箱）
                Open in = owner();
                float dx = in == null ? 0 : LineAlign.rtl(container) ? -in.relX : in.relX;
                oof.add(n, x, dx, in == null ? 0 : in.relY, OofPath.inOpen(n, open), hasContent);
            }
            default -> { } // 行を割る箱は区間の境目（箱自体は持ち主の流れが置く。CSS 2.1 §9.2.1.1）
        }
    }

    /** 項目 {@code i} の直後に続けて閉じる箱の終了端（右の padding・border・margin）の幅の和（最後の語と一緒に行に入る）。 */
    private float closingEdges(int i) {
        float w = 0;
        for (int c = items.closingAfter(i), k = open.size() - 1; c > 0 && k >= 0; c--, k--) {
            BoxGeometry g = open.get(k).g;
            w += g.pR + g.bR + g.mR;
        }
        return w;
    }

    /** 区間の終わり（次のブロック）で開いている箱を、終了端の無い分として閉じる。 */
    private void cut(Open ob) {
        if (!ob.hasContent) ext.strut(ob);
        open.remove(open.size() - 1);
        spanAt.add(new SpanAt(ob, ob.start, Math.max(ob.start, x), ob.startEdge, false));
    }

    /**
     * インライン要素の箱を開く（旧 {@code LineBuilder.openBox} の移植）。前に畳まれる空白が待っていれば箱の開始端より前へ出す
     * （空白は箱の外の文字に属する）。開始端（左の margin・border・padding）の分だけ進める。
     */
    private void openBox(int item, boolean continuation) {
        BoxNode n = items.box(item);
        BoxGeometry g = new BoxGeometry(n.style, availW, s);
        FontFace face = s.face(n.style);
        float a = face.ascent(n.style.facts.fontStyle), d = face.descent(n.style.facts.fontStyle);
        boolean central = Baselines.central(n.style, s.writingMode());
        if (central) a = d = (a + d) / 2; // 中央のベースラインは em の箱の真ん中
        float lh = InlineFlow.lineHeight(n.style, face), strut = Baselines.alignBaseline(face, n.style.facts.fontStyle, lh, central);
        ext.align(n.style, lh, strut, owner());
        Open ob = new Open(n, item, owner(), open.size(), g, s.writingMode(), ext.align, ext.raise, a, d, lh, strut,
                OutOfFlow.relativeOffset(n.style, availW, pctH, s)); // % の基準は包含ブロック（行の持ち主の内容ボックス）
        ext.rootOf(ob);
        carryGap();
        boolean tail = x == tailHangX;
        ob.marginStart = x;
        if (continuation) { // 区間の頭の続き: 開始端（左の margin・border・padding）は前の区間にある
            ob.startEdge = false;
            ob.start = x;
        } else {
            x += g.mL;
            ob.start = x;
            x += g.bL + g.pL;
        }
        if (tail) tailHangX = x; // 前のぶら下がる空白は、箱の頭の空白と 1 続き（closeBox と同じ）
        open.add(ob);
        if (bline != null) bline.mark(ob, bidi.at(bidi.offset(item)));
    }

    /**
     * 待っている畳まれる空白を、開く・閉じる箱の端の前へ出す（空白は、それを書いた箱に属する。行末なら {@link #newLine} が除く）。
     */
    private void carryGap() {
        if (!hasContent || pending <= 0) return;
        if (bline != null) {
            layGap(pending, true);
        }
        gapCarryAt = x;
        x += pending;
        trailingSpace = pending;
        seam.placedSpace(pendingWraps);
        gapCarry = true;
        clearPending();
    }

    /** 今いちばん内側で開いている箱（無ければ null）。 */
    private Open owner() {
        return open.isEmpty() ? null : open.get(open.size() - 1);
    }

    /** 箱を閉じる: 終了端（右の padding・border）までをこの行の分として出し、右の margin だけ進める。 */
    private void closeBox(Open ob) {
        if (!ob.hasContent) ext.strut(ob);
        carryGap(); // 箱の末の空白は箱の中（終了端の前）にある（BX-345 ⑲。以前は端の後ろへ出て、下線・背景が空白を覆わなかった）
        open.remove(open.size() - 1);
        boolean tail = x == tailHangX;
        x += ob.g.pR + ob.g.bR;
        spanAt.add(new SpanAt(ob, ob.start, x, ob.startEdge, true));
        x += ob.g.mR;
        if (tail) tailHangX = x; // 後ろに箱の終わりの端だけがある空白もぶら下がる（端の幅は行の幅に数える。BX-345 ㉓）
        markContent();
    }

    /** 並べ替えの列に、段落の位置 {@code at} から始まる項目の前の、分離の境目と畳まれた空白（幅 {@code gap}）を足す。 */
    private void lead(int at, float gap) {
        if (gap > 0) layGap(gap, false);
        bline.cut(bidi.cut(laidTo, at));
    }

    private void layGap(float gap, boolean carried) {
        bline.cut(bidi.cut(laidTo, pendingAt));
        bline.gap(gap, bidi.at(pendingAt), owner(), carried);
        laidTo = pendingAt + 1;
    }

    /** 開いている箱に中身が置かれた（折り返すとき、中身の無い箱は開始端ごと次の行へ移す）。 */
    private void markContent() {
        for (int i = 0, n = open.size(); i < n; i++) {
            Open ob = open.get(i);
            if (!ob.hasContent) ext.strut(ob);
            ob.hasContent = true;
        }
    }

    private void text(int item) {
        BoxNode box = items.box(item);
        if (box.text.isEmpty()) return;
        textItem = item;
        seam.enterText(item);
        run = TextRun.Metrics.of(box, firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style, bidi,
                bidi == null ? -1 : bidi.offset(item), s);
        ext.align(null, 0, 0, owner());
        TextRun.scan(run, this);
        run = null;
    }

    /** 今の項目（ベースラインより上 {@code a}・下 {@code d}）を行に置き、行の高さを広げる。 */
    private void grow(float a, float d) {
        ext.grow(a, d);
        hasContent = true;
        floats.grow(cursor, ext.height());
    }

    /**
     * 今の項目を置いた右端 {@code to} が行に入るか（{@code last} なら後ろの項目へ割れずに続く分も）。行の高さ {@code h} で掛かる float が増えて
     * 帯が狭まるなら、狭めた帯で決める（入らずに次の行へ送っても、行は狭めた帯のまま。Chrome と同じ）。
     */
    private boolean fitsLine(float to, float h, boolean last) {
        if (!within(to, last)) return false;
        float before = floats.width;
        floats.grow(cursor, h);
        return floats.width == before || within(to, last);
    }

    private boolean within(float to, boolean last) {
        return last ? ends(to, limit()) : to <= limit();
    }

    /** 項目の最後の語の右端 {@code to} に、後ろの項目へ割れずに続く分を足しても {@code limit} に収まるか。 */
    private boolean ends(float to, float limit) {
        return ahead == null ? to <= limit : ahead.fits(to, limit, firstLine);
    }

    // ---- TextRun.Sink ----

    @Override
    public TextRun.Metrics metrics(TextRun.Metrics scanned) {
        return run;
    }

    /** 1 行目を閉じた: 以後の語は節の本来のスタイルで測る（走査中の語は呼ぶ側が測り直す）。 */
    private void leaveFirstLine() {
        if (firstLine == null) return;
        firstLine = null;
        if (ahead != null) ahead.restyle();
        if (run != null && run.style() != run.box().style) run = TextRun.Metrics.of(run.box(), run.box().style, bidi, run.para(), s);
    }

    @Override
    public boolean triesWhole() {
        return true;
    }

    /** 同じ箱を 2 度目に組むときだけ覚える（{@link TextWords}）。 */
    @Override
    public TextWords keep(TextRun.Metrics r, int from, int to, float whole) {
        return !again ? null : s.cache().keepWords(r.box(), r.measure(from, to, whole, s));
    }

    @Override
    public boolean fits(float w) {
        String t = run.box().text;
        float closing = t.charAt(t.length() - 1) == ' ' ? 0 : trail;
        return fitsLine(x + (hasContent ? pending : 0) + w + closing, ext.with(run.ascent(), run.descent()), true);
    }

    @Override
    public void space(float w, boolean wraps, int at) {
        if (gapCarry) { // 箱の端の前へ出した空白に続く畳まれる空白は、要素の境目をまたいで 1 つに畳まれ、機会だけが残る（CSS Text 3 §4.1.1）
            if (wraps) seam.placedSpace(true);
            return;
        }
        if (pending <= 0) pendingAt = run.para() + at; // 続く空白は最初の 1 つに畳まれる
        pending = Math.max(pending, w);
        pendingWraps |= wraps;
    }

    @Override
    public void word(int start, int end, float w, float hang, boolean first) {
        String t = run.box().text;
        boolean breakable = first ? boundary(t.codePointAt(start)) : run.ws().wraps();
        float gap = hasContent ? pending : 0;
        // 項目の最後の語（折り返さない項目なら末の空白の前の語も）には、閉じる箱の終了端と続く分が一緒に行に入る
        boolean last = end == t.length() || !run.ws().wraps() && end == t.length() - 1 && t.charAt(end) == ' ';
        float closing = last ? trail : 0;
        float hy = run.hyphenAfter(start, end) ? run.hyphenWidth() : 0; // ハイフンで割るなら行の末にハイフンも入る（BX-308 ②）
        // ぶら下がる空白だけの語（U+3000 ほか）は行末にぶら下がるので、前で折り返さない。前の語のぶら下がる空白と間の畳む空白に続くなら
        // 一緒にぶら下がる（CSS Text 3 §4.1.3。BX-345 ⑬。以前は前の空白の幅を数えて、空白だけの語を次の行へ送った）
        boolean allHang = hang > 0 && w - hang <= EPS;
        float carried = hasContent && allHang && x == tailHangX ? tailHang + gap : 0;
        float to = x + gap + w - hang + closing + hy;
        // ぶら下がらないタブ（break-spaces・折り返さない箱）が続くなら、手前は（line-break: anywhere でなければ）機会でない: 語と一緒に行に入る（BX-345 ⑲）
        if (!last && t.charAt(end) == '\t' && !hangingTabs() && run.style().facts.lineBreak != LineBreak.ANYWHERE) to = floats.tabs(run, end, to, container);
        if (breakable && hasContent && !allHang && !fitsLine(to, ext.with(run.ascent(), run.descent()), last)) {
            boolean onFirst = firstLine != null;
            newLine(true);
            gap = 0;
            if (onFirst) { // 1 行目の書式で測った語を、2 行目の書式で測り直す
                w = run.advance(start, end);
                hang = TextRun.hangOf(run, start, end, w);
            }
        }
        if (!hasContent) dropBelowFloats(x + w - hang + closing + hy, last, run.ascent(), run.descent());
        // 語の中で割るのは本来の行の幅に入らないときだけ（text-wrap: balance が判定の幅を狭めた分では割らない）
        if (!allHang && run.style().facts.overflowWrapBreaks && run.ws().wraps() && x + gap + w - hang + closing + hy > floats.width + EPS) {
            int rest = breakWithin(start, end, closing + hy);
            if (rest != start) {
                start = rest;
                w = run.advance(start, end);
                gap = 0;
            }
        }
        place(start, end, w, gap);
        tailHang = hang + carried; // ぶら下がる空白だけの語は前で行を閉じないので、carried は同じ行の分
        tailHangX = x;
        tailCollapses = run.ws().collapses();
    }

    /** 折り返しの判定に使う行の右の端（誤差込み）。 */
    private float limit() {
        return floats.width - shrink + EPS;
    }

    /**
     * 空の行の最初の中身（右端 {@code need}、ベースラインより上 {@code a}・下 {@code d}。{@code last} なら続く分も）が float の横に入らなければ、
     * 入るか float が無くなるまで、次に float が終わる所へ行を下げる（CSS 2.2 §9.5.1）。容器が折り返しを許さない行は下げずにはみ出す（Chrome と
     * 同じ。WPT css-text pre-float-001）。
     */
    private void dropBelowFloats(float need, boolean last, float a, float d) {
        if (!container.facts.whiteSpace.wraps()) return;
        for (float h = ext.with(a, d); floats.narrow(cursor, h); ) {
            float limit = floats.widthAt(cursor, h) + EPS;
            float next = floats.below(cursor);
            if ((last ? ends(need, limit) : need <= limit) || next == Float.POSITIVE_INFINITY) return;
            if (floats.here) oof.settle(LayoutUnit.snap(floats.left + align.offset(false, floats.width, x)), x, cursor, availW, LineAlign.rtl(container));
            cursor = next;
            floats.line(cursor);
        }
    }

    /** 語 {@code [start, end)}（幅 {@code w}、前の空白 {@code gap}）を行に置く。 */
    private void place(int start, int end, float w, float gap) {
        float gapAt = gapStart(gap), gapW = gapCarry ? trailingSpace : gap;
        x += gap;
        clearPending();
        if (bline == null) {
            addPiece(run.box(), start, end, w, gapAt, gapW, (byte) 0, 0);
            x += w;
        } else {
            levelRuns(start, end, w, gapAt, gap);
        }
        grow(run.ascent(), run.descent());
        seam.placedText(run.box().text.codePointBefore(end), run.ws());
    }

    /** 次に置く物の前の畳んだ空白（幅 {@code gap}）の始まり（無ければ NaN）。 */
    private float gapStart(float gap) {
        return gapCarry ? gapCarryAt : gap > 0 ? x : Float.NaN;
    }

    /**
     * {@code overflow-wrap: anywhere | break-word}（CSS Text 3 §5.5。BX-308 ②）: 他に割れる所の無い語 {@code [start, end)} が行に入らない。
     * 書記素クラスタの境目（{@link Graphemes}）で、行に入るだけの頭を置いて行を閉じる（空の行なら少なくとも 1 つ。前に内容があって何も
     * 入らなければ、その内容の後ろで割る）ことを、残りが入るまで繰り返す。残り（行に入るか、1 つの書記素クラスタ）の始まりを返す。
     * {@code tail} は残りと一緒に行に入る幅（閉じる箱の終了端・ハイフン）。入るかは本来の行の幅で測る（{@code text-wrap: balance} の狭めは使わない）。
     * 境目は語で 1 度だけ求め、測るのは行に入る長さの 2 倍まで（BX-369。以前は行ごとに残りの全体を測り、語の長さの二乗で増えた）。
     */
    private int breakWithin(int start, int end, float tail) {
        String t = run.box().text;
        int core = TextRun.hangStart(run, start, end); // ぶら下がる空白は最後の字と一緒に残り、手前で割らない（BX-345 ⑲）
        int[] b = Graphemes.boundaries(t, start, core);
        for (int from = 0, probe = 15; start < core; ) {
            float gap = hasContent ? pending : 0;
            int lo = TextRun.fitting(run, start, b, from, probe, floats.width + EPS - x - gap, tail);
            if (lo == b.length - 1) return start;
            if (lo < from) {
                if (hasContent) { // 前の内容との間で割る（機会の無い並びも任意の点で割れる）
                    newLine(true);
                    continue;
                }
                lo = from; // 空の行: 少なくとも 1 つ（入らなくても置く）
            }
            int cut = b[lo];
            if (cut >= core) return start;
            place(start, cut, run.advance(start, cut), gap);
            newLine(true);
            start = cut;
            probe = lo - from + 1;
            from = lo + 1;
        }
        return start;
    }

    /** 今の節のタブが行末にぶら下がるか（{@code pre-wrap}）。 */
    private boolean hangingTabs() {
        return run.ws().wraps() && !run.ws().breaksSpaces();
    }

    @Override
    public void tab(int at, boolean first) {
        // ぶら下がらないタブ（break-spaces と、折り返しを許さない pre）は、前が機会（保った空白・タブの後ろ、折り返せる空白）で入らなければ
        // 次の行へ（CSS Text 3 §3。BX-345 ⑬⑲。以前はタブの前で割らず、続くタブが全て 1 行目からはみ出した）
        // overflow-wrap の break-spaces は、機会が無くても入らないタブの前で割る
        boolean hangs = hangingTabs();
        boolean breakable = !hangs && (boundary('\t') || hasContent && run.ws().wraps() && run.style().facts.overflowWrapBreaks);
        if (breakable && floats.tabs(run, at, x + pending, container) > limit()) newLine(true);
        float gap = hasContent ? pending : 0, from = x + gap, carried = x == tailHangX ? tailHang + gap : 0;
        clearPending();
        x = floats.tabStop(from, InlineFlow.tabWidth(run, container, s), run.spaceW());
        if (hangs) { // pre-wrap の行末のタブは空白と同じくぶら下がる（CSS Text 3 §4.1.3。BX-345 ⑲）
            tailHang = carried + x - from;
            tailHangX = x;
            tailCollapses = false;
        }
        from -= gap;
        if (bline != null) bline.fixed(x - from, owner());
        pc.endsAt(run.box(), at + 1); // タブだけの行も、文書のどこの行かを答える
        textLast = false;
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        grow(run.ascent(), run.descent());
        seam.placedTab(run.ws());
    }

    @Override
    public void forcedBreak(int at) {
        breakLine(textItem, at);
    }

    /**
     * 項目 {@code item} の改行（{@code <br>} か、改行を保った文字の {@code at} 番目）で行を終える。直後に閉じる箱があれば、その終了端まで同じ行に
     * 入れてから終える（BX-345 ⑲。以前は次の行の頭で閉じ、{@code <span>…<br></span>} の右の padding が次の行に出た）。
     */
    private void breakLine(int item, int at) {
        pc.endsAt(items.box(item), at);
        closing = items.closingAfterBreak(item, at);
        clearPending();
        if (bline != null) bline.end(owner());
        if (closing == 0) newLine(false);
    }

    /** 前の内容との境目が折り返しの機会か（間の畳まれた空白・保った空白・語の続きでないこと）。 */
    private boolean boundary(int c) {
        if (!hasContent) return false;
        if (pending > 0) return pendingWraps;
        return seam.breaksBefore(c, run.wb(), run.style().facts.lineBreak);
    }

    private void clearPending() {
        pending = 0;
        pendingWraps = false;
    }

    /**
     * 語 {@code [start, end)}（幅 {@code w}）を段の続く範囲ごとの片に割って足す（段の変わる所で割る。最後の範囲は幅の残り。書式文字は
     * 前後の範囲に含める）。{@code gap} は語の前の畳まれた空白の幅（最初の範囲の前）。
     */
    private void levelRuns(int start, int end, float w, float gapAt, float gap) {
        BoxNode box = run.box();
        float used = 0;
        for (int a = start; a < end; ) {
            int b = bidi.runEnd(box.text, run.para(), a, end);
            byte lv = bidi.runLevel(box.text, run.para(), a, b);
            float wi = b == end ? w - used : run.advance(a, b);
            addPiece(box, a, b, wi, gapAt, 0, lv, gap); // 空白の幅は並べ替えが書く（BidiLine#compose）
            x += wi;
            used += wi;
            gapAt = Float.NaN;
            gap = 0;
            a = b;
        }
    }

    /**
     * 文字片を足す。同じ節の直前の片に同じ段の空白だけを挟んで続くなら 1 つにまとめる（タブはまとめない）。前の畳まれた空白は {@code gapAt} から
     * 幅 {@code gapW}。{@code gap} は並べ替えの項目にする幅（まとめた片はその幅を含む）。
     */
    private void addPiece(BoxNode box, int start, int end, float w, float gapAt, float gapW, byte lv, float gap) {
        textLast = true;
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        int k = pc.joinable(box, start);
        if (k >= 0 && run.wordSpacing() == 0 && (bidi == null || bidi.uniform(run.para(), pc.start[k], end, lv))) {
            pc.join(k, end, x + w);
            laidTo = run.para() + end;
            return;
        }
        int added = pc.add(box, start, end, x, w, gapAt, gapW, ext.align, ext.raise, ext.tree(), run);
        relative.text(box, owner());
        if (bline != null) {
            lead(run.para() + start, gap);
            bline.piece(added, lv, owner());
            laidTo = run.para() + end;
        }
    }

    /**
     * インライン水準の原子（{@code inline-block} など）を 1 つの塊として置く。幅は指定の幅か、縮小して合わせた幅
     * （{@code min(max(min-content, 使える幅), max-content)}）。ベースライン（無ければ下の余白の端）を行のベースラインへ揃える。
     * 前後は表意文字と同じく折り返しの機会（親の {@code white-space} が許すとき）。
     */
    private void atom(int item, WhiteSpace ws) {
        BoxNode n = items.box(item);
        Style cs = n.style;
        BoxGeometry g = new BoxGeometry(cs, availW, s);
        float avail = availW - g.mL - g.mR;
        // 幅が auto の 3D の場面と比だけの SVG は使える幅いっぱい（幅は置換要素の整形が決める: 指定の高さ・min/max-height を比で幅へ移す分も
        // 含めて。BX-323B ②）、それ以外は縮小して合わせる
        float w = ReplacedFlow.fillsWidth(n) && Float.isNaN(g.specifiedWidth(n, availW, avail, MinMaxContext.of(pctH), s))
                ? Float.NaN
                : BoxSizing.fitContentWidth(n, g, availW, avail, MinMaxContext.of(pctH), s);
        ConstraintSpace space = s.childSpace(n, availW, w, Float.NaN, pctH, ConstraintSpace.FORMATTING_ROOT);
        LayoutFragment f = s.cache().layout(n, space, priorAtoms == null ? null : priorAtoms.of(n), s);
        float outerW = g.mL + f.width + g.mR;
        // inline-block は最後の行・inline-flex は最初の行のベースライン。無い原子（スクロールコンテナの inline-block・直交する原子・種類が
        // 行と違う原子を含む）は余白の箱の下の端、中央のベースラインの行（BX-307B）なら真ん中で合成する（CSS Inline 3 §4.1.3・Baselines）。
        // 切り抜くだけの箱（overflow: clip・contain: paint）はベースラインを持ち続ける（CSS Overflow 3 §3・CSS Contain 2 §3.3）
        boolean central = Baselines.central(ext.parent(owner()), s.writingMode());
        float b = n.kind == BoxKind.INLINE_BLOCK && cs.facts.scrollContainer ? Float.NaN
                : Baselines.of(f, n.kind == BoxKind.INLINE_FLEX || n.kind == BoxKind.INLINE_GRID, central);
        float outerH = g.mT + f.height + g.mB;
        float a = Float.isNaN(b) ? Baselines.synthesize(0, outerH, central) : g.mT + b;
        ext.align(cs, outerH, a, owner());
        float gap = hasContent ? pending : 0;
        boolean breakable = hasContent && (pending > 0 ? pendingWraps : seam.afterWrapSpace || ws.wraps());
        if (breakable && !fitsLine(x + gap + outerW + trail, ext.with(a, outerH - a), false)) { // 閉じる箱の終了端も同じ行に入る（文字の fits と同じ）
            newLine(true);
            gap = 0;
        }
        if (!hasContent) dropBelowFloats(x + outerW, false, a, outerH - a);
        if (bline != null) lead(bidi.offset(item), gap);
        float gapAt = gapStart(gap), gapW = gapCarry ? trailingSpace : gap;
        x += gap;
        clearPending();
        trailingSpace = 0;
        gapCarry = false;
        textLast = false;
        markContent();
        if (atoms == null) atoms = new LineAtoms();
        if (f.pending != null && f.pending.length > 0) atoms.holdsOof(oof.size(), owner());
        float[] rel = InlineRelative.atom(owner(), f, s);
        boolean onBase = ext.align == VerticalAlign.BASELINE;
        atoms.add(f, new float[]{x + g.mL, onBase ? a + ext.raise : a, g.mT, ext.align, outerH, ext.tree(), onBase ? 0 : ext.raise,
                rel == null ? 0 : rel[0], rel == null ? 0 : rel[1], x, outerW, gapAt, gapW});
        if (bline != null) {
            bline.atom(atoms.frag.size() - 1, outerW, g.mL, bidi.at(bidi.offset(item)), owner());
            laidTo = bidi.offset(item) + 1;
        }
        grow(a, outerH - a);
        x += outerW;
        seam.placedAtom(item);
    }

    /** 行を閉じる。{@code soft} は折り返した行（揃えは {@code text-align}）、そうでなければ最終行の扱い（{@code text-align-last}）。 */
    private void newLine(boolean soft) {
        if (soft) hyphenate();
        // 開いている箱はこの行の分を閉じて次の行へ続ける。折り返しなら、まだ中身を置いていない箱は開始端ごと次の行へ移す
        int openCount = open.size(), carried = openCount;
        if (soft) {
            while (carried > 0 && open.get(carried - 1).startEdge && !open.get(carried - 1).hasContent) carried--;
        }
        float end = (carried < openCount ? open.get(carried).marginStart : x) - trailingSpace;
        boolean tail = Math.abs(x - trailingSpace - tailHangX) <= EPS; // 空の箱を次の行へ移しても、前の空白が行末
        if (trailingSpace > 0) { // 行末の畳まれる空白は、後ろに箱の端だけがあっても除く（CSS Text 3 §4.1.3。BX-345 ⑲）: 端を空白の分だけ前へ
            float after = gapCarryAt + trailingSpace;
            for (int i = 0; i < spanAt.size(); i++) spanAt.set(i, spanAt.get(i).back(after, trailingSpace));
            for (int i = 0; i < carried; i++) if (open.get(i).start >= after) open.get(i).start -= trailingSpace;
        }
        for (int i = 0; i < openCount; i++) {
            Open ob = open.get(i);
            if (i < carried) {
                if (!ob.hasContent) ext.strut(ob);
                spanAt.add(new SpanAt(ob, ob.start, Math.max(ob.start, end), ob.startEdge, false));
                ob.startEdge = false;
            } else {
                ob.reopen = true;
            }
            ob.hasContent = false;
        }
        int[] order = null;
        boolean[] rtl = null, atomRtl = null;
        List<float[]> at = atoms == null ? List.of() : atoms.at;
        if (bline != null) { // 双方向の並べ替え: 片・原子・箱の分を視覚の順に置き直す（BX-308 ①）
            if (trailingSpace > 0) bline.dropTrailingCarry();
            bline.settleTail(pc, this::metricsOf);
            if (bline.reorders()) {
                end = bline.compose(pc, at, spanAt);
                order = bline.pieceOrder;
                rtl = bline.pieceRtl;
                atomRtl = bline.atomRtl;
            }
            bline.clear();
        }
        float lineH = LayoutUnit.snap(ext.height()), asc = ext.baseline();
        AlignedSubtrees trees = ext.trees;
        LinePiece[] pieces = pc.build(order, lineH, asc, trees);
        boolean[] mask = pc.marksIn(order, rtl); // 右から左の片の印（無い行は null。片は向きの欄を持たない）
        float lineBase = LayoutUnit.snap(asc);
        int k = pc.size();
        float hangs = tail ? Math.min(tailHang, end) : 0;
        float lineW = floats.width;
        float width = soft || tailCollapses ? end - hangs : Math.max(end - hangs, Math.min(end, lineW)), off = floats.left;
        // 両端揃えでずらす x（原子の左端・箱の左右の端。右端は、その位置より前で始まる機会の分だけずれる）
        int na = at.size(), ns = spanAt.size();
        float[] atomX = new float[na + 2 * ns];
        boolean[] rightEdge = new boolean[atomX.length];
        for (int i = 0; i < na; i++) atomX[i] = at.get(i)[0];
        for (int i = 0; i < ns; i++) {
            atomX[na + 2 * i] = spanAt.get(i).left();
            atomX[na + 2 * i + 1] = spanAt.get(i).right();
            rightEdge[na + 2 * i + 1] = true;
        }
        float content = width; // 揃えで広げる前の、ぶら下がる分を除いた幅
        LineAlign.Justified justified = align.justifies(soft) && k > 0
                ? align.justify(pieces, mask, pc.gaps(order), lineW - width, atomX, rightEdge, s) : null;
        if (justified != null) {
            pieces = justified.pieces();
            mask = justified.rtl();
            width = Math.max(width, lineW);
        } else {
            off += align.offset(soft, lineW, width);
        }
        // 右から左の段落の行末の空白は行の左の端にある（BidiLine#settleTail）: 揃えは空白を除いた幅で決め、空白は左の外へぶら下げる
        // （CSS Text 3 §4.1.3。BX-345 ⑬。以前は中身が空白の幅だけ右へずれた）
        if (hangs > 0 && end > content && bline != null && (bidi.base & 1) != 0) off -= end - content;
        LineCut cut = content > lineW + InlineFlow.EPS // あふれた行の切り方（text-overflow。BX-345 ㉒）
                ? LineEllipsis.cut(container, firstLine, pieces, mask, pc, order, at, floats.left - off, lineW, lineBase, s) : null;
        pieces = relative.move(pieces);
        PlacedFragment[] placed = na == 0 ? LineFragment.NO_ATOMS : InlineSpans.atoms(atoms, atomX, lineH, asc, trees);
        LineFragment.Span[] spans = InlineSpans.spans(spanAt, atomX, na, lineH, asc, trees);
        oof.place(LayoutUnit.snap(off), end, cursor, cursor + lineH, availW, LineAlign.rtl(container));
        if (na > 0 && atoms.oof != null) InlineSpans.liftAtoms(atoms.oof, placed, oof.mutable(), LayoutUnit.snap(off), cursor);
        oof.lineClosed();
        if (atoms != null) atoms.clear();
        spanAt.clear();
        lines.add(new LineFragment(LayoutUnit.snap(off), cursor, width, lineH, lineBase, pieces, placed, spans, pc.marks(mask, atomRtl, pieces, na, cut, hangs > 0 && ns > 0)));
        cursor += lineH;
        pc.clear();
        ext.nextLine();
        textLast = false;
        x = 0;
        floats.lineClosed(cursor);
        floats.line(cursor);
        clearPending();
        hasContent = false;
        seam.reset();
        trailingSpace = 0;
        tailHangX = Float.NaN;
        gapCarry = false;
        for (int i = 0, n = open.size(); i < n; i++) { // 続く箱は行の頭から。次の行へ移した箱は開始端を付け直す
            Open ob = open.get(i);
            ob.lineTree = -1; // 揃えの部分木は行ごと
            ob.marginStart = x;
            if (ob.reopen) {
                x += ob.g.mL;
                ob.start = x;
                x += ob.g.bL + ob.g.pL;
                ob.reopen = false;
            } else {
                ob.start = x;
            }
            if (bline != null) bline.mark(ob, bidi.at(bidi.offset(ob.item)));
        }
        leaveFirstLine();
    }

    /**
     * 折り返した行が {@code &shy;} の後ろで終わる（最後に置いたのがその文字の片）なら、ハイフン（{@code hyphenate-character}）を片の末に足す
     * （CSS Text 3 §5.4。幅は行の幅に入る。BX-308 ②）。書式は節の全文を読むので、その文字で終わる行だけで作る（行ごとに作ると二乗になる）。
     */
    private void hyphenate() {
        int k = pc.size() - 1;
        if (!textLast || k < 0 || !pc.endsWithSoftHyphen(k)) return;
        x += pc.hyphenate(k, metricsOf(pc.box.get(k)));
    }

    /** 今の行に置いた片の節 {@code box} の、段落の段を見ない書式（空白・ハイフンを測る）。 */
    private TextRun.Metrics metricsOf(BoxNode box) {
        return TextRun.Metrics.of(box, firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style, null, -1, s);
    }

    InlineFlow.Result finish() {
        if (hasContent || !pc.isEmpty() || atoms != null && !atoms.frag.isEmpty() || InlineSpans.decorated(spanAt)) newLine(false);
        else oof.place(LayoutUnit.snap(floats.left + align.offset(false, floats.width, x)), x, cursor, cursor, availW, LineAlign.rtl(container)); // 中身の無い行は空の行の揃え
        floats.lineClosed(cursor);
        return new InlineFlow.Result(lines.toArray(new LineFragment[0]), cursor, oof.list(), floats.put(), floats.space());
    }
}
