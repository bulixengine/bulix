package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

/**
 * 共通のサイジング核（BX-320。計画書 §3.4）。整形コンテキストの種類（ブロック・flex・グリッド・表・置換要素・直交フロー）に依らない
 * 箱の大きさの決め方を 1 か所に置く。以前は各エンジンが同じ式を写して持ち、写しごとに少しずつ違っていた（flex・グリッドの容器は
 * {@code aspect-ratio} と rtl の決まりすぎた余白を無視し、表は自分の {@code min/max-width} の挟み方を持った）。
 *
 * <ul>
 *   <li>流れの中のブロック水準の箱の幅（{@link #inFlowWidth}）: 親が決めた幅・指定の幅（内在サイズの語を含む）・確定した高さを
 *       {@code aspect-ratio} で移した幅・使える幅いっぱい（stretch）の順で決め、{@code min/max-width} で挟む（CSS 2.2 §10.3.3・
 *       CSS Sizing 4 §5.1）。</li>
 *   <li>左の余白（{@link #marginLeft}）: auto の余白へ余りを配り、決まりすぎなら包含ブロックの向きの終わりの側の余白を捨てる。</li>
 *   <li>縮小して合わせる幅（{@link #fitContentWidth}・{@link #shrinkToFit}）: {@code min(max(min-content, 使える幅), max-content)}
 *       （float・インラインブロック・位置指定の箱・legend・flex と grid の項目。CSS 2.2 §10.3.5）。</li>
 *   <li>ブロック寸法（{@link #blockSize}・{@link #finishHeight}）: 親が決めた高さ・指定の高さ・幅を {@code aspect-ratio} で移した高さ、
 *       内容の高さを {@code min/max-height} で挟む（親が高さを決めた・内容だけを測る pass 1 では挟まない）。</li>
 *   <li>親の内在サイズへの寄与（{@link #contribution}・{@link #outerContribution}）: 内容の内在サイズ（{@link SizingContext#minMax}）を
 *       指定の幅・{@code aspect-ratio}・{@code min/max-width} で挟み、余白を足す。</li>
 * </ul>
 *
 * <p>状態を持たない関数だけで、記憶は {@code LayoutCache} の 1 層メモ（{@code (BoxNode ==, MinMaxContext)}）だけを通る。</p>
 */
public final class BoxSizing {
    private BoxSizing() { }

    /** 箱の幅と左の余白（border-box・丸め済み）。 */
    public record Inline(float width, float marginLeft) { }

    /**
     * ブロック寸法: {@code fixed} は確定した border-box の高さ（親が決めた・指定の高さ。auto なら NaN）、{@code ratio} は高さが auto のとき
     * 幅を {@code aspect-ratio} で移した高さ（中身がそれより高ければ伸びる。自動の最小サイズ。無ければ NaN）。
     */
    public record Block(float fixed, float ratio) {
        public boolean auto() { return Float.isNaN(fixed); }

        /** 子の % の高さの基準・確定した内容の高さ（{@code fixed} か {@code ratio} から縁と {@code spill} を引く。どちらも無ければ NaN）。 */
        public float contentHeight(BoxGeometry g, float spill) {
            float h = !Float.isNaN(ratio) ? ratio : fixed;
            return Float.isNaN(h) ? Float.NaN : Math.max(0, h - g.vdec() - spill);
        }
    }

    // ---- 幅

    /**
     * 流れの中のブロック水準の箱（ブロック・flex・グリッドの容器）の幅と左の余白。{@code space.fixedWidth} があればそれ（余白は指定のまま）。
     * 文字の節は {@code aspect-ratio} を持たない。
     */
    public static Inline inFlowWidth(BoxNode node, ConstraintSpace space, BoxGeometry g, SizingContext s) {
        if (!Float.isNaN(space.fixedWidth)) return new Inline(LayoutUnit.snap(space.fixedWidth), LayoutUnit.snap(g.mL));
        float cbw = space.availableWidth, spec = decidedWidth(node, space, g, s);
        float w = g.clampWidth(node.style, Float.isNaN(spec) ? Math.max(0, cbw - g.mL - g.mR) : spec, cbw, s);
        return new Inline(LayoutUnit.snap(w), LayoutUnit.snap(marginLeft(g, cbw, w, space.containerRtl())));
    }

