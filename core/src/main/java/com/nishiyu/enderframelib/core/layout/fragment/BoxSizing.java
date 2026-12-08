package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

/**
 * 共通のサイジング核（M8-1。計画書 §3.4）。整形コンテキストの種類（ブロック・flex・グリッド・表・置換要素・直交フロー）に依らない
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
 *   <li>親の内在サイズへの寄与（{@link #contribution}・{@link #outerContribution}）: 内容の内在サイズ（{@link LayoutCache#minMax}）を
 *       指定の幅・{@code aspect-ratio}・{@code min/max-width} で挟み、余白を足す。</li>
 * </ul>
 *
 * <p>状態を持たない関数だけで、記憶は {@link LayoutCache} の 1 層メモ（{@code (BoxNode ==, MinMaxContext)}）だけを通る。</p>
 */
final class BoxSizing {
    private BoxSizing() { }

    /** 箱の幅と左の余白（border-box・丸め済み）。 */
    record Inline(float width, float marginLeft) { }

    /**
     * ブロック寸法: {@code fixed} は確定した border-box の高さ（親が決めた・指定の高さ。auto なら NaN）、{@code ratio} は高さが auto のとき
     * 幅を {@code aspect-ratio} で移した高さ（中身がそれより高ければ伸びる。自動の最小サイズ。無ければ NaN）。
     */
    record Block(float fixed, float ratio) {
        boolean auto() { return Float.isNaN(fixed); }

        /** 子の % の高さの基準・確定した内容の高さ（{@code fixed} か {@code ratio} から縁と {@code spill} を引く。どちらも無ければ NaN）。 */
        float contentHeight(BoxGeometry g, float spill) {
            float h = !Float.isNaN(ratio) ? ratio : fixed;
            return Float.isNaN(h) ? Float.NaN : Math.max(0, h - g.vdec() - spill);
        }
    }

    // ---- 幅

    /**
     * 流れの中のブロック水準の箱（ブロック・flex・グリッドの容器）の幅と左の余白。{@code space.fixedWidth} があればそれ（余白は指定のまま）。
     * 文字の節は {@code aspect-ratio} を持たない。
     */
    static Inline inFlowWidth(BoxNode node, ConstraintSpace space, BoxGeometry g, LayoutSession s) {
        if (!Float.isNaN(space.fixedWidth)) return new Inline(LayoutUnit.snap(space.fixedWidth), LayoutUnit.snap(g.mL));
        Style st = node.style;
        float cbw = space.availableWidth, avail = cbw - g.mL - g.mR;
        float spec = g.specifiedWidth(node, cbw, avail, MinMaxContext.of(space.percentHeightBase), s);
        if (Float.isNaN(spec) && node.kind != BoxKind.TEXT) { // aspect-ratio: 確定した高さから幅を決める
            float hd = !Float.isNaN(space.fixedHeight) ? space.fixedHeight : g.specifiedHeight(st, space.percentHeightBase, s);
            if (!Float.isNaN(hd)) spec = g.ratioWidth(st, g.clampHeight(st, hd, space.percentHeightBase, s), cbw, s);
        }
        float w = g.clampWidth(st, Float.isNaN(spec) ? Math.max(0, avail) : spec, cbw, s);
        return new Inline(LayoutUnit.snap(w), LayoutUnit.snap(marginLeft(g, cbw, w, space.containerRtl())));
    }

    /**
     * 流れの中のブロック水準の箱の左の余白（CSS 2.2 §10.3.3）: 両側が auto なら余りを等分、片側なら余りをその側へ。どちらも auto でなく
     * 決まりすぎなら、包含ブロックが rtl のとき左の余白を捨てる（右の余白を残して右に寄せる）。負の余りは 0 で止める。
     */
    static float marginLeft(BoxGeometry g, float cbw, float w, boolean containerRtl) {
        if (g.autoML && g.autoMR) return Math.max(0, (cbw - w) / 2f);
        if (g.autoML) return Math.max(0, cbw - w - g.mR);
        if (!g.autoMR && containerRtl) return Math.max(g.mL, cbw - w - g.mR);
        return g.mL;
    }

    /** 縮小して合わせた幅 {@code min(max(min-content, avail), max-content)}（{@code mm} は内容の内在サイズ。丸めも挟みもしない）。 */
    static float shrinkToFit(MinMaxSizes mm, float avail) {
        return Math.min(Math.max(mm.min, avail), mm.max);
    }

