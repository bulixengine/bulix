package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.layout.fragment.InlineSpans.Open;
import com.nishiyu.enderframelib.core.layout.fragment.InlineSpans.SpanAt;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.text.Graphemes;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 行を組む（Engine v3 M2a・M2b-1）。1 回の整形の間だけの可変の作業域で、結果は不変の {@link LineFragment} の列。
 * 行の高さはベースラインより上の最大 ＋ 下の最大（文字片も原子もベースラインへ揃える）。
 *
 * <p>文字は {@link TextRun} が割った単位で受け取り、折り返しの機会（{@link InlineFlow} の規則）で貪欲に折り返す。
 * 行の始めに float を避けた左端と幅を決める。行を閉じるときに {@link LineAlign} で揃える（両端揃えは片を割ってずらす）。</p>
 */
final class InlineLineBuilder implements TextRun.Sink {
    private static final float EPS = InlineFlow.EPS;

    private final float availW, strutAsc, strutDesc, strutH, originY, shrink;
    /** 原子の % の高さの基準（容器の確定した内容の高さ。不定なら NaN。CSS 2 §10.5）。 */
    private final float pctH;
    private final LineAlign align;
    private final LayoutSession s;
    private final Floats.Space exc;
    /** 前回の行の原子を引く表（前回の断片に行が無ければ null）。 */
    private final InlineSpans.PriorAtoms priorAtoms;
    private final List<LineFragment> lines = new ArrayList<>();
    /** 流れの外の箱の静的位置（{@link LineOof}。M8-15）。 */
    private final LineOof oof = new LineOof();
    // 今の行の原子
    private final List<LayoutFragment> aFrag = new ArrayList<>();
    private final List<float[]> aPos = new ArrayList<>(); // {x, ascent, marginTop, 揃え, 外側の高さ}
    /**
     * 今の行の原子のうち、中に未解決の流れの外の箱（{@link LayoutFragment#pending}）を持つもの。行を閉じて原子の位置（双方向の並べ替え・揃え・
     * ベースライン・相対位置の後）が決まってから、行の持ち主へ一度だけ渡す（決定 DD・M8-10。原子を測る間・折り返しを試す間は登録しない）。
     */
    private final List<InlineSpans.AtomOof> atomOof = new ArrayList<>();
    /** 今の行の文字片（M8-6 ② で分けた作業域）と、行を閉じるときに top / bottom の項目を寄せる揃えの部分木。 */
    private final LinePieces pc = new LinePieces();
    private AlignedSubtrees trees; // 最初の top / bottom の項目で作る
    /** 行の最後に置いたのが文字の片か（ハイフンを描く条件。M8-6 ②）。 */
    private boolean textLast;
    // インラインの祖先と、それぞれの親のスタイル（vertical-align の持ち上げを足し合わせる）
    private final Style container;
    private final List<BoxNode> inl = new ArrayList<>();
    private final List<Style> inlParent = new ArrayList<>();
    private int vaDepth;
    // 開いているインライン要素の箱（外側が先）と、今の行に出したその分（行を閉じるときに縦の位置を決めて Span にする）
    private final List<Open> open = new ArrayList<>();
    private final List<SpanAt> spanAt = new ArrayList<>();
    private final InlineRelative relative = new InlineRelative();
    /**
     * 今の項目の直後に閉じるインライン要素の終了端の幅（右の padding・border・margin）と、後ろの項目へ割れずに続く分の幅
     * （{@link LineContinuation}。M8-16）。どちらも最後の語と一緒に行に入る。続く分は語の中で割る位置（overflow-wrap）には数えない。
     */
    private float trail, cont;
    /**
     * 最後に置いた語の末の、行末にぶら下がる空白の幅と、その語を置き終えた x（CSS Text 3 §4.1.3 の段階 II。M8-16）。行の終わりが
     * その x のままなら、揃えと両端揃えの幅に数えない（折り返した行と畳む空白では無条件、保つ空白の強制の改行の前では入らない分だけ）。
     */
    private float tailHang, tailHangX = Float.NaN;
    private boolean tailCollapses;
    /** 箱の開始端の前へ出した畳まれる空白の幅（行末なら行の幅に数えない）と、次の片の前に空白があった印（両端揃えの機会）。 */
    private float trailingSpace, gapCarryAt;
    private boolean gapCarry;
    /**
     * 今の項目の揃え（{@link VerticalAlign}）・持ち上げ量（top / bottom なら揃えの部分木の根のベースラインから）と、部分木の根の箱（自分が根の原子は
     * null で、部分木は {@code itemTree}）。
     */
    private byte itemAlign;
    private float itemRaise;
    private Open itemRoot;
    private int itemTree = -1;
    // 今の行の位置と、折り返しの判定に要る直前の内容
    private float x, asc, desc, pending, cursor, lineL, lineW;
    private boolean hasContent, pendingWraps, afterWrapSpace;
    private int lastChar = -1;
    /** 走査中の節の書式（1 行目なら {@code ::first-line} を掛けたスタイルで測る）。 */
    private TextRun.Metrics run;
    /** {@code ::first-line} のスタイル（無い・1 行目を閉じたら null）。 */
    private Style firstLine;
    /** IFC の項目の列と、組む区間（インラインの中のブロックで割った内容のどこか。{@link InlineItems}。0 が最初）。 */
    private final InlineItems items;
    private final int segment;
    /** 段落の双方向の段と、今の行の項目の記録（並べ替えの要らない内容は両方 null。M8-6 ①）。 */
    private final InlineBidi bidi;
    private final BidiLine bline;