    /** 流れの中のブロック水準の箱の、使える幅に依らず決まる幅（指定の幅か、{@code aspect-ratio} と確定した高さ。挟む前）。無ければ NaN。 */
    public static float decidedWidth(BoxNode node, ConstraintSpace space, BoxGeometry g, SizingContext s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        float spec = g.specifiedWidth(node, cbw, cbw - g.mL - g.mR, MinMaxContext.of(space.percentHeightBase), s);
        if (!Float.isNaN(spec) || !ratioApplies(node)) return spec;
        float hd = !Float.isNaN(space.fixedHeight) ? space.fixedHeight : g.specifiedHeight(st, space.percentHeightBase, s);
        return Float.isNaN(hd) ? Float.NaN : g.ratioWidth(st, g.clampHeight(st, hd, space.percentHeightBase, s), cbw, s);
    }

    /**
     * 流れの中のブロック水準の箱の左の余白（CSS 2.2 §10.3.3）: 両側が auto なら余りを等分、片側なら余りをその側へ。どちらも auto でなく
     * 決まりすぎなら、包含ブロックが rtl のとき左の余白を捨てる（右の余白を残して右に寄せる）。負の余りは 0 で止める。
     */
    public static float marginLeft(BoxGeometry g, float cbw, float w, boolean containerRtl) {
        if (g.autoML && g.autoMR) return Math.max(0, LayoutUnit.share(cbw - w, 2));
        if (g.autoML) return Math.max(0, cbw - w - g.mR);
        if (!g.autoMR && containerRtl) return Math.max(g.mL, cbw - w - g.mR);
        return g.mL;
    }

    /** 縮小して合わせた幅 {@code min(max(min-content, avail), max-content)}（{@code mm} は内容の内在サイズ。丸めも挟みもしない）。 */
    public static float shrinkToFit(MinMaxSizes mm, float avail) {
        return Math.min(Math.max(mm.min, avail), mm.max);
    }

    /**
     * 親が縮小して合わせる箱（float・インラインブロック・legend）の幅（border-box・丸め済み）: 指定の幅（内在サイズの語を含む）、無ければ
     * 縮小して合わせた幅を {@code min/max-width} で挟む。{@code avail} は余白を引いた使える幅、{@code ctx} はレイアウトが同じ箱に渡す
     * % の高さの基準（{@link MinMaxContext#availableBlockSize}）と親が決めた高さ（{@link MinMaxContext#blockSize}）。直交フローの根の行の
     * 長さが整形と同じになる。
     */
    public static float fitContentWidth(BoxNode box, BoxGeometry g, float cbw, float avail, MinMaxContext ctx, SizingContext s) {
        float w = g.specifiedWidth(box, cbw, avail, ctx, s);
        if (Float.isNaN(w)) w = shrinkToFit(s.minMax(box, ctx), avail);
        return LayoutUnit.snap(g.clampWidth(box.style, Math.max(0, w), cbw, s));
    }

    /**
     * 親が並べる項目（グリッドの項目・column flex の項目）の幅が auto のとき: 伸ばすなら使える幅いっぱい、それ以外は縮小して合わせた幅を
     * {@code min/max-width} で挟む（丸め済み）。{@code pctBase} はレイアウトが同じ項目に渡す % の高さの基準。
     */
    public static float itemWidth(BoxNode box, BoxGeometry g, float cbw, float avail, boolean stretch, float pctBase, SizingContext s) {
        float w = stretch ? avail : shrinkToFit(s.minMax(box, MinMaxContext.of(pctBase)), avail);
        return LayoutUnit.snap(g.clampWidth(box.style, w, cbw, s));
    }

    // ---- 流れの外の箱（CSS 2.2 §10.3.7・§10.6.4。位置指定とアンカー配置が同じ式を通る。BX-326 ④）

    /**
     * 流れの外の箱の幅（border-box・丸め済み）: 指定の幅（内在サイズの語を含む。{@code specified} が偽なら見ない: 候補が
     * {@code anchor-size()} で書き換えた）、無ければ左右の inset {@code l}・{@code r}（NaN は auto）が両方決まっていれば間いっぱい、それ以外は
     * 縮小して合わせた幅を {@code min/max-width} で挟む。{@code cbW} は包含ブロックの幅、{@code ctx} は内容の内在サイズの文脈。
     */
    public static float absoluteWidth(BoxNode box, BoxGeometry g, float cbW, float l, float r, boolean specified, MinMaxContext ctx, SizingContext s) {
        float avail = cbW - (Float.isNaN(l) ? 0 : l) - (Float.isNaN(r) ? 0 : r) - g.mL - g.mR;
        float w = specified ? g.specifiedWidth(box, cbW, avail, ctx, s) : Float.NaN;
        if (Float.isNaN(w)) w = !Float.isNaN(l) && !Float.isNaN(r) ? avail : shrinkToFit(s.minMax(box, ctx), avail);
        return LayoutUnit.snap(g.clampWidth(box.style, Math.max(0, w), cbW, s));
    }

