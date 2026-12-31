package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.TabSize;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l1_base.text.LineBreaker;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.LineBreak;
import io.github.bulixengine.core.l1_base.text.text_types.WordBreak;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.flow_placement.Floats;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.List;

/**
 * インライン整形の入口（Engine v3 BX-170・BX-181）。ブロックコンテナの中のインライン水準の子（文字の節・インライン要素・
 * インライン水準の原子）を平らに並べて {@link LineFragment} の列を作る。純粋な関数で、状態は呼び出しの局所だけ。
 *
 * <p>行を組むのは {@link InlineLineBuilder}、内在サイズは {@link InlineMeasure}、行の揃え（{@code text-align}・両端揃え）は
 * {@link LineAlign}。ここには 3 つが共有する文字の規則（折り返しの機会・タブ・行の高さ）を置く（ベースラインは {@link Baselines}）。</p>
 *
 * <p>折り返しの機会（CSS Text 3 §5）: 文字の並びの中は UAX #14（{@link LineBreaker}）。節の境目は、間に畳まれた空白があれば
 * その空白の {@code white-space}、無ければ 2 文字の共通の祖先の {@code white-space}（{@link InlineItems#commonWhiteSpace}）が折り返しを許し、かつ 2 文字の間が UAX #14 の機会
 * （{@link #breaksBetween}）のときだけ。インライン水準の原子の前後と {@code <wbr>} の位置は機会になる。</p>
 */
public final class InlineFlow {
    /**
     * 折り返しの判定で「入る」とみなす誤差（Chrome の LayoutUnit の 1 単位 = 1/64px）。語ごとの送り幅を float で足した値が、
     * 全文を 1 回で測った max-content を 1e-5px ほど上回り、内容幅ちょうどの箱で最後の語が次の行へ落ちるのを防ぐ。
     */
    static final float EPS = 1f / 64f;
    /** インライン水準の原子を、折り返しの判定で 1 文字として扱うときの文字（U+FFFC。表意文字と同じく前後で割れる）。 */
    static final char ATOM_CHAR = '￼';

    private InlineFlow() { }

    /**
     * 整形の結果。{@code height} は行の高さの和。{@code pending} は中の流れの外の箱の静的位置、{@code floats} は行の中の float（文書の順。どちらも
     * 内容ボックス基準）、{@code space} はその float を足した除外領域。
     */
    public record Result(LineFragment[] lines, float height, List<PendingOof> pending, List<LineFloats.Put> floats, FloatSpace space) { }

    /**
     * 1 つの並びの内容: 項目の列と段落の双方向の段（組み直しても区間を替えても同じ。BX-308 ①②）。整形のたびに作り、フレームをまたいで持たない。
     *
     * <p>行の幅に依らない測定（語の割り方と幅）は、文字の節の箱ごとに {@code TextWords} が持ち越す（BX-355）。行の箱を鍵にしないのは、1 つの節の文字を編集すると
     * 行の箱は必ず替わるため。</p>
     */
    public record Content(InlineItems items, InlineBidi bidi) {
        /** {@code kids} を内容に持つ容器 {@code container} の分。 */
        public static Content of(List<BoxNode> kids, Style container) {
            InlineItems items = InlineItemsBuilder.build(kids, container.facts.whiteSpace);
            return new Content(items, InlineBidi.of(items, container));
        }
    }

