package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;

/**
 * ベースラインの規則の 1 か所（BX-308 ④。CSS Inline 3 §4・CSS Box Alignment 3 §9・決定 DA）。
 *
 * <ul>
 *   <li><b>文字の並び</b>: 主なベースラインの種類（{@link #central}）・半分の行間（{@link #leadingAbove}）・行に揃えるベースライン
 *       （{@link #alignBaseline}）・字を描くベースライン（{@link #runBaseline}）。</li>
 *   <li><b>行の中の項目</b>: 文字の並び・インライン要素の箱・原子のベースラインを、{@code vertical-align} の揃えで行のどこに置くか
 *       （{@link #baselineY}）。文字の片はその結果（並びの上端・高さ・字のベースライン）を {@code LinePiece} に記録し、描画と
 *       はみ出しの計算はそれを読むだけ（式を写さない）。</li>
 *   <li><b>断片のベースラインの組</b>: 最初と最後のベースライン（{@link LayoutFragment#firstBaseline}・{@link LayoutFragment#lastBaseline}）と
 *       その種類（中央かアルファベットか。{@link LayoutFragment#baselineKinds}）。行・子の流れから求め（{@link #derive}）、持たない（NaN）
 *       ことが合成の印: 揃える側が自分の文脈の縁から合成する（{@link #resolve}。行は余白の箱、flex・グリッドは枠線の箱、表のセルは
 *       内容の箱。中央の文脈なら真ん中。直交する書字方向の根もここで合成される）。</li>
 * </ul>
 */
public final class Baselines {
    private Baselines() { }

    /** {@link LayoutFragment#baselineKinds} の印: 最初・最後のベースラインが中央のベースライン。 */
    public static final byte FIRST_CENTRAL = 1, LAST_CENTRAL = 2;
    /** 組を明示したときの種類の既定: 箱自身の主なベースライン（{@link LayoutFragment} のコンストラクタが決める）。 */
    public static final int OWN_KIND = -1;
    /** 組を明示せず、行と子の流れから求める（{@link #derive}）。 */
    static final int DERIVE = -2;

    // ---- 文字の並び ----

    /**
     * 書字方向 {@code wm} の行で、スタイル {@code st} の箱の主なベースライン（{@code dominant-baseline: auto}）が中央か（CSS Inline 3 §4.2.1・
     * CSS Writing Modes 4 §4.2: 縦書きで {@code text-orientation} が sideways でなければ中央、それ以外はアルファベット。BX-307B）。
     */
    public static boolean central(Style st, int wm) {
        return WritingModes.usesUpright(wm, st);
    }

    /** 1 行の高さ（{@code line-height}。{@code normal} は書体の推奨値）。 */
    public static float lineHeight(Style st, FontFace face) {
        StyleFacts f = st.facts;
        FontStyle fs = f.fontStyle;
        return switch (f.lineHeightKind) {
            case ComputedStyle.LH_PX -> LayoutUnit.snap(f.lineHeightValue);
            case ComputedStyle.LH_NUMBER -> LayoutUnit.snap(f.lineHeightValue * fs.fontSizePx());
            default -> LayoutUnit.snap(face.normalLineHeight(fs));
        };
    }

    /**
     * 行の高さと文字の高さの差（leading）のうち、文字の上に置く分（CSS 2.2 §10.8.1 の half-leading）。半分を整数のピクセルに
     * 切り捨て、残りを下に置く（Chrome の CalculateLeadingSpace と同じ。Arial 16px の行の高さ 18px なら上 0px・下 1px）。
     */
    public static float leadingAbove(float lineHeight, float ascent, float descent) {
        return (float) Math.floor((lineHeight - (ascent + descent)) / 2f);
    }

    /**
     * 文字の並びの上端から、行に揃える主なベースラインまで: 中央なら半分の行間 + em の箱（ascent + descent）の半分、それ以外は
     * {@link #runBaseline}。
     */
    public static float alignBaseline(Style st, LayoutSession s, int wm) {
        FontFace face = s.face(st);
        return alignBaseline(face, st.facts.fontStyle, lineHeight(st, face), central(st, wm));
    }