    /**
     * @param shrink 折り返しの判定に使う幅から引く量（{@code text-wrap: balance} が行を揃えるために狭める。行の幅と揃えは元のまま）
     * @param items IFC の項目の列（{@link InlineItemsBuilder}）
     * @param segment 組む区間（インラインの中のブロックの前後。0 が最初）
     * @param bidi 段落の双方向の段（{@link InlineBidi#of}。並べ替えの要らない内容は null）
     */
    InlineLineBuilder(Style container, Style firstLine, float availW, LayoutFragment prior, Floats.Space exc, float originY, float shrink,
                      float pctH, InlineItems items, int segment, InlineBidi bidi, LayoutSession s) {
        this.items = items;
        this.segment = segment;
        this.bidi = bidi;
        this.bline = bidi == null ? null : new BidiLine(bidi.base);
        this.firstLine = firstLine;
        this.shrink = shrink;
        this.pctH = pctH;
        this.exc = exc;
        this.originY = originY;
        this.availW = availW;
        this.s = s;
        this.priorAtoms = prior == null || prior.lines == null ? null : new InlineSpans.PriorAtoms(prior.lines);
        this.container = container;
        float strut = InlineFlow.lineHeight(container, s.face(container));
        this.strutAsc = Baselines.alignBaseline(container, s, s.writingMode());
        this.strutDesc = strut - strutAsc;
        this.strutH = strut;
        this.align = LineAlign.of(container);
        this.asc = strutAsc;
        this.desc = strutDesc;
        // 最初の行の根の箱の支柱は ::first-line の書体と line-height（CSS Pseudo 4 §2.2.1。M8-16 ⑭。以前は要素のままで、空の行が低かった）
        if (firstLine != null) asc = Baselines.alignBaseline(firstLine, s, s.writingMode());
        if (firstLine != null) desc = InlineFlow.lineHeight(firstLine, s.face(firstLine)) - asc;
        this.x = segment == 0 ? InlineFlow.textIndent(container, availW, s) : 0; // 最初の行だけの字下げ（% は内容ボックスの幅が基準）
        if (bline != null) bline.fixed(x, null); // 字下げは段落の始め（右から左の段落なら右）
        startLine();
    }

    /** 行の始めに、float を避けた左端と使える幅を決める（行の高さは支柱で見積もる）。 */
    private void startLine() {
        if (exc.isEmpty()) {
            lineL = 0;
            lineW = availW;
            return;
        }
        float[] av = exc.available(originY + cursor, originY + cursor + Math.max(strutH, 0.01f), availW);
        lineL = av[0];
        lineW = Math.max(0, av[1] - av[0]);
    }