    /**
     * {@code content} の、インラインの中のブロックで割った内容の区間 {@code segment}（{@link InlineItems}。0 が最初のブロックの前）を、幅
     * {@code availW} で float（{@code around}）を避けて行に組む。{@code container} は行の支柱（strut）と揃えの持ち主、{@code firstLine} は
     * {@code ::first-line} のスタイル（無ければ null）、{@code prior} は持ち主の前回の断片（行に置いた原子の候補を引く。無ければ null）、
     * {@code again} は前回も同じ箱の並びを組んだか（{@link TextRun.Sink#keep}）、
     * {@code pctH} は行に置く原子・float の % の高さの基準（容器の確定した内容の高さ。不定なら NaN）、{@code first} は {@code content} が容器の
     * 最初の行を含むか（字下げが掛かる）、{@code marker} は容器の外側のマーカーの断片（最初の行が高さに収める。無ければ null）。
     */
    public static Result layout(Content content, Style container, Style firstLine, float availW, LayoutFragment prior, boolean again, Floats.Around around,
                         float pctH, int segment, boolean first, LayoutFragment marker, LayoutSession s) {
        InlineItems items = content.items;
        InlineBidi bidi = content.bidi;
        boolean indents = first && segment == 0;
        Result r = build(container, firstLine, availW, prior, again, around, 0, pctH, items, segment, indents, marker, bidi, s);
        int n = r.lines.length;
        if (n < 2 || n > 10 || !balanced(container) || !balanceable(items, segment)) return r; // 原子の中の流れの外の箱は組み直すたびに渡し直す
        // text-wrap: balance（CSS Text 4 §6.1）: 行数を変えずに、折り返しの判定の幅をできるだけ狭めて組み直す（旧 FlowBuilder.balanceLines。
        // 狭める量は 1px 単位まで二分探索）。行の幅と揃えは元のまま
        float lo = 0, hi = availW;
        for (int iter = 0; iter < 12 && hi - lo > 1f; iter++) {
            float mid = (lo + hi) / 2;
            Result t = build(container, firstLine, availW, prior, true, around, mid, pctH, items, segment, indents, marker, bidi, s);
            if (t.lines.length == n) {
                lo = mid;
                r = t;
            } else {
                hi = mid;
            }
        }
        return r;
    }

    private static Result build(Style container, Style firstLine, float availW, LayoutFragment prior, boolean again, Floats.Around around, float shrink,
                                float pctH, InlineItems items, int segment, boolean indents, LayoutFragment marker, InlineBidi bidi, LayoutSession s) {
        InlineLineBuilder b = new InlineLineBuilder(container, firstLine, availW, prior, again, around, shrink, pctH, items, segment, indents, marker, bidi, s);
        b.run();
        return b.finish();
    }

    /** 折り返す行の長さを揃えるか（{@code text-wrap-style: balance}）。 */
    static boolean balanced(Style st) {
        return st.inherited.textWrapStyle == PropertyKeywords.TextWrapStyle.BALANCE && st.facts.whiteSpace.wraps();
    }

    /** 組み直しても副作用の無い並び（float・流れの外の箱を含まない）か。 */
    private static boolean balanceable(InlineItems items, int segment) {
        for (int i = items.segmentStart(segment), end = items.segmentEnd(segment); i < end; i++) {
            byte k = items.kind(i);
            if (k == InlineItems.OOF || k == InlineItems.FLOAT) return false;
        }
        return true;
    }

    /**
     * {@code kids}（持ち主のスタイル {@code container}）の内在サイズ（内容ボックスの幅）。{@code firstLine} は容器の最初の行を含むか（字下げが掛かる）、
     * {@code ctx} は原子（インラインブロックほか）の内容の内在サイズの文脈。
     */
    public static MinMaxSizes minMax(List<BoxNode> kids, Style container, boolean firstLine, MinMaxContext ctx, LayoutSession s) {
        Content c = Content.of(kids, container);
        return new InlineMeasure(container, ctx, c.bidi, s).measure(c.items, firstLine);
    }

    /**
     * 箱 {@code owner} の {@code ::first-line} の背景を塗る、最初の行 {@code l} の範囲 {x, y, 幅, 高さ}（行の原点から。中身が無ければ null）: 根の
     * インラインの箱の分で、横は字下げを除いた行の中身、縦は {@code ::first-line} の書体の内容領域（行の高さではない。CSS Pseudo 4 §2.2・
     * CSS 2.2 §10.6.1。BX-345 ㉓。以前は字下げと行の高さの全体を塗った）。{@code availW} は内容の幅。
     */
    public static float[] firstLineBox(BoxNode owner, LineFragment l, float availW, LayoutSession s) {
        Style line = owner.firstLine();
        FontFace face = s.face(line);
        float asc = face.ascent(line.facts.fontStyle), h = asc + face.descent(line.facts.fontStyle);
        if (Baselines.central(line, s.writingMode())) asc = h / 2; // 中央のベースラインは em の箱の真ん中
        float indent = textIndent(owner.style, availW, s), w = l.width() - indent;
        return w > 0 && h > 0 ? new float[]{l.x() + (LineAlign.rtl(owner.style) ? 0 : indent), l.y() + l.baseline() - asc, w, h} : null;
    }