    /** {@link #alignBaseline(Style, LayoutSession, int)} の、書体と行の高さ {@code lh} が決まった形。 */
    public static float alignBaseline(FontFace face, FontStyle fs, float lh, boolean central) {
        float asc = face.ascent(fs), desc = face.descent(fs);
        return leadingAbove(lh, asc, desc) + (central ? (asc + desc) / 2f : asc);
    }

    /** 文字の並びの上端から字を描くベースライン（アルファベット）まで（半分の行間 + ascent）。 */
    public static float runBaseline(FontFace face, FontStyle fs, float lh) {
        return alignBaseline(face, fs, lh, false);
    }

    /**
     * フォームの部品の文字のベースライン（border-box の上端から。BX-330 ⑤）: 内容ボックスの上端 {@code insetTop} から、行の高さ {@code lineH} の
     * 並びのベースライン。1 行の部品（input・select）が使い、内容ボックスの高さを行の高さにする（Chrome の内側の編集の箱と同じく縦の中央）。
     * 描画と編集の重ね描きは断片に記録したこの値を読み、書体の指標から縦の位置を決め直さない（textarea の中身は、ふつうの行に組む。BX-345 ⑳）。
     */
    public static float controlText(FontFace face, FontStyle fs, float insetTop, float lineH) {
        return insetTop + runBaseline(face, fs, lineH);
    }

    // ---- 行の中の項目 ----

    /**
     * 行の上端から、行に置く項目のベースラインまで（CSS 2.2 §10.8・CSS Inline 3 §4.4）。{@code align} は {@link VerticalAlign} の揃え、
     * {@code raise} は項目の持ち上げ量（上が正。top / bottom なら揃えの部分木の根のベースラインから）、{@code above}・{@code height} は
     * top / bottom で行の上端・下端へ寄せるまとまり（揃えの部分木〔CSS 2.2 §10.8.1。BX-308 ②〕か項目自身）の上端から根のベースラインまでと高さ、
     * {@code lineH}・{@code lineBase} は行の高さと行のベースライン。文字の片・インライン要素の箱・原子が同じ式で置かれる。
     */
    public static float baselineY(byte align, float raise, float above, float height, float lineH, float lineBase) {
        return align == VerticalAlign.TOP ? above - raise
                : align == VerticalAlign.BOTTOM ? lineH - height + above - raise
                : lineBase - raise;
    }

    // ---- 断片のベースラインの組 ----

    /**
     * 断片 {@code f} の最初（{@code first}）か最後のベースライン（border-box の上端から）。種類が揃える文脈（中央なら {@code central}）と
     * 違う・持たないなら NaN（合成の印）。layout containment の箱は揃えではベースラインを持たない（CSS Containment 2 §3.2 の 7）。
     */
    public static float of(LayoutFragment f, boolean first, boolean central) {
        float b = first ? f.firstBaseline : f.lastBaseline;
        if (Float.isNaN(b) || BreakRules.containsLayout(f)) return Float.NaN;
        boolean kind = (f.baselineKinds & (first ? FIRST_CENTRAL : LAST_CENTRAL)) != 0;
        return kind == central ? b : Float.NaN;
    }

    /**
     * 合成したベースライン（CSS Box Alignment 3 §9.1）: 揃える文脈の縁 {@code over}（行の上の側）と {@code under}（下の側）から、
     * アルファベットなら下の縁、中央なら真ん中。
     */
    public static float synthesize(float over, float under, boolean central) {
        return central ? (over + under) / 2f : under;
    }

    /** {@link #of} を、持たなければ縁 {@code over}・{@code under} から合成して返す。 */
    public static float resolve(LayoutFragment f, boolean first, boolean central, float over, float under) {
        float b = of(f, first, central);
        return Float.isNaN(b) ? synthesize(over, under, central) : b;
    }