    /**
     * 空の行に幅 {@code need} の最初の中身が float の横に入らなければ、入るか float が無くなるまで次に float が終わる所へ行を下げる
     * （CSS 2.2 §9.5.1。旧 {@code LineBuilder.dropBelowFloats}）。
     */
    private void dropBelowFloats(float need) {
        for (int guard = 0; guard < 64 && need > lineW + EPS && lineW < availW - EPS; guard++) {
            float next = exc.nextBottom(originY + cursor);
            if (next == Float.POSITIVE_INFINITY) return;
            cursor = next - originY;
            startLine();
        }
    }

    /**
     * 組む区間の項目を順に置く。区間の頭で開いているインライン要素は開始端の無い続きとして開き（外側から）、区間の終わり（次のブロック）で
     * 開いている要素は終了端の無い分として閉じる（内側から。行の折り返しで割れた箱と同じ）。
     */
    void run() {
        int from = items.segmentStart(segment), to = items.segmentEnd(segment);
        if (segment > 0) {
            for (int o : items.openAt(from)) {
                openBox(o, true);
                enter(items.box(o));
            }
        }
        for (int i = from; i < to; i++) item(i);
        if (to < items.size) {
            for (int k = open.size() - 1; k >= 0; k--) {
                leave(open.get(k).box);
                cut(open.get(k));
            }
        }
    }

