package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.FlexWrap;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutCache;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.List;

/**
 * flex の行の解決の部品（Engine v3 BX-182・BX-354。CSS Flexbox §9）。軸は論理（主軸・交差軸）で、{@code row} / {@code column}・
 * {@code *-reverse}・{@code flex-wrap}（{@code wrap-reverse} を含む）を 1 つの手順で扱う。容器の値（大きさ・方向・間隔）を持ち、手順の各段を
 * 項目の並び（行・行の区画）ごとに呼ぶ。手順の順と、行・区画をまたぐ値（主軸の大きさ・行の交差軸の大きさ・揃えの余り）は
 * {@link FlexChunks} と {@link FlexSegment} が決める。
 *
 * <ol>
 *   <li>項目ごとに flex base size と仮の主軸の大きさ（{@link #base}。内在サイズは {@link LayoutCache#minMax}、column の内容の高さは
 *       自分の {@code height} を掛けない pass 1 の整形。結果は塊ごとの {@link FlexRun}）</li>
 *   <li>行に分ける（主軸の大きさ、高さが不定の column は {@code max-height}。{@link #breakLimit}）・行ごとに柔軟な長さを解く（§9.7）</li>
 *   <li>解いた主軸の大きさで測る・行の交差軸の大きさ（ベースライン揃えは上と下を別に数える）・{@code align-content}</li>
 *   <li>stretch（確定した交差軸の大きさで測り直す）・主軸の auto 余白と {@code justify-content}・交差軸の auto 余白と {@code align-self}</li>
 * </ol>
 */
public final class FlexLines {
    private final Style st;
    private final boolean row, reverse, wrap, wrapReverse, rtl, central;
    /** 内容ボックスの幅・高さ（高さは不定なら NaN）と、高さが不定のときに内容の高さを挟む min / max。 */
    private final float cw, ch, minCH, maxCH;
    private final float mainGap, crossGap;
    private final LayoutSession s;
    private final LayoutCache cache;
    /** {@link #crossParts} の答えを書く作業域（この容器の整形の間だけ。呼んだ側がすぐ読む）。 */
    private final float[] parts = new float[3];

    FlexLines(Style st, float cw, float ch, float minCH, float maxCH, LayoutSession s) {
        this.st = st;
        FlexGridStyle fg = st.flexGrid;
        this.row = fg.flexDirection == null || fg.flexDirection.isRow();
        this.reverse = fg.flexDirection != null && fg.flexDirection.isReverse();
        this.wrap = fg.flexWrap == FlexWrap.WRAP || fg.flexWrap == FlexWrap.WRAP_REVERSE;
        this.wrapReverse = fg.flexWrap == FlexWrap.WRAP_REVERSE;
        this.rtl = st.facts.rtl;
        this.central = Baselines.central(st, s.writingMode());
        this.cw = cw;
        this.ch = ch;
        this.minCH = minCH;
        this.maxCH = maxCH;
        float colGap = BoxGeometry.gap(st, fg.columnGap, cw, s), rowGap = BoxGeometry.gap(st, fg.rowGap, ch, s);
        this.mainGap = row ? colGap : rowGap;
        this.crossGap = row ? rowGap : colGap;
        this.s = s;
        this.cache = s.cache();
    }

    boolean row() { return row; }

    boolean wrap() { return wrap; }

    boolean reverse() { return reverse; }

    boolean wrapReverse() { return wrapReverse; }

    boolean rtl() { return rtl; }

    /** 項目を揃えるベースラインが行の中央か（縦書きの容器の {@code text-orientation}）。 */
    boolean central() { return central; }

    float cw() { return cw; }

    float ch() { return ch; }

    float minCH() { return minCH; }

    float maxCH() { return maxCH; }

    float mainGap() { return mainGap; }

    float crossGap() { return crossGap; }

    Style style() { return st; }

    /** 行に分ける主軸の限り（折り返さない・限りが決まらなければ NaN で 1 行）。 */
    float breakLimit() {
        if (!wrap) return Float.NaN;
        return row ? cw : !Float.isNaN(ch) ? ch : maxCH < Float.MAX_VALUE / 8 ? maxCH : Float.NaN;
    }

    /** 項目 {@code k} の作業域（{@code slots} は前回の候補）。 */
    FlexItem item(BoxNode k, LayoutCache.Slots slots) {
        return new FlexItem(k, new BoxGeometry(k.style, cw, s), slots, st, row);
    }

