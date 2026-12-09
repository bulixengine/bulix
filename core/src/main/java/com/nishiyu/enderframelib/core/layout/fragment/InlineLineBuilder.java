package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.layout.fragment.InlineSpans.Open;
import com.nishiyu.enderframelib.core.layout.fragment.InlineSpans.SpanAt;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import com.nishiyu.enderframelib.core.text.model.WhiteSpace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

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
    private final WhiteSpace containerWs;
    private final LayoutSession s;
    private final LayoutFragment prior;
    private final Floats.Space exc;
    private Map<HtmlNode, LayoutFragment> priorAtoms;
    private final List<LineFragment> lines = new ArrayList<>();
    private final List<OutOfFlow.Pending> oofPending = new ArrayList<>();
    // 今の行の原子
    private final List<LayoutFragment> aFrag = new ArrayList<>();
    private final List<float[]> aPos = new ArrayList<>(); // {x, ascent, marginTop, 揃え, 外側の高さ}
    // 今の行の文字片
    private final List<BoxNode> pBox = new ArrayList<>();
    private int[] pStart = new int[8], pEnd = new int[8];
    private float[] pX = new float[8], pW = new float[8];
    /** 片の前の空白の始まりの x（両端揃えの機会の位置。前に空白が無ければ NaN）。 */
    private float[] pGapAt = new float[8];
    // 文字片の縦の揃え（vertical-align）: 持ち上げ量・揃え・並びの上端から行に揃えるベースライン・並びの高さ・並びの上端から字を描くベースライン・字の下
    private float[] pRaise = new float[8], pAbove = new float[8], pHt = new float[8], pBase = new float[8], pDesc = new float[8];
    private byte[] pVa = new byte[8];
    // インラインの祖先と、それぞれの親のスタイル（vertical-align の持ち上げを足し合わせる）
    private final Style container;
    private final List<BoxNode> inl = new ArrayList<>();
    private final List<Style> inlParent = new ArrayList<>();
    private int vaDepth;
    // 開いているインライン要素の箱（外側が先）と、今の行に出したその分（行を閉じるときに縦の位置を決めて Span にする）
    private final List<Open> open = new ArrayList<>();
    private final List<SpanAt> spanAt = new ArrayList<>();
    /** 今の節の直後に閉じるインライン要素の終了端の幅（右の padding・border・margin。最後の語と一緒に行に入る）。 */
    private float trail;
    /** 箱の開始端の前へ出した畳まれる空白の幅（行末なら行の幅に数えない）と、次の片の前に空白があった印（両端揃えの機会）。 */
    private float trailingSpace, gapCarryAt;
    private boolean gapCarry;
    /** 今の項目の揃え（{@link VerticalAlign}）・持ち上げ量と、行の上端・下端へ揃える項目の高さの最大。 */
    private byte itemAlign;
    private float itemRaise, tbMax;
    // 今の行の位置と、折り返しの判定に要る直前の内容
    private float x, asc, desc, pending, cursor, lineL, lineW;
    private boolean hasContent, pendingWraps, afterWrapSpace;
    private int lastChar = -1;
    /** 走査中の節の書式（1 行目なら {@code ::first-line} を掛けたスタイルで測る）。 */
    private TextRun.Metrics run;
    /** {@code ::first-line} のスタイル（無い・1 行目を閉じたら null）。 */
    private Style firstLine;
    /** 組む区間（インラインの中のブロックで割った内容のどこか。{@link InlineSegment}）。 */
    private final InlineSegment seg;
    /** 段落の双方向の段と、今の行の項目の記録（並べ替えの要らない内容は両方 null。M8-6 ①）。 */
    private final InlineBidi bidi;
    private final BidiLine bline;

    /**
     * @param shrink 折り返しの判定に使う幅から引く量（{@code text-wrap: balance} が行を揃えるために狭める。行の幅と揃えは元のまま）
     * @param segment 組む区間（インラインの中のブロックの前後。0 が最初）
     * @param bidi 段落の双方向の段（{@link InlineBidi#of}。並べ替えの要らない内容は null）
     */
    InlineLineBuilder(Style container, Style firstLine, float availW, LayoutFragment prior, Floats.Space exc, float originY, float shrink,
                      float pctH, int segment, InlineBidi bidi, LayoutSession s) {
        this.seg = new InlineSegment(segment);
        this.bidi = bidi;
        this.bline = bidi == null ? null : new BidiLine(bidi.base);
        this.firstLine = firstLine;
        this.shrink = shrink;
        this.pctH = pctH;
        this.exc = exc;
        this.originY = originY;
        this.availW = availW;
        this.s = s;
        this.prior = prior;
        this.container = container;
        float strut = InlineFlow.lineHeight(container, s.face(container));
        this.strutAsc = Baselines.alignBaseline(container, s, s.writingMode());
        this.strutDesc = strut - strutAsc;
        this.strutH = strut;
        this.align = LineAlign.of(container);
        this.containerWs = container.facts.whiteSpace;
        this.asc = strutAsc;
        this.desc = strutDesc;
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

    void add(BoxNode n) {
        add(n, containerWs);
    }

    /**
     * {@code ws} は {@code n} の親（インラインの持ち主）の {@code white-space}（原子の前後の機会を決める）。組む区間の外の内容は
     * 辿るだけで置かない（{@link InlineSegment}）。
     */
    private void add(BoxNode n, WhiteSpace ws) {
        if (seg.stopped()) return;
        switch (n.kind) {
            case NONE -> { }
            case TEXT -> { if (seg.active()) text(n); }
            case CONTENTS -> { // 箱を作らない: 中身を親の続きとして並べる
                float outerTrail = trail;
                for (int i = 0, c = n.flow.size(); i < c; i++) {
                    trail = i == c - 1 ? outerTrail : 0;
                    add(n.flow.get(i), n.style.facts.whiteSpace);
                }
                trail = outerTrail;
            }
            default -> {
                if (OutOfFlow.is(n)) { // 流れの外: 今の行の今の位置を静的位置として渡す
                    if (seg.active()) oofPending.add(new OutOfFlow.Pending(n, x, cursor));
                    return;
                }
                if (InlineSegment.splits(n)) { // インラインの中のブロック・float: 行を割る（箱自体は持ち主の流れが置く。CSS 2.1 §9.2.1.1）
                    if (seg.boundary()) resume();
                    return;
                }
                if (!seg.active()) {
                    if (InlineSegment.descends(n)) inlineBox(n, null);
                    return;
                }
                if (InlineFlow.isBreak(n)) {
                    newLine(false);
                    return;
                }
                if (InlineFlow.isWordBreakOpportunity(n)) {
                    if (ws.wraps()) afterWrapSpace = true;
                    return;
                }
                if (n.kind.atomicInline()) {
                    atom(n, ws);
                    return;
                }
                inlineBox(n, openBox(n, false));
            }
        }
    }

    /** インライン要素 {@code n} の中を辿る（{@code ob} は開いた箱。区間の外なら null で、中で区間が始まれば続きとして開く）。 */
    private void inlineBox(BoxNode n, Open ob) {
        InlineSegment.Entry skipped = null;
        if (ob != null) enter(n);
        else skipped = seg.push(n);
        WhiteSpace inner = n.style.facts.whiteSpace;
        float outerTrail = trail;
        for (int i = 0, c = n.flow.size(); i < c && !seg.stopped(); i++) {
            Open cur = ob != null ? ob : skipped.open;
            trail = i == c - 1 && cur != null ? outerTrail + cur.g.pR + cur.g.bR + cur.g.mR : 0;
            add(n.flow.get(i), inner);
        }
        trail = outerTrail;
        if (skipped != null) {
            seg.pop();
            ob = skipped.open;
        }
        if (ob == null) return;
        leave(n);
        if (seg.stopped()) cut(ob);
        else closeBox(ob);
    }

    /** 区間がここから始まる: 飛ばしている間に入ったインライン要素を、開始端の無い続きとして開く（外側から）。 */
    private void resume() {
        for (InlineSegment.Entry e : seg.skipped()) {
            e.open = openBox(e.box, true);
            enter(e.box);
        }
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
    private Open openBox(BoxNode n, boolean continuation) {
        BoxGeometry g = new BoxGeometry(n.style, availW, s);
        FontFace face = s.face(n.style);
        float a = face.ascent(n.style.facts.fontStyle), d = face.descent(n.style.facts.fontStyle);
        if (Baselines.central(n.style, s.writingMode())) a = d = (a + d) / 2; // 中央のベースラインは em の箱の真ん中
        alignItem(n.style, currentParent(), a + d, a);
        Open ob = new Open(n, owner(), open.size(), g, itemAlign, itemRaise, a, d, InlineFlow.lineHeight(n.style, face));
        if (hasContent && pending > 0) {
            if (bline != null) bline.gap(pending, bidi.before(bidi.offset(n)), owner(), true);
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
        if (bline != null) bline.mark(ob, bidi.at(bidi.offset(n)));
        return ob;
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

    private void text(BoxNode box) {
        String t = box.text;
        if (t.isEmpty()) return;
        run = TextRun.Metrics.of(box, firstLine != null ? FirstLine.of(box.style, container, firstLine) : box.style, bidi, s);
        alignItem(null, null, run.ascent() + run.descent(), run.ascent());
        TextRun.scan(run, this);
        run = null;
    }

    private Style currentParent() {
        return inl.isEmpty() ? container : inl.get(inl.size() - 1).style;
    }

    /** 今の項目（{@code self} が原子なら自分も含む）の揃えと持ち上げ量を、内側から外側のインラインの祖先へ足し合わせて決める。 */
    private void alignItem(Style self, Style selfParent, float h, float above) {
        itemAlign = VerticalAlign.BASELINE;
        itemRaise = 0;
        if (self != null && !VerticalAlign.isBaseline(self)) applyAlign(self, selfParent, h, above);
        if (vaDepth == 0) return;
        for (int i = inl.size() - 1; i >= 0; i--) {
            Style el = inl.get(i).style;
            if (!VerticalAlign.isBaseline(el)) applyAlign(el, inlParent.get(i), h, above);
        }
    }

    private void applyAlign(Style el, Style parent, float h, float above) {
        byte k = VerticalAlign.kind(el);
        if (k != VerticalAlign.BASELINE) itemAlign = k;
        else itemRaise += VerticalAlign.raise(el, parent, h, above, s);
    }

    /** 今の項目（ベースラインより上 {@code a}・下 {@code d}）で行の高さを広げる（top / bottom の項目は高さだけ覚える）。 */
    private void growItem(float a, float d) {
        if (itemAlign == VerticalAlign.BASELINE) {
            grow(a + itemRaise, d - itemRaise);
        } else {
            tbMax = Math.max(tbMax, a + d);
            hasContent = true;
        }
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
        if (run != null && run.style() != run.box().style) run = TextRun.Metrics.of(run.box(), run.box().style, bidi, s);
    }

    @Override
    public boolean triesWhole() {
        return true;
    }

    @Override
    public boolean fits(float w) {
        String t = run.box().text;
        float closing = t.charAt(t.length() - 1) == ' ' ? 0 : trail;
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
        boolean breakable = first ? boundary(run.box().text.charAt(start)) : run.ws().wraps();
        float gap = hasContent ? pending : 0;
        float closing = end == run.box().text.length() ? trail : 0; // 直後に閉じる箱の終了端は最後の語と一緒に行に入る
        if (!hasContent) dropBelowFloats(x + w - hang + closing);
        if (breakable && hasContent && x + gap + w - hang + closing > lineW - shrink + EPS) {
            boolean onFirst = firstLine != null;
            newLine(true);
            gap = 0;
            if (onFirst) { // 1 行目の書式で測った語を、2 行目の書式で測り直す
                w = run.advance(start, end);
                hang = TextRun.hangOf(run, start, end, w);
            }
        }
        float gapAt = gapCarry ? gapCarryAt : gap > 0 ? x : Float.NaN;
        x += gap;
        clearPending();
        if (bline == null) {
            addPiece(run.box(), start, end, w, gapAt, (byte) 0, 0);
            x += w;
        } else {
            levelRuns(start, end, w, gapAt, gap);
        }
        growItem(run.ascent(), run.descent());
        lastChar = run.box().text.charAt(end - 1);
        afterWrapSpace = run.ws().wraps() && lastChar == ' ';
    }

    @Override
    public void tab(int at, boolean first) {
        float from = x;
        x += hasContent ? pending : 0;
        clearPending();
        float tabW = InlineFlow.tabWidth(run.style(), run.face(), run.fs(), s);
        x = InlineFlow.tabStop(x, tabW, run.spaceW());
        if (bline != null) bline.fixed(x - from, owner());
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        growItem(run.ascent(), run.descent());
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
        return run.ws().wraps() && InlineFlow.breaksBetween(lastChar, c, run.wb());
    }

    private void clearPending() {
        pending = 0;
        pendingWraps = false;
    }

    private void grow(float a, float d) {
        asc = Math.max(asc, a);
        desc = Math.max(desc, d);
        hasContent = true;
    }

    /**
     * 語 {@code [start, end)}（幅 {@code w}）を段の続く範囲ごとの片に割って足す（段の変わる所で割る。最後の範囲は幅の残り。書式文字は
     * 前後の範囲に含める）。{@code gap} は語の前の畳まれた空白の幅（最初の範囲の前）。
     */
    private void levelRuns(int start, int end, float w, float gapAt, float gap) {
        BoxNode box = run.box();
        float used = 0;
        for (int a = start; a < end; ) {
            int b = bidi.runEnd(box, a, end);
            byte lv = bidi.runLevel(box, a, b);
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
        trailingSpace = 0;
        gapCarry = false;
        markContent();
        int k = pBox.size() - 1;
        if (k >= 0 && pBox.get(k) == box && pEnd[k] <= start && spacesOnly(box.text, pEnd[k], start) && run.wordSpacing() == 0
                && (bidi == null || bidi.uniform(box, pStart[k], end, lv))) {
            pEnd[k] = end;
            pW[k] = x + w - pX[k];
            return;
        }
        if (k + 1 == pStart.length) {
            int c = pStart.length * 2;
            pStart = Arrays.copyOf(pStart, c);
            pEnd = Arrays.copyOf(pEnd, c);
            pX = Arrays.copyOf(pX, c);
            pW = Arrays.copyOf(pW, c);
            pGapAt = Arrays.copyOf(pGapAt, c);
            pRaise = Arrays.copyOf(pRaise, c);
            pAbove = Arrays.copyOf(pAbove, c);
            pHt = Arrays.copyOf(pHt, c);
            pBase = Arrays.copyOf(pBase, c);
            pDesc = Arrays.copyOf(pDesc, c);
            pVa = Arrays.copyOf(pVa, c);
        }
        pBox.add(box);
        pStart[k + 1] = start;
        pEnd[k + 1] = end;
        pX[k + 1] = x;
        pW[k + 1] = w;
        pGapAt[k + 1] = gapAt;
        pRaise[k + 1] = itemRaise;
        pVa[k + 1] = itemAlign;
        pAbove[k + 1] = run.ascent();
        pHt[k + 1] = run.ascent() + run.descent();
        pBase[k + 1] = run.glyphBase();
        pDesc[k + 1] = run.glyphDescent();
        if (bline != null) {
            bline.gap(gap, bidi.before(bidi.offset(box) + start), owner(), false);
            bline.piece(k + 1, lv, owner());
        }
    }

    private static boolean spacesOnly(String t, int from, int to) {
        for (int i = from; i < to; i++) if (t.charAt(i) != ' ') return false;
        return true;
    }

    /**
     * インライン水準の原子（{@code inline-block} など）を 1 つの塊として置く。幅は指定の幅か、縮小して合わせた幅
     * （{@code min(max(min-content, 使える幅), max-content)}）。ベースライン（無ければ下の余白の端）を行のベースラインへ揃える。
     * 前後は表意文字と同じく折り返しの機会（親の {@code white-space} が許すとき）。
     */
    private void atom(BoxNode n, WhiteSpace ws) {
        Style cs = n.style;
        BoxGeometry g = new BoxGeometry(cs, availW, s);
        float avail = availW - g.mL - g.mR;
        // 幅が auto の 3D の場面は使える幅いっぱい、それ以外は縮小して合わせる
        float w = ReplacedFlow.fillsWidth(n) && Float.isNaN(g.specifiedWidth(n, availW, avail, MinMaxContext.of(pctH), s))
                ? LayoutUnit.snap(g.clampWidth(cs, Math.max(0, ReplacedFlow.fill(n, avail)), availW, s))
                : BoxSizing.fitContentWidth(n, g, availW, avail, MinMaxContext.of(pctH), s);
        ConstraintSpace space = s.childSpace(n, availW, w, Float.NaN, pctH, ConstraintSpace.FORMATTING_ROOT);
        LayoutFragment f = s.cache().layout(n, space, priorAtom(n), s);
        float outerW = g.mL + f.width + g.mR;
        float gap = hasContent ? pending : 0;
        if (!hasContent) dropBelowFloats(x + outerW);
        boolean breakable = hasContent && (pending > 0 ? pendingWraps : afterWrapSpace || ws.wraps());
        if (breakable && x + gap + outerW + trail > lineW - shrink + EPS) { // 閉じる箱の終了端も同じ行に入る（文字の fits と同じ）
            newLine(true);
            gap = 0;
        }
        if (bline != null) bline.gap(gap, bidi.before(bidi.offset(n)), owner(), false);
        x += gap;
        clearPending();
        trailingSpace = 0;
        gapCarry = false;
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
        if (itemAlign == VerticalAlign.BASELINE) a += itemRaise;
        aFrag.add(f);
        aPos.add(new float[]{x + g.mL, a, g.mT, itemAlign, outerH});
        if (bline != null) bline.atom(aFrag.size() - 1, outerW, g.mL, bidi.at(bidi.offset(n)), owner());
        if (itemAlign == VerticalAlign.BASELINE) grow(a, outerH - a);
        else growItem(a, outerH - a);
        x += outerW;
        lastChar = InlineFlow.ATOM_CHAR;
        afterWrapSpace = false;
    }

    private LayoutFragment priorAtom(BoxNode n) {
        if (prior == null || prior.lines == null) return null;
        if (priorAtoms == null) {
            priorAtoms = new IdentityHashMap<>();
            for (LineFragment l : prior.lines) {
                for (PlacedFragment p : l.atoms()) if (p.frag().box != null) priorAtoms.put(p.frag().box.node, p.frag());
            }
        }
        return priorAtoms.get(n.node);
    }

    /** 行を閉じる。{@code soft} は折り返した行（揃えは {@code text-align}）、そうでなければ最終行の扱い（{@code text-align-last}）。 */
    private void newLine(boolean soft) {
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
        int k = pBox.size();
        int[] order = null;
        boolean[] rtl = null;
        if (bline != null) { // 双方向の並べ替え: 片・原子・箱の分を視覚の順に置き直す（M8-6 ①）
            if (trailingSpace > 0) bline.dropTrailingCarry();
            if (bline.reorders()) {
                end = bline.compose(k, pX, pW, pGapAt, aPos, spanAt);
                order = bline.pieceOrder;
                rtl = bline.pieceRtl;
            }
            bline.clear();
        }
        float lineH = LayoutUnit.snap(Math.max(asc + desc, tbMax));
        LineFragment.Piece[] pieces = new LineFragment.Piece[k];
        boolean[] mask = null; // 右から左の片の印（無い行は null。片は向きの欄を持たない）
        float lineBase = LayoutUnit.snap(asc);
        for (int j = 0; j < k; j++) {
            int i = order == null ? j : order[j];
            // 文字の並びのベースラインの、行のベースラインからのずれ（格子に丸める）から並びの上端を決めて記録する（描画はそれを読む）
            float dy = LayoutUnit.snap(Baselines.baselineY(pVa[i], pRaise[i], pAbove[i], pHt[i], lineH, asc) - asc);
            pieces[j] = new LineFragment.Piece(pBox.get(i), pStart[i], pEnd[i], pX[i], pW[i], lineBase - pAbove[i] + dy, pHt[i], pBase[i],
                    pDesc[i]);
            if (rtl != null && rtl[i]) {
                if (mask == null) mask = new boolean[k];
                mask[j] = true;
            }
        }
        float width = end, off = lineL;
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
                ? align.justify(pieces, mask, order == null ? pGapAt : permuted(pGapAt, order), lineW - width, atomX, rightEdge, s) : null;
        if (justified != null) {
            pieces = justified.pieces();
            mask = justified.rtl();
            width = Math.max(width, lineW);
        } else {
            off += align.offset(soft, lineW, width);
        }
        PlacedFragment[] atoms = InlineSpans.atoms(aFrag, aPos, atomX, lineH, asc);
        LineFragment.Span[] spans = InlineSpans.spans(spanAt, atomX, na, lineH, asc);
        aFrag.clear();
        aPos.clear();
        spanAt.clear();
        lines.add(new LineFragment(LayoutUnit.snap(off), cursor, width, lineH, lineBase, pieces, atoms, spans, mask));
        cursor += lineH;
        pBox.clear();
        x = 0;
        asc = strutAsc;
        desc = strutDesc;
        tbMax = 0;
        startLine();
        clearPending();
        hasContent = false;
        afterWrapSpace = false;
        lastChar = -1;
        trailingSpace = 0;
        gapCarry = false;
        for (int i = 0, n = open.size(); i < n; i++) { // 続く箱は行の頭から。次の行へ移した箱は開始端を付け直す
            Open ob = open.get(i);
            ob.marginStart = x;
            if (ob.reopen) {
                x += ob.g.mL;
                ob.start = x;
                x += ob.g.bL + ob.g.pL;
                ob.reopen = false;
            } else {
                ob.start = x;
            }
            if (bline != null) bline.mark(ob, bidi.at(bidi.offset(ob.box)));
        }
        leaveFirstLine();
    }

    InlineFlow.Result finish() {
        if (hasContent || !pBox.isEmpty() || !aFrag.isEmpty() || InlineSpans.decorated(spanAt)) newLine(false);
        return new InlineFlow.Result(lines.toArray(new LineFragment[0]), cursor, oofPending);
    }

    /** 視覚の順 {@code order} に並べ替えた {@code a}（両端揃えへ渡す片の前の空白。M8-6 ①）。 */
    private static float[] permuted(float[] a, int[] order) {
        float[] out = new float[order.length];
        for (int j = 0; j < order.length; j++) out[j] = a[order[j]];
        return out;
    }
}
