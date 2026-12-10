package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;

import java.util.Arrays;

/**
 * 段組の列に詰める単位（原子）の列（{@link Multicol}。M3c・M8-7）。列の幅で 1 回組んだ中身の断片木を文書の順に歩き、分けられる単位を
 * 上端・下端（組んだ中身の座標）の組で並べる。詰める側（{@link ColumnPacking}）は上端の順（{@link #order}）に原子ごとの始まる列と終わる列を
 * 決め、切り出す側（{@link ColumnSlicer}）は文書の順に番号を進めて（{@link #pos} で詰める順の位置を引く）、列ごとの断片を作る。
 *
 * <ul>
 *   <li>原子は、行・分けない箱（{@link #splittable} でない箱。中身の無い箱は高さで切れる {@link #breakable}）・箱の上の辺と下の辺
 *       （枠線とパディング。高さで切らない）・箱の中身の下の余り（指定した高さが中身より高い分。高さで切れる）。</li>
 *   <li>原子の直前の区切りの印: 強制（{@code break-before/after} の {@code column} など）・避ける（{@code avoid}・orphans/widows）・
 *       区切らない（辺の原子と隣の原子の間）。</li>
 *   <li>同じ整形コンテキストの子孫の {@code column-span: all} の箱（スパナー）は原子にせず、その位置で列の並びを分ける印を残す
 *       （{@link #spanAt}）。スパナーの祖先はスパナーの前と後ろで別々の断片になる。</li>
 *   <li>入れ子の段組の容器（{@link #nestable}）は 1 つの原子にし、その印（{@link ColumnNest}）を残す。詰める側は、列に丸ごと収まらなければ
 *       外側の列の高さで組み直させて、行ごとに列をまたがせる（M8-7 ①）。</li>
 * </ul>
 */
final class ColumnAtoms {
    /** 原子の上端と下端。 */
    float[] top = new float[16], bot = new float[16];
    /** 高さで切ってよい原子（中身の無い箱・中身の下の余り）。 */
    boolean[] cuttable = new boolean[16];
    /** 直前に強制の区切りがある原子。 */
    boolean[] forced = new boolean[16];
    /** 直前の区切りを避けたい原子（{@code break-*: avoid}・orphans/widows）。 */
    boolean[] avoid = new boolean[16];
    /** 直前で区切れない原子（辺の原子との間）。 */
    boolean[] glued = new boolean[16];
    /**
     * 高さで切ってよいが、{@code break-inside: avoid} の箱の中にある原子（列に丸ごと収まるなら切らない。{@link ColumnPacking}）。
     */
    boolean[] avoidCut = new boolean[16];
    int n;
    private boolean pendingForce, pendingAvoid, pendingGlue;
    /** 集めている {@code break-inside: avoid} の箱の最初の原子の番号（その後ろの原子の直前の区切りは避ける。外にいれば -1）。 */
    private int avoidFrom = -1;
    /** 文書の順で上端が戻る原子があり、詰める順を上端の順に並べ替えたか（{@link #order}）。 */
    private boolean parallel;
    /** 文書の順の番号 → 詰める順の位置と、その逆（{@link #order} で並べ替えたときだけ。無ければ同じ番号）。 */
    private int[] pos, doc;
    /** 入れ子の段組の原子の印（無ければ null。入れ子の段組を持つ中身だけが作る）。 */
    private ColumnNest[] nest;

    /** スパナーの数・スパナーの直前の原子の番号（列の並びの境）・スパナーの断片・その上端（組んだ中身の座標）。 */
    int spans;
    int[] spanAt = new int[2];
    LayoutFragment[] spanFrag = new LayoutFragment[2];
    float[] spanY = new float[2];
    /**
     * スパナーが前のスパナーと隣り合うか（間に列の並びが無い: 前のスパナーの後ろで、原子も箱の始まりも訪ねていない。M8-7 ④）。隣り合うスパナーの
     * 余白だけが相殺する（{@link Multicol#fragment}。WPT multicol-span-all-margin-001・-nested-001）。
     */
    boolean[] spanAdjacent = new boolean[2];
    /** 直前に訪ねたものがスパナーか（{@link #spanAdjacent} を決める）。 */
    private boolean afterSpan;
    /** 集めたスパナーの、列の幅で組んだ高さの和（指定した高さの箱の中のスパナーを数える）。 */
    private float spanHeight;
    /**
     * 段組の中の包含ブロックが置いた流れの外の箱を、釣り合わせに数える候補として渡す先（無ければ null）と、切り抜きか重なりの文脈を持つ祖先の
     * 深さ（その中の箱は分けないので数えない。{@link ColumnOof}。M8-7 ⑥）。
     */
    ColumnOof oofs;
    private int isolated;