    /** 項目の flex base size・仮の主軸の大きさ・主軸の最小と最大（column は幅と pass 1 の断片も）を決める。 */
    void base(FlexItem it) {
        if (row) rowBase(it);
        else columnBase(it);
        it.hyp = clamp(it.base, it.minMain, it.maxMain);
    }

    /** 要約 {@code r} の {@code i} 番目の値を項目へ戻す（{@link #base} の代わり）。 */
    static void restore(FlexItem it, FlexRun r, int i) {
        it.base = r.get(FlexRun.BASE, i);
        it.hyp = r.get(FlexRun.HYP, i);
        it.minMain = r.get(FlexRun.MIN, i);
        it.maxMain = r.get(FlexRun.MAX, i);
        if (r.column()) {
            it.crossW = r.get(FlexRun.CROSS_W, i);
            it.frag = r.pass1[i];
        }
    }

    // ---- 1. 基準の大きさ ----

    private void rowBase(FlexItem it) {
        Style cst = it.box.style;
        BoxGeometry ig = it.g;
        float avail = Math.max(0, cw - ig.mL - ig.mR);
        MinMaxContext ctx = itemContext(it);
        float specW = ig.specifiedWidth(it.box, cw, avail, ctx, s);
        long fb = cst.flexGrid.flexBasis;
        MinMaxSizes mm = null;
        if (basisDefinite(cst, fb, cw)) {
            float b = LayoutUnit.snap(cst.gridPx(fb, cw));
            it.base = Math.max(ig.hdec(), cst.facts.borderBox ? b : b + ig.hdec());
        } else if (CssLength.isAutoOrUndeclared(fb) && !Float.isNaN(specW)) { // 幅を見るのは flex-basis: auto だけ
            it.base = specW;
        } else if (CssLength.isAutoOrUndeclared(fb) && !Float.isNaN(ratioBase(it))) { // aspect-ratio と確定した交差軸の大きさ（§9.2 3B）
            it.base = ratioBase(it);
        } else {
            mm = cache.minMax(it.box, ctx, s); // 内容基準の基準の大きさ（仮のレイアウトをしない）
            it.base = intrinsicBasis(fb, cst, mm, avail, s.writingMode());
        }
        it.maxMain = BoxGeometry.definite(cst, LogicalBox.maxWidth(cst, s.writingMode()), cw) ? ig.clampWidth(cst, Float.MAX_VALUE, cw, s) : Float.MAX_VALUE;
        if (BoxGeometry.definite(cst, LogicalBox.minWidth(cst, s.writingMode()), cw)) {
            it.minMain = ig.clampWidth(cst, 0, cw, s);
        } else if (overflowVisible(cst)) { // 自動の最小サイズ: min-content（指定の幅・最大の幅があればそれ以下。§4.5）
            if (mm == null) mm = cache.minMax(it.box, ctx, s);
            float m = Float.isNaN(specW) ? mm.min : Math.min(mm.min, specW);
            it.minMain = Math.max(ig.hdec(), Math.min(m, it.maxMain));
        } else {
            it.minMain = ig.hdec();
        }
    }

    /**
     * {@code aspect-ratio} を持ち幅が auto の row の項目の、確定した交差軸の大きさ（指定の高さ、または 1 行の容器の確定した高さへの
     * stretch）を比で移した基準の大きさ（CSS Flexbox §9.2 3B。旧 {@code FlexLayoutEngine.ratioBaseSize}）。当たらなければ NaN。
     */
    private float ratioBase(FlexItem it) {
        Style cst = it.box.style;
        BoxGeometry ig = it.g;
        if (!(BoxGeometry.aspectRatio(cst, s) > 0) || !BoxGeometry.autoWidth(cst, s)) return Float.NaN;
        float h = ig.specifiedHeight(cst, ch, s);
        if (Float.isNaN(h)) {
            if (wrap || Float.isNaN(ch) || it.align != Alignment.STRETCH || it.autoCS || it.autoCE) return Float.NaN;
            h = Math.max(0, ch - it.mCS - it.mCE);
        }
        return ig.ratioWidth(cst, ig.clampHeight(cst, h, ch, s), cw, s);
    }