    /** {@code text-indent}（宣言が無ければ 0。% は {@code availW} が基準）。 */
    static float textIndent(Style st, float availW, LayoutSession s) {
        long v = st.inherited.textIndent;
        if (!io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength.isDeclared(v) || io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength.isKeyword(v)) return 0;
        return LayoutUnit.snap(CssLength.resolve(v, st.inherited.exprs, Float.isFinite(availW) ? availW : 0));
    }

    /** {@code from} より後ろで最初の折り返し候補の位置（無ければ {@code to}）。 */
    public static int nextBreak(String t, int from, int to, WordBreak wb, LineBreak lb) {
        for (int i = t.offsetByCodePoints(from, 1); i < to; i = t.offsetByCodePoints(i, 1)) {
            if (LineBreaker.canBreakBefore(t, i, wb, lb)) return i;
        }
        return to;
    }

    /**
     * 節の境目（前の節の最後の文字 {@code a}、次の節の最初の文字 {@code b}）が折り返しの機会か。文字の並びの中と同じ UAX #14
     * （{@link LineBreaker}。{@code word-break: keep-all} の和文・行頭禁則も効く）で決め、要素の境目そのものは機会にしない
     * （{@code h<span></span>ighway} は 1 語）。原子の後は表意文字と同じく機会。
     */
    static boolean breaksBetween(int a, int b, WordBreak wb, LineBreak lb) {
        if (a < 0 || b < 0) return false;
        if (a == ATOM_CHAR) return true;
        String pair = new StringBuilder(4).appendCodePoint(a).appendCodePoint(b).toString();
        return LineBreaker.canBreakBefore(pair, Character.charCount(a), wb, lb);
    }

    static boolean isBreak(BoxNode n) {
        return n.def.role() == ElementRole.BR;
    }

    /** {@code <wbr>}（折り返しの機会だけを作る要素）か。 */
    static boolean isWordBreakOpportunity(BoxNode n) {
        return n.def.role() == ElementRole.WBR;
    }

    /** インライン要素の左右の縁（{@code [始端, 終端]}）。 */
    static float[] edges(BoxNode n, float cbw, LayoutSession s) {
        BoxGeometry g = new BoxGeometry(n.style, cbw, s);
        return new float[]{g.mL + g.bL + g.pL, g.mR + g.bR + g.pR};
    }

    /**
     * タブの間隔（タブを書いた箱の {@code tab-size}。数なら空白の幅の倍数、長さならその px。既定は 8）。空白の幅は行を持つブロックの容器
     * {@code container} のもので、{@code letter-spacing}・{@code word-spacing} を含む（CSS Text 3 §4.2。BX-345 ⑰⑲。以前はタブを書いた箱の
     * 書体の空白で、大きな字の箱のタブの位置が行ごとにそろわなかった）。
     */
    static float tabWidth(TextRun.Metrics m, Style container, LayoutSession s) {
        TabSize ts = m.style().inherited.tabSize;
        float space = TextRun.spaceWidth(container, s.face(container), s);
        return ts == null ? 8 * space : ts.px(space);
    }

    /**
     * 行の左端から {@code x} にあるタブの次の位置（CSS Text 3 §4.2: タブの間隔の倍数。残りが空白の半分未満なら次の倍数）。
     * 位置は行の始点から測る（旧経路の {@code LineBuilder.tabLayout} と同じ）。
     */
    static float tabStop(float x, float tabW, float spaceW) {
        if (!(tabW > 0)) return x;
        float next = (float) (Math.floor((x + 0.01f) / tabW) + 1) * tabW;
        if (next - x < spaceW / 2) next += tabW;
        return next;
    }
}