    /**
     * 親が縮小して合わせる箱（float・インラインブロック・legend）の幅（border-box・丸め済み）: 指定の幅（内在サイズの語を含む）、無ければ
     * 縮小して合わせた幅を {@code min/max-width} で挟む。{@code avail} は余白を引いた使える幅、{@code ctx} はレイアウトが同じ箱に渡す
     * % の高さの基準（{@link MinMaxContext#availableBlockSize}）と親が決めた高さ（{@link MinMaxContext#blockSize}）。直交フローの根の行の
     * 長さが整形と同じになる。
     */
    static float fitContentWidth(BoxNode box, BoxGeometry g, float cbw, float avail, MinMaxContext ctx, LayoutSession s) {
        float w = g.specifiedWidth(box, cbw, avail, ctx, s);
        if (Float.isNaN(w)) w = shrinkToFit(s.cache().minMax(box, ctx, s), avail);
        return LayoutUnit.snap(g.clampWidth(box.style, Math.max(0, w), cbw, s));
    }

    /**
     * 親が並べる項目（グリッドの項目・column flex の項目）の幅が auto のとき: 伸ばすなら使える幅いっぱい、それ以外は縮小して合わせた幅を
     * {@code min/max-width} で挟む（丸め済み）。{@code pctBase} はレイアウトが同じ項目に渡す % の高さの基準。
     */
    static float itemWidth(BoxNode box, BoxGeometry g, float cbw, float avail, boolean stretch, float pctBase, LayoutSession s) {
        float w = stretch ? avail : shrinkToFit(s.cache().minMax(box, MinMaxContext.of(pctBase), s), avail);
        return LayoutUnit.snap(g.clampWidth(box.style, w, cbw, s));
    }

    // ---- 高さ

    /**
     * 箱のブロック寸法の入力: 親が決めた高さ、内容だけを測る pass 1（{@link ConstraintSpace#CONTENT_BLOCK_SIZE}）なら auto、それ以外は
     * 指定の高さ。{@code ratio} が真なら、高さが auto のとき幅 {@code w} を {@code aspect-ratio} で移した高さも求める。
     */
    static Block blockSize(BoxNode node, ConstraintSpace space, BoxGeometry g, float w, boolean ratio, LayoutSession s) {
        Style st = node.style;
        float fixed = !Float.isNaN(space.fixedHeight) ? space.fixedHeight
                : space.contentBlockSize() ? Float.NaN : g.specifiedHeight(st, space.percentHeightBase, s);
        float r = ratio && node.kind != BoxKind.TEXT ? BoxGeometry.aspectRatio(st, s) : Float.NaN;
        return new Block(fixed, Float.isNaN(fixed) && r > 0 ? g.heightFromWidth(st, r, w) : Float.NaN);
    }

    /**
     * 箱の高さ（border-box・丸め済み）: 確定した高さ、無ければ内容の高さ {@code contentBorderH}（縁を含む）。比で決めた高さを下回らず、
     * 親が高さを決めた・内容だけを測る pass 1 でなければ {@code min/max-height} で挟む。
     */
    static float finishHeight(BoxNode node, ConstraintSpace space, BoxGeometry g, Block b, float contentBorderH, LayoutSession s) {
        float h = b.auto() ? contentBorderH : b.fixed();
        // 表のセルの height は最小（中身が高ければ行ごと伸びる。CSS 2.2 §17.5.3。M8-4 ⑤で <td height> のヒントが表に出した）
        if (node.kind == BoxKind.TABLE_CELL && Float.isNaN(space.fixedHeight)) h = Math.max(h, contentBorderH);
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
    static MinMaxSizes contribution(BoxNode box, MinMaxContext ctx, LayoutSession s) {
        Style st = box.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        return g.contribution(st, s.cache().minMax(box, ctx, s), ctx.blockSize, s);
    }

    /** {@link #contribution} に左右の確定した余白（% と auto は 0）を足した寄与。 */
    static MinMaxSizes outerContribution(BoxNode box, MinMaxContext ctx, LayoutSession s) {
        MinMaxSizes m = contribution(box, ctx, s);
        float margins = inlineMargins(box.style, s);
        return margins == 0 ? m : new MinMaxSizes(m.min + margins, m.max + margins);
    }

    /** 左右の確定した余白の和（内在サイズへ足す。% と auto は 0）。 */
    static float inlineMargins(Style st, LayoutSession s) {
        int wm = s.writingMode();
        return fixedMargin(st, LogicalBox.margin(st, LogicalBox.LEFT, wm), s) + fixedMargin(st, LogicalBox.margin(st, LogicalBox.RIGHT, wm), s);
    }

    /** 内在サイズへ足す余白（% と auto は 0）。 */
    static float fixedMargin(Style st, long v, LayoutSession s) {
        return CssLength.hasPercent(v, st.box.exprs) ? 0 : BoxGeometry.len(st, v, Float.NaN, s);
    }
}