    /** 内容基準の基準の大きさ: {@code min-content} / {@code fit-content} の語ならその内在サイズ、他は max-content。 */
    private static float intrinsicBasis(long fb, Style cst, MinMaxSizes mm, float avail, int wm) {
        if (CssLength.isKeyword(fb, CssLength.KW_MIN_CONTENT)) return mm.min;
        if (CssLength.isKeyword(fb, CssLength.KW_FIT_CONTENT)) return BoxSizing.shrinkToFit(mm, avail);
        if (!CssLength.isDeclared(fb) || CssLength.isAuto(fb)) { // auto で幅も内在サイズの語
            long w = LogicalBox.width(cst, wm);
            if (CssLength.isKeyword(w, CssLength.KW_MIN_CONTENT)) return mm.min;
        }
        return mm.max;
    }

    private void columnBase(FlexItem it) {
        Style cst = it.box.style;
        BoxGeometry ig = it.g;
        float avail = Math.max(0, cw - ig.mL - ig.mR);
        float specW = ig.specifiedWidth(it.box, cw, avail, itemContext(it), s);
        // 1 行なら行の大きさ＝容器の幅まで先に伸ばし、それ以外は縮小して合わせる（折り返す column の stretch は行の大きさが決まってから伸ばす）
        it.crossW = !Float.isNaN(specW) ? LayoutUnit.snap(ig.clampWidth(cst, specW, cw, s))
                : BoxSizing.itemWidth(it.box, ig, cw, avail, it.align == Alignment.STRETCH && !it.autoCross() && !wrap, ch, s);
        // pass 1: 幅を確定し、高さは自分の height を掛けない内容から（内容基準の基準の大きさ・自動の最小サイズ）。容器の高さが確定し、
        // 基準の大きさが確定し、最小が内容を見ない項目は内容の高さを読まないので測らない（CSS Flexbox §9.2 3・§4.5。伸縮の後の高さは
        // 確定した値として測る〈§9.8 の 1〉ので、測る段が 1 度だけ組む）
        long fb = cst.flexGrid.flexBasis;
        boolean minDefinite = BoxGeometry.definite(cst, LogicalBox.minHeight(cst, s.writingMode()), ch);
        boolean content0 = Float.isFinite(ch) && basisDefinite(cst, fb, ch) && (minDefinite || !overflowVisible(cst)) && !it.box.kind.tableContainer();
        it.frag = content0 ? null : cache.layout(it.box, itemSpace(it, it.crossW, Float.NaN, ConstraintSpace.CONTENT_BLOCK_SIZE), it.slots, s);
        float content = content0 ? Float.NaN : it.frag.height;
        float specH = ig.specifiedHeight(cst, ch, s);
        // 表の height は表の格子の箱の高さで、項目（表の外枠の箱）はキャプションをその外に足す（BX-183。CSS Tables 3 §3.10）
        if (!Float.isNaN(specH) && it.box.kind.tableContainer()) specH += captionExtent(it.frag);
        if (basisDefinite(cst, fb, ch)) {
            float b = LayoutUnit.snap(cst.gridPx(fb, Float.isFinite(ch) ? ch : 0));
            it.base = Math.max(ig.vdec(), cst.facts.borderBox ? b : b + ig.vdec());
        } else {
            // 高さを見るのは flex-basis: auto だけ（content・基準の無い % は内容から。CSS Flexbox §9.2 3.E）
            it.base = CssLength.isAutoOrUndeclared(fb) && !Float.isNaN(specH) ? specH : content;
        }
        it.maxMain = BoxGeometry.definite(cst, LogicalBox.maxHeight(cst, s.writingMode()), ch) ? ig.clampHeight(cst, Float.MAX_VALUE, ch, s) : Float.MAX_VALUE;
        if (minDefinite) {
            it.minMain = ig.clampHeight(cst, 0, ch, s);
        } else if (overflowVisible(cst)) {
            float m = Float.isNaN(specH) ? content : Math.min(content, specH);
            it.minMain = Math.max(ig.vdec(), Math.min(m, it.maxMain));
        } else {
            it.minMain = ig.vdec();
        }
    }

    // ---- 2. 行と柔軟な長さ ----

