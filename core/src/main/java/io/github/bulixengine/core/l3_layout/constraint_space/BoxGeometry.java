package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.BoxGeomStyle;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

/**
 * 箱の縁（余白・枠線・パディング）と寸法の解決（Engine v3 BX-170）。{@link Style} の型付きフィールドだけを読む。
 * 計算の途中の値（呼び出しごとの局所の値）で、使った縁だけを断片に残す（{@link #used}）。
 *
 * <p>論理の軸（BX-307）: レイアウトの中では、組んでいる流れの書字方向（{@link SizingContext#writingMode}）の論理の辺で読む（{@link LogicalBox}。
 * {@code mT} はブロックの始め、{@code mL} は行の左の余白。幅はインラインの寸法）。</p>
 */
public final class BoxGeometry {
    public final float mT, mR, mB, mL;
    public final boolean autoML, autoMR, autoMT, autoMB;
    public final float pT, pR, pB, pL, bT, bR, bB, bL;

    /** {@code cbw} は包含ブロックの幅（余白・パディングの % の基準）。 */
    public BoxGeometry(Style st, float cbw, SizingContext s) {
        this(st, cbw, null, s);
    }

    /**
     * {@code space} が枠線を重ねる表のセルの使う枠線（{@link ConstraintSpace#borders}）を持てば、枠線の幅はスタイルでなくそれ
     * （BX-183。旧経路の {@code collapsedBorders}）。
     */
    public BoxGeometry(Style st, float cbw, ConstraintSpace space, SizingContext s) {
        this(st, cbw, space != null ? space.usedBorders() : null, false, s);
    }

    /**
     * 枠線の幅を {@code used}（null ならスタイル）にし、{@code noPadding} なら padding を 0 にした縁（枠線を重ねる表の外枠: 表が重ねて
     * 決めた枠線の半分を持ち、padding を持たない。CSS 2.2 §17.6.2。BX-320 で表の幅・高さの決め方を他の箱と同じ式へ寄せるため）。
     */
    public BoxGeometry(Style st, float cbw, Edges used, boolean noPadding, SizingContext s) {
        this(st, cbw, used, noPadding, s.writingMode(), s);
    }