    /**
     * flex・グリッドの項目の最初のベースライン（border-box の上端から）。持たなければ枠線の箱から合成する（CSS Box Alignment 3 §9.1。
     * 直交する項目も）。
     */
    public static float item(LayoutFragment f, boolean central) {
        return resolve(f, true, central, 0, f.height);
    }

    /**
     * 行・子の流れから求めた組の片側（{@link LayoutFragment} のコンストラクタだけが呼ぶ）。最初（{@code first}）なら最初の行、最後なら最後の
     * 行（CSS 2.2 §10.8.1 の {@code inline-block}）。行が無ければ子の流れの、高さ 0 で素通しの箱・描かれる legend を除いた最初（最後）の
     * 子の組（直交する書字方向の根は組を持たないので飛ぶ。CSS Box Alignment 3 §9.1）。結果は下位 32 ビットに位置（border-box の上端から。無ければ NaN）、33 ビット目に中央の印。
     * 匿名の箱（{@code box} が null）の行は親の主なベースラインで組まれるので、親が子を辿るときに親の種類 {@code central} で読む。
     */
    static long derive(BoxNode box, LineFragment[] lines, ChunkedFlow flow, float insetTop, boolean first, boolean central) {
        if (lines != null && lines.length > 0) {
            LineFragment l = lines[first ? 0 : lines.length - 1];
            return pack(insetTop + l.y() + l.baseline(), central);
        }
        if (flow == null) return pack(Float.NaN, false);
        FlowChunk[] cs = flow.chunks;
        byte bit = first ? FIRST_CENTRAL : LAST_CENTRAL;
        for (int k = first ? 0 : cs.length - 1; first ? k < cs.length : k >= 0; k += first ? 1 : -1) {
            FlowChunk c = cs[k];
            for (int i = first ? 0 : c.frags.length - 1; first ? i < c.frags.length : i >= 0; i += first ? 1 : -1) {
                LayoutFragment ch = c.frags[i];
                if (ch.collapseThrough || renderedLegend(box, ch)) continue;
                float b = first ? ch.firstBaseline : ch.lastBaseline;
                // 最後の組では、ブロック水準のスクロールコンテナの子は中身の行に依らず下の margin の縁（inline-block 自身がスクロールコンテナの
                // ときと同じ規則を子へ。直交する子は従来どおり飛ぶ。Blink・Gecko と同じ。BX-345 ⑮。WPT CSS2/linebox の baseline-block-with-overflow-001）
                if (!first && scrollerEdge(box, ch)) b = ch.height + ch.bottomPos() - ch.bottomNeg();
                if (!Float.isNaN(b)) {
                    return pack(insetTop + flow.y(k, i) + b, ch.box == null ? central : (ch.baselineKinds & bit) != 0);
                }
            }
        }
        return pack(Float.NaN, false);
    }

    static float position(long packed) {
        return Float.intBitsToFloat((int) packed);
    }

    static boolean centralOf(long packed) {
        return (packed & (1L << 32)) != 0;
    }

    private static long pack(float b, boolean central) {
        return (Float.floatToRawIntBits(b) & 0xFFFFFFFFL) | (central ? 1L << 32 : 0);
    }

    /** 子 {@code ch} が、最後の組で下の margin の縁をベースラインにする、親 {@code parent} と直交しないスクロールコンテナか。 */
    private static boolean scrollerEdge(BoxNode parent, LayoutFragment ch) {
        return parent != null && ch.box != null && ch.box.style.facts.scrollContainer
                && !WritingModes.orthogonal(WritingModes.flowOf(parent.style.inherited.writingMode), WritingModes.flowOf(ch.box.style.inherited.writingMode));
    }

    /** fieldset の legend は枠線の上に描く見出しで、fieldset のベースラインにならない（HTML §15.3.13）。 */
    private static boolean renderedLegend(BoxNode parent, LayoutFragment child) {
        return parent != null && child.box != null && parent.def.role() == ElementRole.FIELDSET && child.box.def.role() == ElementRole.LEGEND;
    }
}