    /** 柔軟な長さの解決（CSS Flexbox §9.7。凍結を繰り返し、min/max の違反を解く）。結果は {@code target}。 */
    static void resolveFlexible(List<FlexItem> line, float avail, float gapW) {
        float gaps = gapW * Math.max(0, line.size() - 1);
        float used = gaps;
        for (FlexItem it : line) used += it.hyp + it.outerMain();
        boolean growing = used < avail;
        float initialFree = avail - gaps;
        for (FlexItem it : line) {
            initialFree -= it.outerMain() + it.base;
            float factor = growing ? it.grow : it.shrink;
            it.frozen = factor == 0 || (growing ? it.base > it.hyp : it.base < it.hyp);
            it.target = it.frozen ? it.hyp : it.base;
        }
        for (int iter = 0; iter <= line.size(); iter++) {
            float free = avail - gaps, sumGrow = 0, sumScaled = 0;
            boolean anyOpen = false;
            for (FlexItem it : line) {
                free -= it.outerMain() + (it.frozen ? it.target : it.base);
                if (!it.frozen) {
                    anyOpen = true;
                    sumGrow += it.grow;
                    sumScaled += it.shrink * it.base;
                }
            }
            if (!anyOpen) break;
            if (growing && sumGrow < 1) free = Math.min(free, initialFree * sumGrow);
            float violation = 0;
            for (FlexItem it : line) {
                if (it.frozen) continue;
                float t = it.base;
                if (growing && sumGrow > 0) t += free * it.grow / sumGrow;
                else if (!growing && sumScaled > 0) t += free * it.shrink * it.base / sumScaled;
                float c = clamp(t, it.minMain, it.maxMain);
                violation += c - t;
                it.raw = t;
                it.target = c;
            }
            for (FlexItem it : line) { // 違反の総和の向きで凍結する（0 なら全部、正なら min 違反、負なら max 違反）
                if (it.frozen) continue;
                if (violation == 0 || (violation > 0 && it.target > it.raw) || (violation < 0 && it.target < it.raw)) it.frozen = true;
            }
        }
        for (FlexItem it : line) it.target = LayoutUnit.snap(it.target);
    }

    void resolveFlexible(List<FlexItem> line, float avail) {
        resolveFlexible(line, avail, mainGap);
    }

    // ---- 3. 測る・行の交差軸 ----

    /** 解いた主軸の大きさで測る（row: 幅を確定し高さは内容から／column: 幅と高さを確定）。 */
    void measureMain(FlexItem it) {
        if (row) {
            it.frag = cache.layout(it.box, itemSpace(it, it.target, Float.NaN, 0), it.slots, s);
        } else if (it.frag == null || it.target != it.frag.height) {
            // 内容の高さのままなら pass 1 の断片を使う（高さが不定の column の項目の高さは、指定があっても子の % の基準として
            // 確定しない。WPT percentage-heights-017）
            it.frag = cache.layout(it.box, itemSpace(it, it.crossW, it.target, 0), it.slots, s);
        }
    }

    /**
     * 行（の一部）の交差軸の大きさの部品 {ベースラインで揃えない項目の最大, ベースラインより上の最大, 下の最大}。ベースラインで揃える項目（row のみ）は
     * 上と下を別に数え、行の交差軸の大きさは {@code max(最大, 上 + 下)}、ベースラインは上の最大（部品は区画ごとに数えて足し合わせられる）。
     * 答えは作業域で、次に呼ぶまでに読む。
     */
    float[] crossParts(List<FlexItem> line) {
        float cross = 0, above = 0, below = 0;
        for (FlexItem it : line) {
            float outer = it.outerCross(row);
            if (row && it.align == Alignment.BASELINE && !it.autoCross()) {
                float b = it.mCS + Baselines.item(it.frag, central);
                it.baseline = b;
                above = Math.max(above, b);
                below = Math.max(below, outer - b);
            } else {
                cross = Math.max(cross, outer);
            }
        }
        parts[0] = cross;
        parts[1] = above;
        parts[2] = below;
        return parts;
    }