    /** 書字方向 {@code wm} の論理の辺で読む（{@link LogicalBox}。0 なら物理の辺のまま）。 */
    private BoxGeometry(Style st, float cbw, Edges used, boolean noPadding, int wm, SizingContext s) {
        if (wm == 0) {
            BoxGeomStyle b = st.box;
            mT = len(st, b.marginTop, cbw, s);
            mR = len(st, b.marginRight, cbw, s);
            mB = len(st, b.marginBottom, cbw, s);
            mL = len(st, b.marginLeft, cbw, s);
            autoML = CssLength.isAuto(b.marginLeft);
            autoMR = CssLength.isAuto(b.marginRight);
            autoMT = CssLength.isAuto(b.marginTop);
            autoMB = CssLength.isAuto(b.marginBottom);
            pT = noPadding ? 0 : Math.max(0, len(st, b.paddingTop, cbw, s));
            pR = noPadding ? 0 : Math.max(0, len(st, b.paddingRight, cbw, s));
            pB = noPadding ? 0 : Math.max(0, len(st, b.paddingBottom, cbw, s));
            pL = noPadding ? 0 : Math.max(0, len(st, b.paddingLeft, cbw, s));
            bT = used != null ? used.top() : Math.max(0, len(st, b.borderTopWidth, cbw, s));
            bR = used != null ? used.right() : Math.max(0, len(st, b.borderRightWidth, cbw, s));
            bB = used != null ? used.bottom() : Math.max(0, len(st, b.borderBottomWidth, cbw, s));
            bL = used != null ? used.left() : Math.max(0, len(st, b.borderLeftWidth, cbw, s));
            return;
        }
        mT = len(st, LogicalBox.margin(st, LogicalBox.TOP, wm), cbw, s);
        mR = len(st, LogicalBox.margin(st, LogicalBox.RIGHT, wm), cbw, s);
        mB = len(st, LogicalBox.margin(st, LogicalBox.BOTTOM, wm), cbw, s);
        mL = len(st, LogicalBox.margin(st, LogicalBox.LEFT, wm), cbw, s);
        autoML = CssLength.isAuto(LogicalBox.margin(st, LogicalBox.LEFT, wm));
        autoMR = CssLength.isAuto(LogicalBox.margin(st, LogicalBox.RIGHT, wm));
        autoMT = CssLength.isAuto(LogicalBox.margin(st, LogicalBox.TOP, wm));
        autoMB = CssLength.isAuto(LogicalBox.margin(st, LogicalBox.BOTTOM, wm));
        pT = noPadding ? 0 : Math.max(0, len(st, LogicalBox.padding(st, LogicalBox.TOP, wm), cbw, s));
        pR = noPadding ? 0 : Math.max(0, len(st, LogicalBox.padding(st, LogicalBox.RIGHT, wm), cbw, s));
        pB = noPadding ? 0 : Math.max(0, len(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), cbw, s));
        pL = noPadding ? 0 : Math.max(0, len(st, LogicalBox.padding(st, LogicalBox.LEFT, wm), cbw, s));
        bT = used != null ? used.top() : Math.max(0, len(st, LogicalBox.borderWidth(st, LogicalBox.TOP, wm), cbw, s));
        bR = used != null ? used.right() : Math.max(0, len(st, LogicalBox.borderWidth(st, LogicalBox.RIGHT, wm), cbw, s));
        bB = used != null ? used.bottom() : Math.max(0, len(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), cbw, s));
        bL = used != null ? used.left() : Math.max(0, len(st, LogicalBox.borderWidth(st, LogicalBox.LEFT, wm), cbw, s));
    }

    /**
     * 断片に残す縁（論理の辺）。行の左の余白は、整形が決めた値 {@code marginLeft}（auto の余白を配った後）。
     * LIMITATION(制約): 縦書きの流れでは、配った後の値でなくスタイルの余白（auto は 0）のまま。
     */
    public UsedEdges used(float marginLeft, int wm) {
        return UsedEdges.of(mT, mR, mB, io.github.bulixengine.core.l2_document.css.computed_style.WritingModes.isVertical(wm) ? mL : marginLeft, bT, bR, bB, bL, pT, pR, pB, pL);
    }

    public float hdec() { return pL + pR + bL + bR; }

    public float vdec() { return pT + pB + bT + bB; }

    /** ブロックの始めの余白だけ（{@link #mT} と同じ値。箱を作らない）。 */
    public static float marginTop(Style st, float cbw, SizingContext s) {
        return len(st, LogicalBox.margin(st, LogicalBox.TOP, s.writingMode()), cbw, s);
    }

    /** 長さを px へ（宣言なし・auto・基準の無い % は 0）。 */
    public static float len(Style st, long v, float base, SizingContext s) {
        if (!CssLength.isDeclared(v) || CssLength.isKeyword(v)) return 0f;
        if (CssLength.hasPercent(v, st.box.exprs) && !Float.isFinite(base)) return 0f;
        return LayoutUnit.snap(st.boxPx(v, Float.isFinite(base) ? base : 0f));
    }

    /** 確定した長さか（auto・内在サイズの語・基準の無い % でない）。 */
    public static boolean definite(Style st, long v, float base) {
        if (!CssLength.isDeclared(v) || CssLength.isKeyword(v) || CssLength.isIntrinsicSize(v, st.box.exprs)) return false;
        return !CssLength.hasPercent(v, st.box.exprs) || Float.isFinite(base);
    }

    /**
     * {@code min-*}・{@code max-*} の内容ボックスの寸法 {最小, 最大}（{@code inline} ならインラインの軸。確定しなければ NaN。{@code pctBase} は
     * % の基準）。グリッドの {@code repeat(auto-fill)} の回数が、大きさの不定な軸で読む（CSS Grid 2 §7.2.3.2）。
     */
    public float[] contentLimits(Style st, boolean inline, float pctBase, SizingContext s) {
        int wm = s.writingMode();
        long min = inline ? LogicalBox.minWidth(st, wm) : LogicalBox.minHeight(st, wm);
        long max = inline ? LogicalBox.maxWidth(st, wm) : LogicalBox.maxHeight(st, wm);
        float deco = borderBox(st) ? (inline ? hdec() : vdec()) : 0;
        float lo = definite(st, min, pctBase) ? Math.max(0, len(st, min, pctBase, s) - deco) : Float.NaN;
        float hi = definite(st, max, pctBase) ? Math.max(0, len(st, max, pctBase, s) - deco) : Float.NaN;
        return new float[]{lo, hi};
    }

    private boolean borderBox(Style st) {
        return st.box.boxSizing == CssKeywords.BoxSizing.BORDER_BOX;
    }

    /** 指定された幅（border-box）。auto なら NaN。 */
    public float specifiedWidth(Style st, float cbw, SizingContext s) {
        long v = LogicalBox.width(st, s.writingMode());
        if (!definite(st, v, cbw)) return Float.NaN;
        float w = len(st, v, cbw, s);
        return borderBox(st) ? Math.max(w, hdec()) : w + hdec();
    }

    /**
     * 指定された幅（border-box）。{@code width} が内在サイズの語（{@code min-content} / {@code max-content} / {@code fit-content}）なら
     * 箱の内容の内在サイズから決める（{@code fit-content} は {@code min(max(min-content, avail), max-content)}。{@code avail} は余白を
     * 引いた使える幅、{@code ctx} は内容の内在サイズの文脈）。auto なら NaN。
     */
    public float specifiedWidth(BoxNode box, float cbw, float avail, MinMaxContext ctx, SizingContext s) {
        Style st = box.style;
        float w = specifiedWidth(st, cbw, s);
        if (!Float.isNaN(w)) return w;
        long v = LogicalBox.width(st, s.writingMode());
        boolean minC = CssLength.isKeyword(v, CssLength.KW_MIN_CONTENT), maxC = CssLength.isKeyword(v, CssLength.KW_MAX_CONTENT);
        boolean fit = CssLength.isKeyword(v, CssLength.KW_FIT_CONTENT);
        if (!minC && !maxC && !fit) return Float.NaN;
        MinMaxSizes mm = s.minMax(box, ctx); // 内容の内在サイズ（border-box）
        if (minC) return mm.min;
        if (maxC) return mm.max;
        return BoxSizing.shrinkToFit(mm, Float.isFinite(avail) ? avail : mm.max);
    }

    /** 指定された高さ（border-box）。auto・基準の無い % なら NaN。 */
    public float specifiedHeight(Style st, float pctBase, SizingContext s) {
        long v = LogicalBox.height(st, s.writingMode());
        if (!definite(st, v, pctBase)) return Float.NaN;
        float h = len(st, v, pctBase, s);
        return borderBox(st) ? Math.max(h, vdec()) : h + vdec();
    }

    /** {@code aspect-ratio} の幅 / 高さ（{@code auto} だけ・退化した比なら NaN。{@code auto 1/1} の auto は置換要素の内在の比の指定で、ここでは無視）。 */
    public static float aspectRatio(Style st, SizingContext s) {
        return LogicalBox.aspectRatio(st, s.writingMode());
    }

    /** {@code width}（インラインの寸法）が auto（内在サイズの語でもない）か。 */
    public static boolean autoWidth(Style st, SizingContext s) {
        return CssLength.isAutoOrUndeclared(LogicalBox.width(st, s.writingMode()));
    }

    /** 比 {@code ratio} の箱の border-box の高さに対する border-box の幅（比を掛ける箱は {@link #ratioOnBorderBox}。CSS Sizing 4 §5.1）。 */
    public float widthFromHeight(Style st, float ratio, float borderH) {
        return ratioOnBorderBox(st) ? Math.max(hdec(), borderH * ratio) : Math.max(0, borderH - vdec()) * ratio + hdec();
    }

    /** 比 {@code ratio} の箱の border-box の幅に対する border-box の高さ。 */
    public float heightFromWidth(Style st, float ratio, float borderW) {
        return ratioOnBorderBox(st) ? Math.max(vdec(), borderW / ratio) : Math.max(0, borderW - hdec()) / ratio + vdec();
    }

    /**
     * 比が border-box に掛かるか（CSS Sizing 4 §5.1）: {@code auto} を含まない比を指定し {@code box-sizing: border-box} の箱だけ。
     * {@code auto && <ratio>} と置換要素の内在の比は常に内容の箱に掛かる（BX-326 ④。以前は {@code box-sizing} だけで決めていた）。
     */
    static boolean ratioOnBorderBox(Style st) {
        var r = st.box.aspectRatio;
        return r != null && !r.auto() && r.value() > 0 && st.box.boxSizing == CssKeywords.BoxSizing.BORDER_BOX;
    }

    /**
     * 比から決まる幅（border-box）: {@code width} が auto で {@code aspect-ratio} があり、高さ（border-box）{@code borderH} が確定して
     * いれば、高さを比で移した幅を {@code min/max-width} で挟んだ値。当たらなければ NaN。
     */
    public float ratioWidth(Style st, float borderH, float cbw, SizingContext s) {
        float r = aspectRatio(st, s);
        if (!(r > 0) || Float.isNaN(borderH) || !autoWidth(st, s)) return Float.NaN;
        return clampWidth(st, widthFromHeight(st, r, borderH), cbw, s);
    }

    /** {@code min-width} / {@code max-width} で幅（border-box）を挟む。 */
    public float clampWidth(Style st, float w, float cbw, SizingContext s) {
        int wm = s.writingMode();
        long max = LogicalBox.maxWidth(st, wm), min = LogicalBox.minWidth(st, wm);
        return clamp(w, definite(st, min, cbw) ? len(st, min, cbw, s) : Float.NaN, definite(st, max, cbw) ? len(st, max, cbw, s) : Float.NaN,
                hdec(), borderBox(st));
    }

    /** {@code min-height} / {@code max-height} で高さ（border-box）を挟む。 */
    public float clampHeight(Style st, float h, float pctBase, SizingContext s) {
        int wm = s.writingMode();
        long max = LogicalBox.maxHeight(st, wm), min = LogicalBox.minHeight(st, wm);
        return clamp(h, definite(st, min, pctBase) ? len(st, min, pctBase, s) : Float.NaN,
                definite(st, max, pctBase) ? len(st, max, pctBase, s) : Float.NaN, vdec(), borderBox(st));
    }

    /**
     * 寸法の挟み方の式（BX-326 ④。全ての箱がこれ 1 つを通る）: border-box の寸法 {@code v} を、{@code box-sizing} の箱で測った最大 {@code max}・
     * 最小 {@code min}（px。NaN は無し）で挟む。最大が先で最小が勝ち（CSS 2.2 §10.4）、縁の和 {@code deco} を下回らない。{@code max-width: 0}
     * も効く（以前のアンカー配置は 0 の最大を捨てていた）。
     */
    public static float clamp(float v, float min, float max, float deco, boolean borderBox) {
        if (!Float.isNaN(max)) v = Math.min(v, borderBox ? max : max + deco);
        if (!Float.isNaN(min)) v = Math.max(v, borderBox ? min : min + deco);
        return Math.max(v, deco);
    }

    /**
     * 親の内在サイズへの寄与（border-box）。指定の幅があればそれ、無ければ内容に基づく内在サイズを min/max の幅で挟む。
     * {@code content} は {@code FormattingEngine#computeMinMaxSizes}（自分の {@code width} を掛けない内容の内在サイズ）、{@code blockSize} は
     * 親が決めた確定した高さ（border-box。無ければ NaN。指定の高さが auto の {@code aspect-ratio} の箱はこれを比で幅へ移す）、{@code pctBase} は
     * % の高さの基準（文脈の使えるブロック寸法。不定なら NaN）。
     * 呼び出しは {@link BoxSizing#contribution} から。
     */
    MinMaxSizes contribution(Style st, MinMaxSizes content, float blockSize, float pctBase, SizingContext s) {
        float spec = specifiedWidth(st, Float.NaN, s);
        long v = LogicalBox.width(st, s.writingMode());
        if (Float.isNaN(spec) && CssLength.isKeyword(v, CssLength.KW_MIN_CONTENT)) spec = content.min;
        if (Float.isNaN(spec) && CssLength.isKeyword(v, CssLength.KW_MAX_CONTENT)) spec = content.max;
        float r = aspectRatio(st, s);
        if (Float.isNaN(spec) && r > 0 && autoWidth(st, s)) { // aspect-ratio: 確定した高さ・min-height を比で幅へ移す（CSS Sizing 4 §5.1）
            float h = specifiedHeight(st, pctBase, s); // % は包含ブロックの確定したブロックの寸法（文脈の使えるブロック寸法）が基準
            if (Float.isNaN(h)) h = blockSize;
            if (!Float.isNaN(h)) {
                spec = widthFromHeight(st, r, clampHeight(st, h, pctBase, s));
            } else if (definite(st, LogicalBox.minHeight(st, s.writingMode()), pctBase)) {
                float t = widthFromHeight(st, r, clampHeight(st, 0, pctBase, s));
                content = new MinMaxSizes(Math.max(content.min, t), Math.max(content.max, t));
            }
        }
        if (!Float.isNaN(spec)) {
            float w = clampWidth(st, spec, Float.NaN, s);
            return new MinMaxSizes(w, w);
        }
        return new MinMaxSizes(clampWidth(st, content.min, Float.NaN, s), clampWidth(st, content.max, Float.NaN, s));
    }

    /**
     * % の高さの基準（{@link ConstraintSpace#percentHeightBase}）を読むか（子の制約に載せるかの判定。キーの粗粒化。{@code LayoutSession#childSpace}）:
     * {@code height}・{@code min/max-height} の %、{@code position: relative} の % の {@code top} / {@code bottom}（包含ブロックの高さが基準。
     * WPT css-grid/relative-grandchild）。直交フローの根の行の長さは別の欄（{@link FormattingKind#readsAvailableBlockSize}。BX-326 ②）。
     */
    public static boolean usesPercentHeight(Style st, SizingContext s) {
        BoxGeomStyle b = st.box;
        int wm = s.writingMode();
        if (CssLength.hasPercent(LogicalBox.height(st, wm), b.exprs) || CssLength.hasPercent(LogicalBox.minHeight(st, wm), b.exprs)
                || CssLength.hasPercent(LogicalBox.maxHeight(st, wm), b.exprs)) return true;
        return b.position == io.github.bulixengine.core.l2_document.css.keyword_types.Position.RELATIVE
                && (CssLength.hasPercent(LogicalBox.inset(st, LogicalBox.TOP, wm), b.exprs)
                || CssLength.hasPercent(LogicalBox.inset(st, LogicalBox.BOTTOM, wm), b.exprs));
    }

    /** 独立した整形コンテキストを作るスタイルか（{@code overflow} が visible 以外・{@code flow-root}・grid・表）。 */
    public static boolean establishesBfc(Style st) {
        if (!st.facts.overflowVisible()) return true;
        if (Columns.declared(st)) return true; // 段組の容器（CSS Multicol 1 §2）
        var d = st.box.display;
        if (d == null || d.listItem()) return false;
        // flow-root と、ブロックの流れ以外の表示型（grid・表など。BX-178/BX-183 までブロックとして並べる）は独立した整形コンテキスト
        return switch (d.inner()) {
            case FLOW_ROOT -> d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.BLOCK;
            case GRID, TABLE, TABLE_CELL, TABLE_CAPTION -> true;
            default -> false;
        };
    }

    /** 項目・列の間隔（{@code row-gap}・{@code column-gap}）の px。{@code normal} と、基準の無い % は 0。 */
    public static float gap(Style st, long v, float base, SizingContext s) {
        if (!CssLength.isDeclared(v) || CssLength.isKeyword(v)) return 0;
        if (CssLength.hasPercent(v, st.flexGrid.exprs) && !Float.isFinite(base)) return 0;
        return LayoutUnit.snap(st.gridPx(v, Float.isFinite(base) ? base : 0));
    }
}