    private void item(int i) {
        BoxNode n = items.box(i);
        switch (items.kind(i)) {
            case InlineItems.TEXT -> {
                trail = closingEdges(i);
                cont = LineContinuation.width(items, i, items.segmentEnd(segment), container, firstLine, availW, bidi, s);
                text(i);
            }
            case InlineItems.OPEN -> {
                openBox(i, false);
                enter(n);
            }
            case InlineItems.CLOSE -> {
                Open ob = owner();
                leave(n);
                closeBox(ob);
            }
            case InlineItems.ATOM -> {
                trail = closingEdges(i);
                atom(i, items.whiteSpace(i));
            }
            case InlineItems.BREAK -> newLine(false);
            case InlineItems.WBR -> {
                if (items.whiteSpace(i).wraps()) afterWrapSpace = true;
            }
            case InlineItems.OOF -> oof.add(n, x, cursor, OofPath.inOpen(n, open), hasContent); // 今の行の今の位置（持ち主の子は外側で開いている箱）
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

    private void enter(BoxNode n) {
        inlParent.add(currentParent());
        inl.add(n);
        if (!VerticalAlign.isBaseline(n.style)) vaDepth++;
    }

    private void leave(BoxNode n) {
        inl.removeLast();
        inlParent.removeLast();
        if (!VerticalAlign.isBaseline(n.style)) vaDepth--;
    }

    /** 区間の終わり（次のブロック）で開いている箱を、終了端の無い分として閉じる。 */
    private void cut(Open ob) {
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
        alignItem(n.style, currentParent(), a + d, a);
        Open ob = new Open(n, item, owner(), open.size(), g, itemAlign, itemRaise, a, d, InlineFlow.lineHeight(n.style, face),
                OutOfFlow.relativeOffset(n.style, availW, pctH, s)); // % の基準は包含ブロック（行の持ち主の内容ボックス）
        if (itemAlign != VerticalAlign.BASELINE) itemRoot = ob.alignRoot = itemRoot != null ? itemRoot : ob; // 自分が top / bottom なら自分が根
        // 空の箱も自分の line-height の箱（字と同じ組み方）で行を広げる。中身を置いたことにはしない（CSS 2 §10.8。M8-16 ⑭）
        float ra = Baselines.alignBaseline(face, n.style.facts.fontStyle, ob.lineHeight, central);
        growItem(ra, ob.lineHeight - ra, false);
        if (hasContent && pending > 0) {
            if (bline != null) bline.gap(pending, bidi.before(bidi.offset(item)), owner(), true);
            gapCarryAt = x;
            x += pending;
            trailingSpace = pending;
            afterWrapSpace = pendingWraps;
            gapCarry = true;
            clearPending();
        }
        ob.marginStart = x;
        if (continuation) { // 区間の頭の続き: 開始端（左の margin・border・padding）は前の区間にある
            ob.startEdge = false;
            ob.start = x;
        } else {
            x += g.mL;
            ob.start = x;
            x += g.bL + g.pL;
        }
        open.add(ob);
        if (bline != null) bline.mark(ob, bidi.at(bidi.offset(item)));
    }

    /** 今いちばん内側で開いている箱（無ければ null）。 */
    private Open owner() {
        return open.isEmpty() ? null : open.get(open.size() - 1);
    }

    /** 箱を閉じる: 終了端（右の padding・border）までをこの行の分として出し、右の margin だけ進める。 */
    private void closeBox(Open ob) {
        open.remove(open.size() - 1);
        x += ob.g.pR + ob.g.bR;
        spanAt.add(new SpanAt(ob, ob.start, x, ob.startEdge, true));
        x += ob.g.mR;
        trailingSpace = 0;
        markContent();
    }

    /** 開いている箱に中身が置かれた（折り返すとき、中身の無い箱は開始端ごと次の行へ移す）。 */
    private void markContent() {
        for (int i = 0, n = open.size(); i < n; i++) open.get(i).hasContent = true;
    }

    private void text(int item) {
        BoxNode box = items.box(item);
        if (box.text.isEmpty()) return;
        run = TextRun.Metrics.of(box, firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style, bidi,
                bidi == null ? -1 : bidi.offset(item), s);
        alignItem(null, null, run.ascent() + run.descent(), run.ascent());
        TextRun.scan(run, this);
        run = null;
    }

    private Style currentParent() {
        return inl.isEmpty() ? container : inl.get(inl.size() - 1).style;
    }

    /**
     * 今の項目（{@code self} が原子・開く箱なら自分も含む）の揃えと持ち上げ量を、内側から外側のインラインの祖先へ足し合わせて決める。top / bottom の
     * 箱に当たったら、そこが揃えの部分木の根で、持ち上げはそこまで（CSS 2.2 §10.8.1。M8-6 ②）。
     */
    private void alignItem(Style self, Style selfParent, float h, float above) {
        itemAlign = VerticalAlign.BASELINE;
        itemRaise = 0;
        itemRoot = null;
        itemTree = -1;
        if (self != null && !VerticalAlign.isBaseline(self)) {
            byte k = VerticalAlign.kind(self);
            if (k != VerticalAlign.BASELINE) {
                itemAlign = k;
                return;
            }
            itemRaise += VerticalAlign.raise(self, selfParent, h, above, s);
        }
        if (vaDepth == 0) return;
        for (int i = inl.size() - 1; i >= 0; i--) { // inl と open は同じ順に積む（開いた箱 i は inl の i）
            Style el = inl.get(i).style;
            if (VerticalAlign.isBaseline(el)) continue;
            byte k = VerticalAlign.kind(el);
            if (k != VerticalAlign.BASELINE) {
                itemAlign = k;
                itemRoot = open.get(i);
                return;
            }
            itemRaise += VerticalAlign.raise(el, inlParent.get(i), h, above, s);
        }
    }

    /** 今の項目の揃えの部分木（この行の。ベースラインに揃える項目は -1）。根の箱の部分木は行ごとに 1 つ作る。 */
    private int currentTree() {
        if (itemAlign == VerticalAlign.BASELINE) return -1;
        if (itemRoot == null) return itemTree;
        if (itemRoot.lineTree < 0) itemRoot.lineTree = trees().add(itemAlign == VerticalAlign.BOTTOM);
        return itemRoot.lineTree;
    }

    private AlignedSubtrees trees() {
        if (trees == null) trees = new AlignedSubtrees();
        return trees;
    }

    /**
     * 今の項目（ベースラインより上 {@code a}・下 {@code d}）で行の高さか、top / bottom の項目なら揃えの部分木の広がりを広げる。{@code content} は
     * 中身を置いた印（空の箱の line-height の箱は行を広げるが、中身の無い行を行にはしない）。
     */
    private void growItem(float a, float d, boolean content) {
        if (itemAlign == VerticalAlign.BASELINE) {
            asc = Math.max(asc, a + itemRaise);
            desc = Math.max(desc, d - itemRaise);
        } else {
            int t = currentTree(); // 部分木を作ってから広げる（trees は最初の部分木で作る）
            trees.grow(t, a + itemRaise, d - itemRaise);
        }
        hasContent |= content;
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
        if (run != null && run.style() != run.box().style) run = TextRun.Metrics.of(run.box(), run.box().style, bidi, run.para(), s);
    }

    @Override
    public boolean triesWhole() {
        return true;
    }

    @Override
    public boolean fits(float w) {
        String t = run.box().text;
        float closing = t.charAt(t.length() - 1) == ' ' ? 0 : trail + cont;
        return x + (hasContent ? pending : 0) + w + closing <= lineW - shrink + EPS;
    }

    @Override
    public void space(float w, boolean wraps) {
        if (gapCarry) return; // 箱の開始端の前へ出した空白に続く畳まれる空白は、要素の境目をまたいで 1 つに畳まれる（CSS Text 3 §4.1.1）
        pending = Math.max(pending, w);
        pendingWraps |= wraps;
    }

    @Override
    public void word(int start, int end, float w, float hang, boolean first) {
        String t = run.box().text;
        boolean breakable = first ? boundary(t.codePointAt(start)) : run.ws().wraps();
        float gap = hasContent ? pending : 0;
        float closing = end == t.length() ? trail : 0, more = end == t.length() ? cont : 0; // 最後の語と一緒に行に入る分
        float hy = run.hyphenAfter(start, end) ? run.hyphenWidth() : 0; // ハイフンで割るなら行の末にハイフンも入る（M8-6 ②）
        // ぶら下がる空白だけの語（U+3000 ほか）は行末にぶら下がるので、前で折り返さない。前の語のぶら下がる空白と間の畳む空白に続くなら
        // 一緒にぶら下がる（CSS Text 3 §4.1.3。M8-16 ⑬。以前は前の空白の幅を数えて、空白だけの語を次の行へ送った）
        boolean allHang = hang > 0 && w - hang <= EPS;
        float carried = hasContent && allHang && x == tailHangX ? tailHang + gap : 0;
        if (!hasContent) dropBelowFloats(x + w - hang + closing);
        if (breakable && hasContent && !allHang && x + gap + w - hang + closing + more + hy > limit()) {
            boolean onFirst = firstLine != null;
            newLine(true);
            gap = 0;
            if (onFirst) { // 1 行目の書式で測った語を、2 行目の書式で測り直す
                w = run.advance(start, end);
                hang = TextRun.hangOf(run, start, end, w);
            }
        }
        // 語の中で割るのは本来の行の幅に入らないときだけ（text-wrap: balance が判定の幅を狭めた分では割らない）
        if (!allHang && run.style().facts.overflowWrapBreaks && run.ws().wraps() && x + gap + w - hang + closing + hy > lineW + EPS) {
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
        return lineW - shrink + EPS;
    }

    /** 語 {@code [start, end)}（幅 {@code w}、前の空白 {@code gap}）を行に置く。 */
    private void place(int start, int end, float w, float gap) {
        float gapAt = gapCarry ? gapCarryAt : gap > 0 ? x : Float.NaN;
        x += gap;
        clearPending();
        if (bline == null) {
            addPiece(run.box(), start, end, w, gapAt, (byte) 0, 0);
            x += w;
        } else {
            levelRuns(start, end, w, gapAt, gap);
        }
        growItem(run.ascent(), run.descent(), true);
        lastChar = run.box().text.codePointBefore(end);
        afterWrapSpace = run.ws().wraps() && lastChar == ' ';
    }

    /**
     * {@code overflow-wrap: anywhere | break-word}（CSS Text 3 §5.5。M8-6 ②）: 他に割れる所の無い語 {@code [start, end)} が行に入らない。
     * 書記素クラスタの境目（{@link Graphemes}）で、行に入るだけの頭を置いて行を閉じる（空の行なら少なくとも 1 つ。前に内容があって何も
     * 入らなければ、その内容の後ろで割る）ことを、残りが入るまで繰り返す。残り（行に入るか、1 つの書記素クラスタ）の始まりを返す。
     * {@code tail} は残りと一緒に行に入る幅（閉じる箱の終了端・ハイフン）。入るかは本来の行の幅で測る（{@code text-wrap: balance} の狭めは使わない）。
     */
    private int breakWithin(int start, int end, float tail) {
        String t = run.box().text;
        while (start < end) {
            float gap = hasContent ? pending : 0;
            float room = lineW + EPS - x - gap;
            float rest = run.advance(start, end);
            if (rest - TextRun.hangOf(run, start, end, rest) + tail <= room) return start;
            int[] b = Graphemes.boundaries(t, start, end);
            int lo = -1, hi = b.length - 2; // 入る最も長い頭（最後の境目は語の全体で、入らないことは確かめた）
            while (lo < hi) {
                int m = (lo + hi + 1) >>> 1;
                if (run.advance(start, b[m]) <= room) lo = m;
                else hi = m - 1;
            }
            int cut;
            if (lo >= 0) cut = b[lo];
            else if (!hasContent) cut = b[0]; // 空の行: 少なくとも 1 つ（入らなくても置く）
            else { // 前の内容との間で割る（機会の無い並びも任意の点で割れる）
                newLine(true);
                continue;
            }
            if (cut >= end) return start;
            place(start, cut, run.advance(start, cut), gap);
            newLine(true);
            start = cut;
        }
        return start;
    }

    @Override
    public void tab(int at, boolean first) {
        float tabW = InlineFlow.tabWidth(run.style(), run.face(), run.fs(), s);
        // break-spaces のタブはぶら下がらず、前の保った空白・タブの後ろ（機会）で入らなければ次の行へ（CSS Text 3 §3。M8-16 ⑬。以前は
        // タブの前で割らず、続くタブが全て 1 行目からはみ出した）
        if (run.ws().breaksSpaces() && boundary('\t') && InlineFlow.tabStop(x + pending, tabW, run.spaceW()) > limit()) newLine(true);
        float from = x;
        x += hasContent ? pending : 0;
        clearPending();
        x = InlineFlow.tabStop(x, tabW, run.spaceW());
        if (bline != null) bline.fixed(x - from, owner());
        textLast = false;
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        growItem(run.ascent(), run.descent(), true);
        lastChar = '\t';
        afterWrapSpace = run.ws().wraps();
    }

    @Override
    public void forcedBreak() {
        newLine(false);
    }

    /** 前の内容との境目が折り返しの機会か（間の畳まれた空白・保った空白・語の続きでないこと）。 */
    private boolean boundary(int c) {
        if (!hasContent) return false;
        if (pending > 0) return pendingWraps;
        if (afterWrapSpace) return true;
        return run.ws().wraps() && InlineFlow.breaksBetween(lastChar, c, run.wb(), run.style().facts.lineBreak);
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
            addPiece(box, a, b, wi, gapAt, lv, gap);
            x += wi;
            used += wi;
            gapAt = Float.NaN;
            gap = 0;
            a = b;
        }
    }

    /**
     * 文字片を足す。同じ節の直前の片に同じ段の空白だけを挟んで続くなら 1 つにまとめる（タブはまとめない）。{@code gap} は前の畳まれた空白の
     * 幅（並べ替えの項目。まとめた片はその幅を含む）。
     */
    private void addPiece(BoxNode box, int start, int end, float w, float gapAt, byte lv, float gap) {
        textLast = true;
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        int k = pc.joinable(box, start);
        if (k >= 0 && run.wordSpacing() == 0 && (bidi == null || bidi.uniform(run.para(), pc.start[k], end, lv))) {
            pc.join(k, end, x + w);
            return;
        }
        int added = pc.add(box, start, end, x, w, gapAt, itemAlign, itemRaise, currentTree(), run);
        relative.text(box, owner());
        if (bline != null) {
            bline.gap(gap, bidi.before(run.para() + start), owner(), false);
            bline.piece(added, lv, owner());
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
        // 含めて。M9-3B ②）、それ以外は縮小して合わせる
        float w = ReplacedFlow.fillsWidth(n) && Float.isNaN(g.specifiedWidth(n, availW, avail, MinMaxContext.of(pctH), s))
                ? Float.NaN
                : BoxSizing.fitContentWidth(n, g, availW, avail, MinMaxContext.of(pctH), s);
        ConstraintSpace space = s.childSpace(n, availW, w, Float.NaN, pctH, ConstraintSpace.FORMATTING_ROOT);
        LayoutFragment f = s.cache().layout(n, space, priorAtoms == null ? null : priorAtoms.of(n), s);
        float outerW = g.mL + f.width + g.mR;
        float gap = hasContent ? pending : 0;
        if (!hasContent) dropBelowFloats(x + outerW);
        boolean breakable = hasContent && (pending > 0 ? pendingWraps : afterWrapSpace || ws.wraps());
        if (breakable && x + gap + outerW + trail > lineW - shrink + EPS) { // 閉じる箱の終了端も同じ行に入る（文字の fits と同じ）
            newLine(true);
            gap = 0;
        }
        if (bline != null) bline.gap(gap, bidi.before(bidi.offset(item)), owner(), false);
        x += gap;
        clearPending();
        trailingSpace = 0;
        gapCarry = false;
        textLast = false;
        markContent();
        // inline-block は最後の行・inline-flex は最初の行のベースライン。無い原子（スクロールコンテナの inline-block・直交する原子・種類が
        // 行と違う原子を含む）は余白の箱の下の端、中央のベースラインの行（M8-2b）なら真ん中で合成する（CSS Inline 3 §4.1.3・Baselines）。
        // 切り抜くだけの箱（overflow: clip・contain: paint）はベースラインを持ち続ける（CSS Overflow 3 §3・CSS Contain 2 §3.3）
        boolean central = Baselines.central(currentParent(), s.writingMode());
        float b = n.kind == BoxKind.INLINE_BLOCK && cs.facts.scrollContainer ? Float.NaN
                : Baselines.of(f, n.kind == BoxKind.INLINE_FLEX || n.kind == BoxKind.INLINE_GRID, central);
        float outerH = g.mT + f.height + g.mB;
        float a = Float.isNaN(b) ? Baselines.synthesize(0, outerH, central) : g.mT + b;
        alignItem(cs, currentParent(), outerH, a);
        if (itemAlign != VerticalAlign.BASELINE && itemRoot == null) itemTree = trees().add(itemAlign == VerticalAlign.BOTTOM); // 自分が top / bottom: 原子 1 つの部分木
        if (f.pending != null && f.pending.length > 0) atomOof.add(new InlineSpans.AtomOof(aFrag.size(), oof.size(), owner()));
        aFrag.add(f);
        float[] rel = InlineRelative.atom(owner(), f, s);
        aPos.add(new float[]{x + g.mL, itemAlign == VerticalAlign.BASELINE ? a + itemRaise : a, g.mT, itemAlign, outerH, currentTree(), itemAlign == VerticalAlign.BASELINE ? 0 : itemRaise,
                rel == null ? 0 : rel[0], rel == null ? 0 : rel[1]});
        if (bline != null) bline.atom(aFrag.size() - 1, outerW, g.mL, bidi.at(bidi.offset(item)), owner());
        growItem(a, outerH - a, true);
        x += outerW;
        lastChar = InlineFlow.ATOM_CHAR;
        afterWrapSpace = false;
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
        for (int i = 0; i < openCount; i++) {
            Open ob = open.get(i);
            if (i < carried) {
                spanAt.add(new SpanAt(ob, ob.start, Math.max(ob.start, end), ob.startEdge, false));
                ob.startEdge = false;
            } else {
                ob.reopen = true;
            }
            ob.hasContent = false;
        }
        int k = pc.size();
        int[] order = null;
        boolean[] rtl = null;
        if (bline != null) { // 双方向の並べ替え: 片・原子・箱の分を視覚の順に置き直す（M8-6 ①）
            if (trailingSpace > 0) bline.dropTrailingCarry();
            if (bline.reorders()) {
                end = bline.compose(k, pc.x, pc.w, pc.gapAt, aPos, spanAt);
                order = bline.pieceOrder;
                rtl = bline.pieceRtl;
            }
            bline.clear();
        }
        float lineH = LayoutUnit.snap(Math.max(asc + desc, trees == null ? 0 : trees.maxHeight()));
        if (trees != null) asc = trees.ascent(asc, desc); // bottom の高い部分木は行を上へ伸ばす（AlignedSubtrees#ascent）
        LineFragment.Piece[] pieces = pc.build(order, lineH, asc, trees);
        boolean[] mask = null; // 右から左の片の印（無い行は null。片は向きの欄を持たない）
        if (rtl != null) {
            for (int j = 0; j < k; j++) {
                if (!rtl[order[j]]) continue;
                if (mask == null) mask = new boolean[k];
                mask[j] = true;
            }
        }
        float lineBase = LayoutUnit.snap(asc);
        float hangs = x == tailHangX ? Math.min(tailHang, end) : 0;
        float width = soft || tailCollapses ? end - hangs : Math.max(end - hangs, Math.min(end, lineW)), off = lineL;
        // 両端揃えでずらす x（原子の左端・箱の左右の端。右端は、その位置より前で始まる機会の分だけずれる）
        int na = aFrag.size(), ns = spanAt.size();
        float[] atomX = new float[na + 2 * ns];
        boolean[] rightEdge = new boolean[atomX.length];
        for (int i = 0; i < na; i++) atomX[i] = aPos.get(i)[0];
        for (int i = 0; i < ns; i++) {
            atomX[na + 2 * i] = spanAt.get(i).left();
            atomX[na + 2 * i + 1] = spanAt.get(i).right();
            rightEdge[na + 2 * i + 1] = true;
        }
        LineAlign.Justified justified = align.justifies(soft) && k > 0
                ? align.justify(pieces, mask, pc.gaps(order), lineW - width, hangs > 0, atomX, rightEdge, s) : null;
        if (justified != null) {
            pieces = justified.pieces();
            mask = justified.rtl();
            width = Math.max(width, lineW);
        } else {
            off += align.offset(soft, lineW, width);
            // 右から左の片の行末の空白は片の左の端にある（行の終わりの側）: 揃えは空白を除いた幅で決め、空白は左の外へぶら下げる
            // （CSS Text 3 §4.1.3。M8-16 ⑬。以前は中身が空白の幅だけ右へずれた）
            if (end - width > 0 && rtl != null && k > 0 && rtl[k - 1]) off -= end - width;
        }
        pieces = relative.move(pieces);
        PlacedFragment[] atoms = InlineSpans.atoms(aFrag, aPos, atomX, lineH, asc, trees);
        LineFragment.Span[] spans = InlineSpans.spans(spanAt, atomX, na, lineH, asc, trees);
        oof.place(LayoutUnit.snap(off), end, cursor, cursor + lineH, availW, LineAlign.rtl(container));
        if (!atomOof.isEmpty()) InlineSpans.liftAtoms(atomOof, atoms, oof.mutable(), LayoutUnit.snap(off), cursor);
        oof.lineClosed();
        aFrag.clear();
        aPos.clear();
        spanAt.clear();
        lines.add(new LineFragment(LayoutUnit.snap(off), cursor, width, lineH, lineBase, pieces, atoms, spans, pc.marks(mask, pieces)));
        cursor += lineH;
        pc.clear();
        if (trees != null) trees.clear();
        textLast = false;
        x = 0;
        asc = strutAsc;
        desc = strutDesc;
        startLine();
        clearPending();
        hasContent = false;
        afterWrapSpace = false;
        lastChar = -1;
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
     * （CSS Text 3 §5.4。幅は行の幅に入る。M8-6 ②）。
     */
    private void hyphenate() {
        int k = pc.size() - 1;
        if (!textLast || k < 0) return;
        BoxNode box = pc.box.get(k);
        Style st = firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style;
        x += pc.hyphenate(k, TextRun.Metrics.of(box, st, null, -1, s));
    }

    InlineFlow.Result finish() {
        if (hasContent || !pc.isEmpty() || !aFrag.isEmpty() || InlineSpans.decorated(spanAt)) newLine(false);
        else oof.place(LayoutUnit.snap(lineL + align.offset(false, lineW, x)), x, cursor, cursor, availW, LineAlign.rtl(container)); // 中身の無い行は空の行の揃え
        return new InlineFlow.Result(lines.toArray(new LineFragment[0]), cursor, oof.list());
    }
}