    /**
     * 折り返す容器の {@code n} 行の揃え（{@code align-content}）{行ごとに足す大きさ, 行の間に配る余り}: 行の自然な大きさと間隔の和 {@code used} と内容の
     * 交差軸の大きさから。{@code wrap-reverse} の裏返しは置く側（{@link FlexSegment}）が行う。
     */
    FreeSpace[] contentAlign(int n, float used, float innerCross) {
        FlexGridStyle fg = st.flexGrid;
        Alignment ac = fg.alignContent == null ? Alignment.NORMAL : fg.alignContent;
        float free = innerCross - used;
        if (n == 0) return new FreeSpace[]{FreeSpace.NONE, FreeSpace.NONE};
        if ((ac == Alignment.NORMAL || ac == Alignment.STRETCH) && free > 0) return new FreeSpace[]{FreeSpace.into(free, n, wrapReverse), FreeSpace.NONE};
        if (free < -0.01f && fg.alignContentOverflow == io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.SAFE) ac = Alignment.START;
        // wrap-reverse は交差軸の始点が下（右）。start / end は書字方向の向きなので、下の裏返しと打ち消すよう入れ替える
        if (wrapReverse) ac = ac == Alignment.START ? Alignment.END : ac == Alignment.END ? Alignment.START : ac;
        return new FreeSpace[]{FreeSpace.NONE, FreeSpace.between(ac, free, n, wrapReverse)};
    }

    // ---- 4. stretch と位置 ----

    /** {@code align-self: stretch} で交差軸の大きさが auto の項目を、行の交差軸の大きさで測り直す（§9.4 の 11）。 */
    void stretch(List<FlexItem> line, float cross) {
        for (FlexItem it : line) {
            if (it.align != Alignment.STRETCH || it.autoCross()) continue;
            Style cst = it.box.style;
            if (row) {
                if (BoxGeometry.definite(cst, LogicalBox.height(cst, s.writingMode()), ch)) continue;
                float t = LayoutUnit.snap(it.g.clampHeight(cst, Math.max(0, cross - it.mCS - it.mCE), ch, s));
                if (t != it.frag.height) it.frag = cache.layout(it.box, itemSpace(it, it.target, t, 0), it.slots, s);
            } else {
                if (BoxGeometry.definite(cst, LogicalBox.width(cst, s.writingMode()), cw) || !CssLength.isAutoOrUndeclared(LogicalBox.width(cst, s.writingMode()))) continue;
                float t = LayoutUnit.snap(it.g.clampWidth(cst, Math.max(0, cross - it.mCS - it.mCE), cw, s));
                if (t != it.crossW) {
                    it.crossW = t;
                    it.frag = cache.layout(it.box, itemSpace(it, t, it.target, 0), it.slots, s);
                }
            }
        }
    }

    /**
     * 主軸の余りの配り方: auto 余白があれば正の余りを先に吸い（§8.1。{@code autos} 個へ等しく足す）、無ければ {@code n} 個の項目の間に
     * {@code justify-content}。{@code used} は項目の主軸の大きさ・余白・間隔の和。どちらかは auto 余白の数で分かる。
     */
    FreeSpace mainSpacing(float used, int autos, int n, float innerMain) {
        float free = innerMain - used;
        if (autos > 0) return FreeSpace.into(free, autos, reverse);
        FlexGridStyle fg = st.flexGrid;
        Alignment jc = fg.justifyContent == null ? Alignment.NORMAL : fg.justifyContent;
        if (free < -0.01f && fg.justifyContentOverflow == io.github.bulixengine.core.l2_document.css.keyword_types.OverflowPosition.SAFE) jc = Alignment.START;
        return FreeSpace.between(flexRelative(jc), free, n, reverse);
    }

    /** 行の項目の主軸の大きさ・余白・間隔の和と auto 余白の数（{@link #mainSpacing} の入力）。 */
    float used(List<FlexItem> line) {
        float used = mainGap * Math.max(0, line.size() - 1);
        for (FlexItem it : line) used += it.mainSize(row) + it.outerMain();
        return used;
    }

    static int autos(List<FlexItem> line) {
        int autos = 0;
        for (FlexItem it : line) {
            if (it.autoMS) autos++;
            if (it.autoME) autos++;
        }
        return autos;
    }