    // ==========================================
    // 分け方の判定（読むのはレイアウトの入力だけ。描画だけの値で分け方を変えない）
    // ==========================================

    /**
     * 中身を列ごとに分けてよい箱か: 中身（行か子）か上下の辺を持つ {@link #fragmentable} な箱か、匿名の行の塊。分けた箱は原子を 1 つ以上持つ
     * （辺も中身も無い箱は {@link #breakable}）。float も分ける（中身は外の流れと並ぶ平行の流れ。{@link #order}）。流れの外の子（包含ブロックが
     * 置いた箱）・外側の {@code ::marker}・legend を持つ箱も分け、それらは上端の入る列の断片が持つ（{@link ColumnSlicer}。M8-7 ②）。
     */
    static boolean splittable(LayoutFragment f, LayoutSession s) {
        // 高さ 0 の箱も、下へはみ出す中身を持てば分ける（中身は列をまたぎ、箱の断片は高さ 0。WPT spanner-in-child-after-parallel-flow-004）。
        // 上へはみ出す中身（負の余白）だけなら分けない（WPT multicol-span-all-014）
        if ((f.height <= 0 && !overflowsBelow(f)) || sliced(f)) return false;
        if (f.box == null) return hasContent(f);
        return (hasContent(f) || f.insetTop > 0 || bottomEdge(f, s) > 0) && fragmentable(f, s);
    }

    /** 中身も辺も無い箱を高さで列の境に分けてよいか（背景だけの箱・高さを指定した空の箱。ブラウザと同じく列の高さで切る）。 */
    static boolean breakable(LayoutFragment f, LayoutSession s) {
        // break-inside: avoid の空の箱も切れる原子にし、列に丸ごと収まれば切らない（避けるのは好みで、収まらなければ分ける。CSS Fragmentation 3
        // §3.2。WPT css-break single-line-column-flex-fragmentation-015）
        // 流れの外の子だけを置いた箱も切る（置いた箱は上端の入る断片が持つか、列をまたげば器の並びで分ける。M8-7 ⑥。WPT css-break
        // out-of-flow-in-multicolumn-012）
        return f.box != null && !hasContent(f) && f.height > 0 && !sliced(f) && f.insetTop == 0 && bottomEdge(f, s) == 0
                && fragmentable(f, s);
    }

    /** 中身の下端が箱の内容ボックスの上端より下にあるか（高さ 0 の箱の中身が下へはみ出すか）。 */
    private static boolean overflowsBelow(LayoutFragment f) {
        if (!hasContent(f)) return false;
        float reach = Float.NEGATIVE_INFINITY;
        if (f.lines != null) for (LineFragment l : f.lines) reach = Math.max(reach, l.y() + l.height());
        if (f.flow != null) {
            float[] r = {reach};
            f.flow.forEach((c, cx, cy) -> r[0] = Math.max(r[0], cy + c.height));
            reach = r[0];
        }
        return reach > ColumnPacking.EPS;
    }

    static boolean hasContent(LayoutFragment f) {
        return (f.lines != null && f.lines.length > 0) || (f.flow != null && f.flow.size() > 0);
    }