    /** 左右の inset が両方決まり、幅が auto（内在サイズの語でもない）で間いっぱいになる流れの外の箱か（{@link #absoluteWidth}）。 */
    public static boolean widthFromInsets(BoxNode box, BoxGeometry g, float cbW, float l, float r, MinMaxContext ctx, SizingContext s) {
        if (Float.isNaN(l) || Float.isNaN(r)) return false;
        return Float.isNaN(g.specifiedWidth(box, cbW, cbW - l - r - g.mL - g.mR, ctx, s));
    }

    /**
     * 流れの外の箱の高さ（border-box・丸め済み。内容の高さで決まるなら NaN）: 指定の高さ（{@code specified} が偽なら見ない）、無ければ上下の
     * inset {@code t}・{@code b} が両方決まっていれば間いっぱい（内在サイズの語は内容の高さ: 上下の auto の余白で中央へ寄る）を
     * {@code min/max-height} で挟む。{@code cbH} は包含ブロックの高さ（% の基準）。
     */
    public static float absoluteHeight(BoxNode box, BoxGeometry g, float cbH, float t, float b, boolean specified, SizingContext s) {
        Style st = box.style;
        float h = specified ? g.specifiedHeight(st, cbH, s) : Float.NaN;
        if (Float.isNaN(h) && heightFromInsets(box, t, b, s)) h = Math.max(0, cbH - t - b - g.mT - g.mB);
        return Float.isNaN(h) ? Float.NaN : LayoutUnit.snap(g.clampHeight(st, h, cbH, s));
    }

    /**
     * 上下の inset が両方決まり、高さが内在サイズの語でない（auto なら間いっぱいになる）か。{@code auto} も語として詰めてあるので、宣言した
     * {@code height: auto} を内在サイズの語と取り違えない（以前は宣言のある auto の箱が内容の高さになっていた。BX-344）。置換要素の auto の
     * 高さは自然な高さで、間いっぱいにならない（CSS 2.2 §10.6.5）。
     */
    public static boolean heightFromInsets(BoxNode box, float t, float b, SizingContext s) {
        long h = LogicalBox.height(box.style, s.writingMode());
        return !Float.isNaN(t) && !Float.isNaN(b) && box.replaced() == null && !(CssLength.isKeyword(h) && !CssLength.isAuto(h));
    }

    /**
     * 流れの外の箱の始まりの側の余白（CSS 2.2 §10.3.7・§10.6.4。Blink の {@code ComputeAbsoluteMargins} と同じ）: {@code free} は inset で
     * 縮めた包含ブロックから箱を引いた余り（余白を含めない）。両方 auto なら等分（インラインの軸で余りが負なら始まりの側を 0 にし、終わりの側が
     * 負を持つ）、片方だけ auto ならその側が余りから他方を引いた分（負もあり得る）、どちらも auto でなければ指定のまま（終わりの側を捨てる）。
     * インラインの軸で包含ブロックの {@code direction} が rtl（{@code rtl}）なら左右を入れ替える: 余りが負の等分は終わりの側を 0 にし、
     * どちらも auto でなければ始まりの側（{@code left}）を捨てる（CSS 2.2 §10.3.7。BX-344）。
     */
    public static float absoluteStartMargin(float free, float start, float end, boolean autoStart, boolean autoEnd, boolean inline, boolean rtl) {
        if (autoStart && autoEnd) return inline && free < 0 ? (rtl ? free : 0) : LayoutUnit.share(free, 2);
        if (autoStart) return free - end;
        return inline && rtl && !autoEnd ? free - end : start;
    }

    // ---- 比（CSS Sizing 4 §5.1）

    /**
     * {@code aspect-ratio} が効く箱か: 文字の節と内部の表の箱（行・行グループ・セル・列）は持たない（CSS Sizing 4 §5.1 の Applies to。
     * BX-326 ④。セルが比で伸び、表の箱が比を無視して、WPT css-sizing/aspect-ratio/table-element-001 が偶然一致していた）。
     */
    static boolean ratioApplies(BoxNode node) {
        return switch (node.kind) {
            case TEXT, TABLE_ROW_GROUP, TABLE_ROW, TABLE_CELL, TABLE_COLUMN -> false;
            default -> true;
        };
    }