    /**
     * 主軸の位置: 余りを除いた位置 {@code pos} から間隔だけ空けて並べ、{@code first} 番目からの余り {@code spare} を足す（番号は {@code autoMargins} なら
     * auto 余白、でなければ項目で数える）。{@code *-reverse} は {@code anchor}（内容の主軸の終わり。区画の中の位置で置くときは 0）から裏返す。
     */
    void placeMain(List<FlexItem> line, float pos, FreeSpace spare, boolean autoMargins, int first, float anchor) {
        int k = first;
        boolean endFirst = row && rtl ? !reverse : reverse; // 主軸の始まりの側にあるのは、物理の終わり（右・下）の余白か
        for (FlexItem it : line) {
            float at = pos + spare.before(k), lead = 0, trail = 0; // 主軸の始まりの側・終わりの側の auto 余白
            if (autoMargins) {
                if (endFirst ? it.autoME : it.autoMS) lead = -spare.before(k) + spare.before(++k);
                if (endFirst ? it.autoMS : it.autoME) trail = -spare.before(k) + spare.before(++k);
            } else {
                k++;
            }
            if (it.autoMS) it.mMS = 0;
            if (it.autoME) it.mME = 0;
            float fixed = it.mainSize(row) + it.outerMain();
            if (it.autoMS) it.mMS = endFirst ? trail : lead;
            if (it.autoME) it.mME = endFirst ? lead : trail;
            it.mainPos = (reverse ? anchor - at - fixed - lead - trail : at) + it.mMS; // 余白の箱の主軸の始点（物理の左・上）から
            pos += fixed + mainGap;
        }
    }

    /**
     * {@code justify-content} を主軸の向きの語へ寄せる。{@code start} / {@code end} は書字方向・{@code left} / {@code right} は物理の
     * 向きで、{@code *-reverse} では裏返らない（主軸が逆向きなら flex-end / flex-start）。column の主軸はインライン軸と平行でないので
     * {@code left} / {@code right} は start（CSS Box Alignment 3 §6.1）。
     */
    private Alignment flexRelative(Alignment jc) {
        if (!row && (jc == Alignment.LEFT || jc == Alignment.RIGHT)) jc = Alignment.START;
        return switch (jc) {
            case START, LEFT -> reverse ? Alignment.FLEX_END : Alignment.FLEX_START;
            case END, RIGHT -> reverse ? Alignment.FLEX_START : Alignment.FLEX_END;
            default -> jc;
        };
    }

    /** 交差軸の位置: auto 余白が余りを先に吸い、無ければ {@code align-self}。{@code wrap-reverse} は flex 相対の揃えを裏返す。 */
    void placeCross(FlexItem it, float lineStart, float cross, float lineBase) {
        float outer = it.outerCross(row);
        if (it.autoCross()) {
            float free = Math.max(0, cross - outer);
            if (it.autoCS) it.mCS = it.autoCE ? LayoutUnit.share(free, 2) : free;
            if (it.autoCE) it.mCE = it.autoCS ? free - it.mCS : free;
            it.crossPos = lineStart + it.mCS;
            return;
        }
        float off = switch (it.align) {
            case CENTER -> LayoutUnit.share(cross - outer, 2);
            case FLEX_END, END, SELF_END -> cross - outer;
            case BASELINE -> row ? lineBase - it.baseline : 0;
            default -> 0;
        };
        // column の baseline は交差軸（横）にベースラインを持たないので safe self-start（CSS Box Alignment 3 §9.3）: wrap-reverse で
        // 裏返さない（旧 FlexLayoutEngine と同じ）
        boolean flexRel = it.align == Alignment.FLEX_START || it.align == Alignment.FLEX_END || it.align == Alignment.STRETCH;
        if (wrapReverse && flexRel) off = cross - outer - off;
        it.crossPos = lineStart + off + it.mCS;
    }

    /** 項目の最初のベースライン（内容ボックスの上端から。容器のベースライン §8.5 の候補）。 */
    float itemBaseline(FlexItem it) {
        float y = row ? it.crossPos : it.mainPos;
        return y + Baselines.item(it.frag, central);
    }

    /** {@code direction: rtl} ではインライン軸の始点が右。左から組んだ位置を内容ボックスの中で左右に裏返す（x のみ）。 */
    void mirror(List<FlexItem> items) {
        if (!rtl) return;
        for (FlexItem it : items) {
            float w = it.frag.width;
            if (row) it.mainPos = cw - it.mainPos - w + it.mMS - it.mME;
            else it.crossPos = cw - it.crossPos - w + it.mCS - it.mCE;
        }
    }

    // ---- 共通 ----

    private ConstraintSpace itemSpace(FlexItem it, float fixedW, float fixedH, int extra) {
        return s.childSpace(it.box, cw, fixedW, fixedH, ch, ConstraintSpace.FORMATTING_ROOT | extra); // 容器の確定した内容の高さ
    }