    /**
     * ブロックの流れ・flex・grid・表（M8-7 ③）の箱で、スクロールコンテナでも段組の容器でも size containment でもない。上下の枠線・
     * パディングは持ってよい（切った辺は描き分ける。{@link BreakToken}）。{@code break-inside: avoid} の箱も分けるが、中の区切りは避ける
     * （{@link #avoidsInside}）。flex・grid・表の項目・行・セルは子の並びの位置のまま、上端の順に詰める平行の流れになる（{@link #order}）。
     */
    static boolean fragmentable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        FormattingEngine e = FormattingEngine.of(b, s.writingMode());
        boolean flows = e == BlockFlow.INSTANCE || e == FlexFlow.INSTANCE || e == GridFlow.INSTANCE || e == TableFlow.INSTANCE;
        return flows && !Multicol.is(b.style) && splitsInside(b.style);
    }

    private static boolean sliced(LayoutFragment f) {
        return f.space.breakToken() != null || f.space.fragmentainer() != null;
    }

    /**
     * 外側の列で行に分けてよい入れ子の段組の容器か（M8-7 ①）: 流れの中のブロック水準の段組の容器で、{@link #fragmentable} と同じく
     * スクロールコンテナでも {@code break-inside: avoid} でも size containment でもなく、他の付加の入力（表のセル・サブグリッド）を持たない。
     */
    static boolean nestable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        if (b == null || f.height <= 0 || f.oof != null || f.space.extras != null || !b.kind.blockLevel() || Floats.is(b) || OutOfFlow.is(b)) {
            return false;
        }
        return Multicol.is(b.style) && FormattingEngine.of(b, s.writingMode()) == BlockFlow.INSTANCE && splitsInside(b.style) && !avoidsInside(b.style);
    }

    /**
     * 中身を断片化の器で分けられる箱のスタイルか（スクロールコンテナ・size containment でない）。{@code overflow: clip} はスクロールコンテナで
     * ないので分ける（断片ごとに切り抜く）。
     */
    private static boolean splitsInside(Style st) {
        if (!clipOrVisible(st.facts.overflowX) || !clipOrVisible(st.facts.overflowY)) return false;
        return (st.facts.containment & ComputedStyle.CONTAIN_SIZE) == 0; // size containment の箱は断片化の単位として割れない（CSS Containment 2）
    }

    private static boolean clipOrVisible(Overflow o) {
        return o == Overflow.VISIBLE || o == Overflow.CLIP;
    }

    /** 中の区切りを避ける箱か（{@code break-inside: avoid}・{@code avoid-column}。avoid-page・avoid-region は列に効かない）。 */
    static boolean avoidsInside(Style st) {
        if (st.rare == null || st.rare.breakInside == null) return false;
        return switch (st.rare.breakInside) {
            case AUTO, AVOID_PAGE, AVOID_REGION -> false;
            case AVOID, AVOID_COLUMN -> true;
        };
    }

    /** 箱の高さ（論理のブロックの寸法）を指定した長さで決めたか（auto・内在の語でない）。 */
    static boolean specifiedHeight(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return false;
        long v = LogicalBox.height(f.box.style, s.writingMode());
        return CssLength.isDeclared(v) && !CssLength.isAuto(v) && !CssLength.isKeyword(v);
    }

    /**
     * flex・grid の容器の、内容ボックスの上端から最初の中身（項目・行）の上端までの空き（{@code align-content}・項目の余白。無ければ 0）。
     * ブロックの流れの子の間の余白と違い、区切りで切り捨てない空きで、列の下端で切れる原子にする（WPT css-break
     * multi-line-row-flex-fragmentation-036）。
     */
    static float leadingGap(LayoutFragment f, LayoutSession s) {
        if (f.box == null || f.flow == null || f.flow.size() == 0) return 0;
        FormattingEngine e = FormattingEngine.of(f.box, s.writingMode());
        if (e != FlexFlow.INSTANCE && e != GridFlow.INSTANCE) return 0;
        float[] top = {Float.POSITIVE_INFINITY};
        f.flow.forEach((c, cx, cy) -> top[0] = Math.min(top[0], cy));
        return top[0] > ColumnPacking.EPS && top[0] != Float.POSITIVE_INFINITY ? top[0] : 0;
    }

    /** 箱の高さ（論理のブロックの寸法）に上限 {@code max-height} を指定したか。 */
    static boolean maxHeight(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return false;
        long v = LogicalBox.maxHeight(f.box.style, s.writingMode());
        return CssLength.isDeclared(v) && !CssLength.isKeyword(v);
    }

    /** 箱の下の枠線とパディング（論理の下辺）。 */
    static float bottomEdge(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return 0;
        Style st = f.box.style;
        int wm = s.writingMode();
        return BoxGeometry.len(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s)
                + BoxGeometry.len(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s);
    }

    /**
     * 組んだ中身の座標での箱の高さ: 指定した高さは中のスパナー（列の幅で組んだ高さの和 {@code spans}）を数えない（スパナーは列の並びの外。
     * 指定した高さは列の中身だけが使う。WPT multicol-span-all-children-height-004a/006・non-adjacent-spanners-000）。中身で決まる高さは、
     * 列の幅で組んだときにスパナーを含めて数えている。集める側と切り出す側（{@link ColumnSlicer}）が同じ値を使う。
     */
    static float ownHeight(LayoutFragment f, float spans, LayoutSession s) {
        return f.height + (spans > 0 && specifiedHeight(f, s) ? spans : 0);
    }

    // ==========================================
    // 集める
    // ==========================================

    /**
     * {@code f}（組んだ中身の座標で上端 {@code y}）の原子を文書の順に集め、足した原子の下端の最大（無ければ {@code y}）を返す。
     * スパナーは段組の容器と同じ整形コンテキストで組んだ箱（{@link ConstraintSpace#IN_COLUMNS}。列の幅で組んだ流れが決めた印をそのまま読む）。
     * 上の枠線・パディングは最初の原子の前に、
     * 下の枠線・パディングは最後の原子の後ろに、それぞれ 1 つの辺の原子として足し、辺の原子と隣の原子の間は区切らない（強制の区切りのほか）。
     * 中身が内容ボックスの下端に届かなければ、その余り（指定した高さ）を高さで切れる原子にする。
     */
    float collect(LayoutFragment f, float y, LayoutSession s, Style parent) {
        if (f.box != null && f.space.inColumns() && Multicol.spanner(f.box)) {
            span(f, y);
            return y + f.height;
        }
        return collectBox(f, y, s, parent);
    }

    /**
     * 独立した整形コンテキストの根 {@code f} そのものの原子を、上端 0 から集める（根はスパナーの判定を通らず、中にスパナーは無い）。全幅に組んだ
     * スパナーを入れ子の段組の断片化の器の切れ目で分け（M8-7 ⑤）、列をまたぐ流れの外の箱を器の並びで分ける（{@link ColumnOof}。M8-7 ⑥）。
     */
    void collectWhole(LayoutFragment f, LayoutSession s) {
        collectBox(f, 0, s, f.box.style);
        order();
    }

    private float collectBox(LayoutFragment f, float y, LayoutSession s, Style parent) {
        afterSpan = false;
        boolean blockChild = f.box != null && f.box.kind.blockLevel() && !Floats.is(f.box) && !OutOfFlow.is(f.box);
        Style st = f.box != null ? f.box.style : parent;
        if (blockChild && st.rare != null) control(st.rare.breakBefore);
        float reach;
        boolean avoidHere = f.box != null && avoidFrom < 0 && avoidsInside(f.box.style);
        if (avoidHere) avoidFrom = n;
        boolean iso = ColumnOof.isolates(f);
        if (!splittable(f, s)) {
            boolean cut = breakable(f, s);
            add(y, y + f.height, cut);
            if (cut && avoidFrom >= 0) avoidCut[n - 1] = true;
            if (nestable(f, s)) nest(n - 1, new ColumnNest(f, s));
            reach = y + f.height;
            if (f.box != null && fragmentable(f, s)) candidates(f, y, iso, s); // 流れの外の子だけを置いた箱（ColumnSlicer#monolithic と同じ）
        } else {
            if (iso) isolated++;
            reach = collectInside(f, y, s, st);
            if (iso) isolated--;
            candidates(f, y, iso, s);
        }
        if (avoidHere) avoidFrom = -1;
        if (blockChild && st.rare != null) control(st.rare.breakAfter);
        return reach;
    }

    /** 箱 {@code f}（上端 {@code y}）が置いた流れの外の箱を、釣り合わせに数える候補にする（切り出す側 {@link ColumnSlicer} が分ける箱と同じ）。 */
    private void candidates(LayoutFragment f, float y, boolean iso, LayoutSession s) {
        if (oofs == null || f.oof == null || iso || isolated > 0) return;
        for (PlacedFragment p : f.oof) oofs.candidate(p, y + p.y());
    }

    private float collectInside(LayoutFragment f, float y, LayoutSession s, Style st) {
        float base = y + f.insetTop; // 内容ボックスの上端
        boolean contained = f.box != null && (f.box.style.facts.containment & ComputedStyle.CONTAIN_LAYOUT) != 0;
        int edgeTop = f.insetTop > 0 ? n : -1;
        float reach = base;
        if (edgeTop >= 0) {
            add(y, base, false);
            glueNext();
        }
        float gap = leadingGap(f, s);
        if (gap > 0) { // flex・grid の最初の項目の上の空き（揃え・余白）は列の下端で切ってよい
            add(base, base + gap, true);
            if (avoidFrom >= 0) avoidCut[n - 1] = true;
        }
        int firstContent = n, spansBefore = spans;
        float spanBefore = spanHeight;
        if (f.lines != null) {
            int ln = f.lines.length;
            int orphans = Math.max(1, (int) st.inherited.orphans), widows = Math.max(1, (int) st.inherited.widows);
            for (int k = 0; k < ln; k++) {
                LineFragment l = f.lines[k];
                // 行の間の区切りは先頭の orphans 行と末尾の widows 行を残す（CSS Fragmentation 3 §3.3）。満たせなければ避けるだけで、他に区切りが無ければ区切る
                if (k > 0 && (k < orphans || ln - k < widows)) avoidNext();
                add(base + l.y(), base + l.y() + l.height(), false);
                reach = Math.max(reach, base + l.y() + l.height());
            }
        }
        if (f.flow != null) {
            float[] r = {reach};
            f.flow.forEach((c, cx, cy) -> r[0] = Math.max(r[0], collect(c, base + cy, s, st)));
            reach = r[0];
        }
        // 最初の中身の原子が箱の最初の子のものか（最初の子がスパナーなら、その後ろの原子は別の列の並びにある）
        boolean firstIsLead = n > firstContent && !spannedAt(firstContent, spansBefore);
        if (firstIsLead) {
            // 最初の子の前の区切りは箱の前へ伝わる（CSS Fragmentation 3 §3.1）。layout containment の箱の外へは伝わらない（CSS Containment 2）
            if (contained) dropBefore(firstContent);
            else if (edgeTop >= 0) liftBefore(firstContent, edgeTop);
        }
        float edge = bottomEdge(f, s);
        float contentBottom = y + ownHeight(f, spanHeight - spanBefore, s) - edge;
        boolean content = n > firstContent;
        if (f.box != null && contentBottom - reach > ColumnPacking.EPS) {
            // 中身の下の余り（指定した高さ・min-height・相殺しない最後の余白）は列の下端で切ってよい
            boolean[] after = takePending(content && contained);
            add(reach, contentBottom, true);
            if (avoidFrom >= 0) avoidCut[n - 1] = true;
            restorePending(after);
            reach = contentBottom;
        }
        if (edge > 0) {
            // 最後の子の後ろの区切りは、下の辺の原子の後ろへ伝わる（contained なら捨てる）
            boolean[] after = takePending(content && contained);
            glueNext();
            add(reach, reach + edge, false);
            restorePending(after);
            reach += edge;
        } else if (content && contained) {
            takePending(true);
        }
        return reach;
    }

    // ==========================================
    // 原子と区切りの印
    // ==========================================

    /** スパナー {@code f}（上端 {@code y}）の位置で列の並びを分ける。区切りの保留は捨てる（スパナーそのものが区切り）。 */
    private void span(LayoutFragment f, float y) {
        if (spans == spanAt.length) {
            spanAt = Arrays.copyOf(spanAt, spans * 2);
            spanFrag = Arrays.copyOf(spanFrag, spans * 2);
            spanY = Arrays.copyOf(spanY, spans * 2);
        }
        if (spans == spanAdjacent.length) spanAdjacent = Arrays.copyOf(spanAdjacent, spans * 2);
        spanAdjacent[spans] = spans > 0 && afterSpan;
        afterSpan = true;
        spanHeight += f.height;
        spanAt[spans] = n;
        spanFrag[spans] = f;
        spanY[spans++] = y;
        pendingForce = pendingAvoid = pendingGlue = false;
    }

    private void nest(int atom, ColumnNest c) {
        if (nest == null) nest = new ColumnNest[Math.max(16, top.length)];
        if (atom >= nest.length) nest = Arrays.copyOf(nest, Math.max(atom + 1, nest.length * 2));
        nest[atom] = c;
    }

    /** 原子 {@code i} が入れ子の段組なら、その印（無ければ null）。 */
    ColumnNest nestAt(int i) {
        return nest != null && i < nest.length ? nest[i] : null;
    }

    /** {@code from} 番目以降のスパナーに、原子 {@code atom} の直前で列の並びを分けるものがあるか。 */
    private boolean spannedAt(int atom, int from) {
        for (int i = from; i < spans; i++) if (spanAt[i] == atom) return true;
        return false;
    }

    /** {@code f} が列の並びを分けたスパナーか（切り出す側が同じ判定を繰り返さずに読む）。 */
    boolean isSpanner(LayoutFragment f) {
        for (int i = 0; i < spans; i++) if (spanFrag[i] == f) return true;
        return false;
    }

    /** {@code break-before} / {@code break-after} の値を、次に足す原子の直前の区切りへ載せる。 */
    private void control(PropertyKeywords.BreakBetween v) {
        if (v == null) return;
        if (v.forcesColumn()) pendingForce = true;
        else if (v.avoidsColumn()) pendingAvoid = true;
    }

    private void avoidNext() {
        pendingAvoid = true;
    }

    /** 原子 {@code first} の直前の区切り（強制・回避）を、箱の上の辺の原子 {@code edge} の直前へ移す（最初の子の区切りが親の前の区切りになる）。 */
    private void liftBefore(int first, int edge) {
        if (forced[first]) {
            forced[edge] = true;
            forced[first] = false;
            glued[first] = true;
            avoid[edge] = false;
        } else if (avoid[first]) {
            avoid[edge] = true;
        }
    }

    /** 原子 {@code first} の直前の区切りを捨てる（layout containment の箱の中の最初の子の区切りは外へ伝わらない）。 */
    private void dropBefore(int first) {
        forced[first] = false;
        avoid[first] = false;
    }

    /** 次の原子へ載せる区切りの保留（強制・回避）を取り出して消す。{@code discard} なら捨てて、何も返さない（全て false）。 */
    private boolean[] takePending(boolean discard) {
        boolean[] r = {pendingForce, pendingAvoid};
        pendingForce = pendingAvoid = false;
        return discard ? new boolean[2] : r;
    }

    private void restorePending(boolean[] p) {
        pendingForce |= p[0];
        pendingAvoid |= p[1];
    }

    /** 次に足す原子の直前では区切らない（辺の原子と隣の原子の間。強制の区切りだけがここで区切れる）。 */
    private void glueNext() {
        pendingGlue = true;
    }

    void add(float t, float b, boolean c) {
        if (n == top.length) {
            top = Arrays.copyOf(top, n * 2);
            bot = Arrays.copyOf(bot, n * 2);
            cuttable = Arrays.copyOf(cuttable, n * 2);
            forced = Arrays.copyOf(forced, n * 2);
            avoid = Arrays.copyOf(avoid, n * 2);
            glued = Arrays.copyOf(glued, n * 2);
            avoidCut = Arrays.copyOf(avoidCut, n * 2);
        }
        top[n] = t;
        cuttable[n] = c;
        forced[n] = pendingForce;
        // 強制が避けるに勝つ（§3.1）。break-inside: avoid の箱の中の区切りも避ける（箱の最初の原子の前は箱の外の区切り。区切れない辺との間には
        // 付けない: 最初の子の区切りを箱の前へ移すとき〔liftBefore〕、箱の前の区切りまで避けることになる）
        avoid[n] = (pendingAvoid || (avoidFrom >= 0 && n > avoidFrom && !pendingGlue)) && !pendingForce;
        glued[n] = pendingGlue && !pendingForce;
        pendingForce = pendingAvoid = pendingGlue = false;
        afterSpan = false;
        bot[n++] = b;
    }

    /** 原子 {@code [from, to)} の下端の最大（無ければ負の無限）。 */
    float bottom(int from, int to) {
        float b = Float.NEGATIVE_INFINITY;
        for (int i = from; i < to; i++) b = Math.max(b, bot[i]);
        return b;
    }

    // ==========================================
    // 詰める順（M8-7 ②）
    // ==========================================

    /** 詰める順を上端の順に並べ替えたか（平行の流れ。詰める順が文書の順と違う）。 */
    boolean parallel() {
        return parallel;
    }

    /**
     * 集め終えた原子を詰める順に並べる: 文書の順で上端が戻る原子（分けた float の中身と、その横の外の流れ。高さを超えてはみ出す子の後ろの兄弟）が
     * あれば、列の並び（スパナーの間）ごとに上端の順（同じ上端は文書の順）にする。同じ高さの原子が同じ列に入る（列は組んだ中身の座標の窓）。
     * 原子の欄（上端・下端・区切りの印・入れ子の段組の印）は詰める順の位置で持ち、切り出す側は文書の順の番号を {@link #pos} で引く。スパナーの
     * 位置（列の並びの境）は並べ替えで変わらない。上端が戻らなければ何もしない（文書の順のまま）。
     */
    void order() {
        if (n < 2 || monotonic()) return;
        parallel = true;
        Integer[] byPos = new Integer[n];
        for (int i = 0; i < n; i++) byPos[i] = i;
        for (int g = 0; g <= spans; g++) {
            int from = g == 0 ? 0 : spanAt[g - 1], to = g < spans ? spanAt[g] : n;
            if (to - from > 1) Arrays.sort(byPos, from, to, (x, y) -> Float.compare(top[x], top[y])); // 安定な並べ替え
        }
        doc = new int[n];
        pos = new int[n];
        for (int p = 0; p < n; p++) {
            doc[p] = byPos[p];
            pos[byPos[p]] = p;
        }
        top = permute(top);
        bot = permute(bot);
        cuttable = permute(cuttable);
        forced = permute(forced);
        avoid = permute(avoid);
        glued = permute(glued);
        avoidCut = permute(avoidCut);
        if (nest != null) {
            ColumnNest[] by = new ColumnNest[n];
            for (int p = 0; p < n; p++) by[p] = nestAt(doc[p]);
            nest = by;
        }
    }

    /** どの列の並びでも、文書の順で上端が戻らないか。 */
    private boolean monotonic() {
        for (int g = 0; g <= spans; g++) {
            int from = g == 0 ? 0 : spanAt[g - 1], to = g < spans ? spanAt[g] : n;
            for (int i = from + 1; i < to; i++) if (top[i] < top[i - 1] - ColumnPacking.EPS) return false;
        }
        return true;
    }

    /** 文書の順で {@code d} 番目の原子の、詰める順の位置。 */
    int pos(int d) {
        return pos == null ? d : pos[d];
    }

    /** 詰める順の位置 {@code p} の原子の、文書の順の番号。 */
    int doc(int p) {
        return doc == null ? p : doc[p];
    }

    private float[] permute(float[] a) {
        float[] out = new float[a.length];
        for (int p = 0; p < n; p++) out[p] = a[doc[p]];
        return out;
    }

    private boolean[] permute(boolean[] a) {
        boolean[] out = new boolean[a.length];
        for (int p = 0; p < n; p++) out[p] = a[doc[p]];
        return out;
    }
}