    /**
     * 箱の使う比（インライン / ブロック。無ければ NaN）: {@code aspect-ratio} の比。{@code auto}（初期値）か {@code auto && <ratio>} なら
     * 内在の比 {@code natural}（置換要素の画像。無ければ NaN）を先に使う。比を掛ける箱は {@link BoxGeometry#ratioOnBorderBox}。
     */
    public static float usedRatio(Style st, float natural, SizingContext s) {
        var r = st.box.aspectRatio;
        if ((r == null || r.auto()) && natural > 0) return natural;
        return BoxGeometry.aspectRatio(st, s);
    }

    // ---- 高さ

    /**
     * 箱のブロック寸法の入力: 親が決めた高さ、内容だけを測る pass 1（{@link ConstraintSpace#CONTENT_BLOCK_SIZE}）なら auto、それ以外は
     * 指定の高さ。{@code ratio} が真なら、高さが auto のとき幅 {@code w} を {@code aspect-ratio} で移した高さも求める。
     */
    public static Block blockSize(BoxNode node, ConstraintSpace space, BoxGeometry g, float w, boolean ratio, SizingContext s) {
        Style st = node.style;
        float fixed = !Float.isNaN(space.fixedHeight) ? space.fixedHeight
                : space.contentBlockSize() ? Float.NaN : g.specifiedHeight(st, space.percentHeightBase, s);
        // 指定の高さは min/max-height で挟んだ値が確定した高さ（子の % ・グリッドの行の基準。CSS 2.2 §10.7）
        if (!Float.isNaN(fixed) && Float.isNaN(space.fixedHeight)) fixed = LayoutUnit.snap(g.clampHeight(st, fixed, space.percentHeightBase, s));
        float r = ratio && ratioApplies(node) ? BoxGeometry.aspectRatio(st, s) : Float.NaN;
        return new Block(fixed, Float.isNaN(fixed) && r > 0 ? g.heightFromWidth(st, r, w) : Float.NaN);
    }

    /**
     * 箱の高さ（border-box・丸め済み）: 確定した高さ、無ければ内容の高さ {@code contentBorderH}（縁を含む）。比で決めた高さを下回らず、
     * 親が高さを決めた・内容だけを測る pass 1 でなければ {@code min/max-height} で挟む。
     */
    public static float finishHeight(BoxNode node, ConstraintSpace space, BoxGeometry g, Block b, float contentBorderH, SizingContext s) {
        // 表のセルは中身の高さ（指定の高さは行の高さの下限として表が足す。CSS 2.2 §17.5.3。ConstraintSpace#CELL_CONTENT）
        if (space.cellContent()) return LayoutUnit.snap(contentBorderH);
        float h = b.auto() ? contentBorderH : b.fixed();
        if (!Float.isNaN(b.ratio())) h = Math.max(h, b.ratio());
        if (Float.isNaN(space.fixedHeight) && !space.contentBlockSize()) h = g.clampHeight(node.style, h, space.percentHeightBase, s);
        return LayoutUnit.snap(h);
    }

    // ---- 親の内在サイズへの寄与

    /**
     * 箱の親の内在サイズへの寄与（border-box。余白を含まない）: 内容の内在サイズを指定の幅・{@code aspect-ratio}（指定の高さか、文脈の
     * 確定したブロック寸法 {@link MinMaxContext#blockSize} を比で移す）・{@code min/max-width} で挟む。{@code ctx} の使えるブロック寸法は
     * 内容の内在サイズの文脈（直交フローの根の行の長さ）。
     */
    public static MinMaxSizes contribution(BoxNode box, MinMaxContext ctx, SizingContext s) {
        Style st = box.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        return g.contribution(st, s.minMax(box, ctx), ctx.blockSize, ctx.availableBlockSize, s);
    }

    /** {@link #contribution} に左右の確定した余白（% と auto は 0）を足した寄与。 */
    public static MinMaxSizes outerContribution(BoxNode box, MinMaxContext ctx, SizingContext s) {
        MinMaxSizes m = contribution(box, ctx, s);
        float margins = inlineMargins(box.style, s);
        return margins == 0 ? m : new MinMaxSizes(m.min + margins, m.max + margins);
    }

    /** 左右の確定した余白の和（内在サイズへ足す。% と auto は 0）。 */
    public static float inlineMargins(Style st, SizingContext s) {
        int wm = s.writingMode();
        return fixedMargin(st, LogicalBox.margin(st, LogicalBox.LEFT, wm), s) + fixedMargin(st, LogicalBox.margin(st, LogicalBox.RIGHT, wm), s);
    }

    /** 内在サイズへ足す余白（% と auto は 0）。 */
    public static float fixedMargin(Style st, long v, SizingContext s) {
        return CssLength.hasPercent(v, st.box.exprs) ? 0 : BoxGeometry.len(st, v, Float.NaN, s);
    }
}