    /**
     * 項目の内容の内在サイズの文脈（容器の確定した内容の高さ。BX-320。項目に効かなければ記憶の鍵で捨てる {@link MinMaxContext#forBox}）。
     */
    private MinMaxContext itemContext(FlexItem it) {
        return MinMaxContext.of(ch, stretchedCross(it));
    }

    /**
     * 1 行の row の容器の確定した高さへ伸ばす項目の、伸ばした高さ（border-box。当たらなければ NaN）: 基準の大きさを決める前から確定した
     * 交差軸の大きさとして扱う（CSS Flexbox §9.8 1。直交する項目の行の長さはこれで決まる。BX-307）。
     */
    private float stretchedCross(FlexItem it) {
        if (!row || wrap || Float.isNaN(ch) || it.align != Alignment.STRETCH || it.autoCS || it.autoCE) return Float.NaN;
        if (!Float.isNaN(it.g.specifiedHeight(it.box.style, ch, s))) return Float.NaN;
        return it.g.clampHeight(it.box.style, Math.max(0, ch - it.mCS - it.mCE), ch, s);
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** {@code flex-basis} が確定した長さか（{@code auto} / {@code content} / 内在サイズの語 / 基準の無い % でない）。 */
    static boolean basisDefinite(Style st, long v, float base) {
        if (!CssLength.isDeclared(v) || CssLength.isKeyword(v)) return false;
        if (CssLength.isCalc(v) && CssLength.isIntrinsicSize(v, st.flexGrid.exprs)) return false;
        return !CssLength.hasPercent(v, st.flexGrid.exprs) || Float.isFinite(base);
    }

    public static boolean overflowVisible(Style st) {
        return st.facts.overflowVisible();
    }

    /** 1 つだけの項目として揃えたときの主軸の位置の割合（abspos の子の静的位置。§4.1）。 */
    float staticMainFactor() {
        Alignment jc = st.flexGrid.justifyContent == null ? Alignment.NORMAL : st.flexGrid.justifyContent;
        jc = switch (jc) {
            case SPACE_BETWEEN -> Alignment.FLEX_START;
            case SPACE_AROUND, SPACE_EVENLY -> Alignment.CENTER;
            default -> jc;
        };
        float d = switch (flexRelative(jc)) {
            case CENTER -> 0.5f;
            case END, FLEX_END, SELF_END -> 1;
            default -> 0;
        };
        float f = reverse ? 1 - d : d;
        return row && rtl ? 1 - f : f;
    }

    /** abspos の子を 1 つだけの項目として揃えたときの交差軸の位置の割合。 */
    float staticCrossFactor(BoxNode child) {
        Alignment a = child.style.flexGrid.alignSelf;
        if (a == null || a == Alignment.AUTO) a = st.flexGrid.alignItems;
        float f = switch (a == null ? Alignment.NORMAL : a) {
            case CENTER -> 0.5f;
            case END, SELF_END, FLEX_END -> 1;
            default -> 0;
        };
        boolean flexRel = a == Alignment.FLEX_START || a == Alignment.FLEX_END || a == Alignment.STRETCH || a == Alignment.NORMAL
                || a == Alignment.AUTO || a == null;
        if (wrapReverse && flexRel) f = 1 - f;
        return !row && rtl ? 1 - f : f;
    }

    static boolean isCollapsed(BoxNode b) {
        return b.style.inherited.visibility == io.github.bulixengine.core.l2_document.css.keyword_types.Visibility.COLLAPSE;
    }

    static boolean borderBox(Style st) {
        return st.box.boxSizing == CssKeywords.BoxSizing.BORDER_BOX;
    }

    /**
     * 表の断片のキャプションの外側の高さの和（余白を含む）。表の {@code height} は表の格子の箱に掛かり、親が外枠の箱の大きさを決めるとき
     * （column flex の基準の大きさ）はこれを足す。親が決めた高さ（{@link ConstraintSpace#fixedHeight}）はキャプションを含む外枠の高さ。
     */
    private static float captionExtent(LayoutFragment table) {
        if (table.flow == null || table.box == null || !table.box.kind.tableContainer()) return 0;
        float sum = 0;
        for (LayoutFragment f : table.flow.chunks[0].frags) { // キャプションは最初の塊にだけ並ぶ
            if (f.box == null || f.box.kind != BoxKind.TABLE_CAPTION) continue;
            sum += f.outerHeight();
        }
        return sum;
    }
}
