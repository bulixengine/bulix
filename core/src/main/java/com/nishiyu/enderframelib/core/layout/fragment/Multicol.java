package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;

/**
 * 段組（multicol。CSS Multicol 1。M3c・M8-7）。{@link BlockFlow} が段組の容器の中身を列の幅で 1 回組み、その結果を上から組む断片化
 * （{@link ColumnFlow}・{@link Fragmenter}。CSS Fragmentation 3。M8-7 ⑧）で列に分ける。
 *
 * <ul>
 *   <li>列の数と幅は §3（{@code column-count} と {@code column-width} の組み合わせ。{@code column-gap: normal} は 1em）。</li>
 *   <li>列は 1 本ずつ、前の列が返した再開の入力（{@link BlockBreakToken}）から組む。列に丸ごと入る子は列の幅で組んだ断片をそのまま置き、
 *       区切りをまたぐ箱だけを切り出して印（{@link BreakToken}）を付ける。切り出した断片は次のフレームの照合で箱の全体の断片として使われない
 *       （次のフレームの前回の結果は、列に分ける前の中身。{@link ColumnOutput#whole}）。シーンは断片ごとに層を作り、節から層を引く問いは
 *       1 対多で答える。</li>
 *   <li>{@code column-fill: balance}（既定）は列の数に収まる最小の高さを {@code minSpaceShortage} で求め、高さが確定していて
 *       {@code column-fill: auto} ならその高さまで順に埋める。列の数を超えた分は右へはみ出す列になる。</li>
 *   <li>{@code column-span: all} の箱（スパナー。同じ整形コンテキストなら子孫でもよい）は内容ボックスの幅で組み直して全幅に置き、その前後は別々の
 *       列の並びにする。スパナーの祖先は前後の列の並びで別々の断片になる。スパナーは独立した整形コンテキストの根で、その余白は列の中身とも
 *       祖先とも相殺せず（列の幅で組む流れには余白なしで置く。{@link #lift}）、隣り合うスパナーの余白どうしだけを相殺する。スパナーの前の列の
 *       中身の最後の余白は区切りで切り捨てる。指定した高さの箱は中のスパナーの高さを使わない（M8-7 ④）。</li>
 *   <li>{@code column-rule} は、どちらも中身のある列の間の中央に矩形を置く（{@link LayoutFragment#columnRules}。色は描画が読む）。</li>
 *   <li>外側の段組の列の中の段組の容器（入れ子の段組。M8-7 ①）は、列に丸ごと収まらなければ、外側の列の残りと列の高さを断片化の器
 *       （{@link Fragmentainer}）にして組み直し、列の並び（行）ごとに外側の列をまたぐ（{@link NestedRows}）。</li>
 *   <li>流れの外の子（包含ブロックが置いた箱）・外側の {@code ::marker}・legend は、上端の入る列の断片が持つ。列をまたぐ流れの外の箱は器の並びで
 *       分ける（{@link OofSplit}）。段組の容器が置く流れの外の子孫の静的位置は、それが入る列へ写す（{@link ColumnMarks#map}）。</li>
 *   <li>flex・grid・表の容器も分ける: 項目・行・セルは同じ区切りの線で切る平行の流れ。次の列へ続く箱の断片は列の下端まで伸び、高さ auto の箱は
 *       送った中身の分だけ組んだ高さを超える（CSS Fragmentation 3 §4.4）。{@code break-inside: avoid} は好みで、丸ごと収まる列が無ければ分ける。</li>
 * </ul>
 *
 * <p>LIMITATION(制約): スクロールコンテナ・size containment・置換要素は途中で分けない（列より高ければはみ出す）。flex の行の中の項目は行ごとに
 * まとめて送らない（平行の流れとして同じ区切りの線で切る）。表の見出しの行（{@code thead}・{@code tfoot}）を断片ごとに繰り返さない。列をまたぐ
 * 流れの外の箱は、段組の容器から包含ブロックまでに重なりの文脈・切り抜きがあれば分けない。高さ auto の {@code column-fill: auto} の入れ子の
 * 段組が、器を受けて最初の列に順に詰めた形で全体の断片より高くなり、外側の列の下端に届かなければ、全体の断片のまま置く。</p>
 */
final class Multicol {
    private Multicol() { }

    /** 列の数・幅・間隔。 */
    record Columns(int count, float width, float gap) {
        /**
         * 列 {@code col} の左端（内容ボックスの行の左から）。{@code direction: rtl} の容器は列を行の右から並べる（M8-2。CSS Multicol 1 §2:
         * 列は容器のインラインの向きに並ぶ）。
         */
        float x(int col, boolean rtl) {
            return (rtl ? count - 1 - col : col) * (width + gap);
        }
    }

    /**
     * 列に分けた結果（容器自身の行・子の並び・内容の高さ・列の間の線・断片化の器の切れ目〔{@link ColumnFlow}〕・組んだ中身の座標から
     * 列の座標への写し〔窓の上端・横・縦・列の最初の子の番号の 4 つ組。{@link ColumnMarks#map}〕・列をまたぐ流れの外の子孫を器の並びで分けた断片〔{@link OofSplit}。
     * border-box 基準。無ければ null〕）。
     */
    record Result(LineFragment[] lines, ChunkedFlow flow, float height, float[] rules, float[] breaks, float[] windows, PlacedFragment[] oof,
                  float shortage) { }

    /** 段組の容器か（{@code column-count} か {@code column-width} が auto でない）。 */
    static boolean is(Style st) {
        return st.rare != null && (count(st) > 0 || !auto(st.rare.columnWidth));
    }

    private static boolean auto(long v) {
        return !CssLength.isDeclared(v) || CssLength.isKeyword(v);
    }

    private static int count(Style st) {
        float v = st.rare.columnCount;
        if (Float.isNaN(v) || v != Math.rint(v)) return 0; // auto・整数でない値は 0
        return (int) Math.max(0, Math.min(1000, v));
    }

    /** 内容ボックスの幅 {@code cw} での列の数・幅・間隔（§3）。 */
    static Columns columns(Style st, float cw, LayoutSession s) {
        int count = count(st);
        float width = auto(st.rare.columnWidth) ? 0
                : Math.max(0, st.px(st.rare.columnWidth, st.rare.exprs, 0, s.viewportW(), s.viewportH()));
        long g = st.flexGrid.columnGap;
        float gap = auto(g) ? st.fontSizePx() : FlexLines.gap(st, g, cw, s);
        gap = Math.max(0, gap);
        if (!Float.isFinite(cw)) return new Columns(Math.max(1, count), width > 0 ? width : 0, gap);
        int n;
        if (width <= 0) {
            n = Math.max(1, count);
        } else {
            int fit = Math.max(1, (int) Math.floor((cw + gap) / (width + gap) + 1e-4));
            n = count > 0 ? Math.min(count, fit) : fit;
        }
        return new Columns(n, Math.max(0, (cw - (n - 1) * gap) / n), gap);
    }

    /** {@code column-span: all} の、流れの中のブロック水準の子か。 */
    static boolean spanner(BoxNode child) {
        if (child == null || child.style.rare == null || child.style.rare.columnSpan != PropertyKeywords.ColumnSpan.ALL) return false;
        return child.kind.blockLevel() && !OutOfFlow.is(child) && !Floats.is(child) && !child.generated();
    }

    /**
     * 段組の容器と同じ整形コンテキストで組んだ箱 {@code f}（{@link ConstraintSpace#IN_COLUMNS}）がスパナーなら、上下の余白を流れへ出さない断片にする
     * （M8-7 ④）。スパナーの余白は列の中身の余白とも、祖先の余白とも相殺しない: 列の幅で組む中身の流れにはスパナーを余白なしで置き、段組の容器が
     * 列の並びの外で自分の余白を足す（{@link #fragment}。隣り合うスパナーの余白どうしだけを相殺する）。高さ 0 のスパナーも余白を素通しさせない。
     */
    static LayoutFragment lift(BoxNode box, LayoutFragment f) {
        return spanner(box) ? f.withoutBlockMargins() : f;
    }

    // ==========================================
    // 列に分ける
    // ==========================================

    /**
     * 列の幅で組んだ中身（容器自身の行 {@code lines}、または子の並び {@code flow}。内容ボックス基準）を列に分ける（{@link ColumnFlow}）。
     * {@code contentH} は組んだ中身の高さ、{@code limitH} は確定した内容ボックスの高さ（auto なら NaN）、{@code cw} は内容ボックスの幅、{@code pct} は
     * 子の % の高さの基準（スパナーを組み直す制約）、{@code flags} は子に渡す制約の印。{@code insetL}・{@code insetT} は内容ボックスの左上（線を
     * border-box 基準に置く）。{@code fr} は外側の段組の列から受けた断片化の器（入れ子の段組。無ければ null）、{@code inColumns} は外側の段組の列の
     * 中にあるか（高さ auto でも、列をまたぐ流れの外の箱は外側の断片化で続くので列を足す）。
     */
    static Result fragment(BoxNode node, Columns c, LineFragment[] lines, ChunkedFlow flow, float contentH, float limitH, float cw, float pct,
                           int flags, float insetL, float insetT, Fragmentainer fr, boolean inColumns, LayoutFragment prior, LayoutSession s) {
        return ColumnFlow.fragment(node, c, lines, flow, contentH, limitH, cw, pct, flags, insetL, insetT, fr, inColumns, prior, s);
    }

    // ==========================================
    // 列の間の線
    // ==========================================

    /** {@code column-rule} の幅（線の種類が none・hidden なら 0）。 */
    static float ruleWidth(Style st, LayoutSession s) {
        BorderStyle bs = st.rare.columnRuleStyle;
        if (bs == null || bs == BorderStyle.NONE || bs == BorderStyle.HIDDEN) return 0;
        long v = st.rare.columnRuleWidth;
        if (!CssLength.isDeclared(v) || CssLength.isKeyword(v, CssLength.KW_MEDIUM)) return 3;
        if (CssLength.isKeyword(v, CssLength.KW_THIN)) return 1;
        if (CssLength.isKeyword(v, CssLength.KW_THICK)) return 5;
        if (CssLength.isKeyword(v)) return 0;
        float w = Math.max(0, st.px(v, st.rare.exprs, 0, s.viewportW(), s.viewportH()));
        return w > 0 && w < 1 ? 1 : (float) Math.floor(w); // 枠線の幅と同じく画素へ寄せる（0 より大きく 1 未満は 1、それ以上は切り捨て）
    }

    // ==========================================
    // 内在サイズ
    // ==========================================

    /** 段組の容器の内在サイズ（内容ボックス。中身の {@code min} / {@code max} から）: max-content は列の数だけ並べた幅。 */
    static MinMaxSizes minMax(Style st, float min, float max, LayoutSession s) {
        Columns c = columns(st, Float.NaN, s);
        float w = Math.max(max, c.width);
        int n = count(st) > 0 ? count(st) : 1;
        float lo = c.width > 0 ? Math.min(min, c.width) : min;
        return new MinMaxSizes(lo, n * w + (n - 1) * c.gap);
    }
}
