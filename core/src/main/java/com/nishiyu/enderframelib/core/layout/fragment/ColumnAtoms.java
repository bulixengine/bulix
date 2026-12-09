package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;

import java.util.Arrays;

/**
 * 段組の列に詰める単位（原子）の列（{@link Multicol}。M3c・M8-7）。列の幅で 1 回組んだ中身の断片木を文書の順に歩き、分けられる単位を
 * 上端・下端（組んだ中身の座標）の組で並べる。詰める側（{@link ColumnPacking}）は原子の通し番号で列の範囲を決め、切り出す側
 * （{@link ColumnSlicer}）は同じ順に番号を進めて、列ごとの断片を作る。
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
    int n;
    private boolean pendingForce, pendingAvoid, pendingGlue;
    /** 入れ子の段組の原子の印（無ければ null。入れ子の段組を持つ中身だけが作る）。 */
    private ColumnNest[] nest;

    /** スパナーの数・スパナーの直前の原子の番号（列の並びの境）・スパナーの断片・その上端（組んだ中身の座標）。 */
    int spans;
    int[] spanAt = new int[2];
    LayoutFragment[] spanFrag = new LayoutFragment[2];
    float[] spanY = new float[2];

    // ==========================================
    // 分け方の判定（読むのはレイアウトの入力だけ。描画だけの値で分け方を変えない）
    // ==========================================

    /**
     * 中身を列ごとに分けてよい箱か: 中身（行か子）か上下の辺を持つ {@link #fragmentable} な箱（float を除く）か、匿名の行の塊。分けた箱は原子を
     * 1 つ以上持つ（辺も中身も無い箱は {@link #breakable}）。
     */
    static boolean splittable(LayoutFragment f, LayoutSession s) {
        if (f.height <= 0 || f.oof != null || f.space.extras != null) return false;
        if (f.box == null) return hasContent(f);
        return (hasContent(f) || f.insetTop > 0 || bottomEdge(f, s) > 0) && !Floats.is(f.box) && fragmentable(f, s);
    }

    /** 中身も辺も無い箱を高さで列の境に分けてよいか（背景だけの箱・高さを指定した空の箱。ブラウザと同じく列の高さで切る）。 */
    static boolean breakable(LayoutFragment f, LayoutSession s) {
        return f.box != null && !hasContent(f) && f.height > 0 && f.oof == null && f.space.extras == null && f.insetTop == 0 && bottomEdge(f, s) == 0
                && fragmentable(f, s);
    }

    static boolean hasContent(LayoutFragment f) {
        return (f.lines != null && f.lines.length > 0) || (f.flow != null && f.flow.size() > 0);
    }

    /**
     * ブロックの流れの箱で、スクロールコンテナでも段組の容器でも {@code break-inside: avoid} でも size containment でもない。上下の枠線・
     * パディングは持ってよい（切った辺は描き分ける。{@link BreakToken}）。
     */
    private static boolean fragmentable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        return FormattingEngine.of(b, s.writingMode()) == BlockFlow.INSTANCE && !Multicol.is(b.style) && breaksInside(b.style);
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
        return Multicol.is(b.style) && FormattingEngine.of(b, s.writingMode()) == BlockFlow.INSTANCE && breaksInside(b.style);
    }

    /** 中身を断片化の器で分けてよい箱のスタイルか（スクロールコンテナ・size containment・{@code break-inside: avoid} でない）。 */
    private static boolean breaksInside(Style st) {
        if (!st.facts.overflowVisible()) return false;
        if ((st.facts.containment & ComputedStyle.CONTAIN_SIZE) != 0) return false; // size containment の箱は断片化の単位として割れない（CSS Containment 2）
        if (st.rare == null || st.rare.breakInside == null) return true;
        return switch (st.rare.breakInside) { // 列の中の分割を避けるのは avoid・avoid-column だけ（avoid-page・avoid-region は列に効かない）
            case AUTO, AVOID_PAGE, AVOID_REGION -> true;
            case AVOID, AVOID_COLUMN -> false;
        };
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
     * 子孫のスパナーを探してよい箱の中か: 段組の容器と同じ整形コンテキストで（独立した整形コンテキストの中のスパナーは列をまたがない。§6.1）、
     * {@code fixed} の包含ブロック（{@code transform}・{@code filter}・{@code contain: paint / layout} など）でもない（§2。WPT multicol-span-all-010）。
     */
    private static boolean passesSpanners(LayoutFragment f) {
        if (f.box == null) return true;
        Style st = f.box.style;
        return !BoxGeometry.establishesBfc(st) && !st.facts.containsFixed;
    }

    // ==========================================
    // 集める
    // ==========================================

    /**
     * {@code f}（組んだ中身の座標で上端 {@code y}）の原子を文書の順に集め、足した原子の下端の最大（無ければ {@code y}）を返す。
     * {@code spanning} は {@code f} がスパナーになれる位置か（段組の容器と同じ整形コンテキスト）。上の枠線・パディングは最初の原子の前に、
     * 下の枠線・パディングは最後の原子の後ろに、それぞれ 1 つの辺の原子として足し、辺の原子と隣の原子の間は区切らない（強制の区切りのほか）。
     * 中身が内容ボックスの下端に届かなければ、その余り（指定した高さ）を高さで切れる原子にする。
     */
    float collect(LayoutFragment f, float y, LayoutSession s, Style parent, boolean spanning) {
        if (spanning && f.box != null && Multicol.spanner(f.box)) {
            span(f, y);
            return y + f.height;
        }
        boolean blockChild = f.box != null && f.box.kind.blockLevel() && !Floats.is(f.box) && !OutOfFlow.is(f.box);
        Style st = f.box != null ? f.box.style : parent;
        if (blockChild && st.rare != null) control(st.rare.breakBefore);
        float reach;
        if (!splittable(f, s)) {
            add(y, y + f.height, breakable(f, s));
            if (nestable(f, s)) nest(n - 1, new ColumnNest(f, s));
            reach = y + f.height;
        } else {
            reach = collectInside(f, y, s, st, spanning && passesSpanners(f));
        }
        if (blockChild && st.rare != null) control(st.rare.breakAfter);
        return reach;
    }

    private float collectInside(LayoutFragment f, float y, LayoutSession s, Style st, boolean spanning) {
        float base = y + f.insetTop; // 内容ボックスの上端
        boolean contained = f.box != null && (f.box.style.facts.containment & ComputedStyle.CONTAIN_LAYOUT) != 0;
        int edgeTop = f.insetTop > 0 ? n : -1;
        float reach = base;
        if (edgeTop >= 0) {
            add(y, base, false);
            glueNext();
        }
        int firstContent = n, spansBefore = spans;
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
            f.flow.forEach((c, cx, cy) -> r[0] = Math.max(r[0], collect(c, base + cy, s, st, spanning)));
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
        float contentBottom = y + f.height - edge;
        boolean content = n > firstContent;
        if (f.box != null && contentBottom - reach > ColumnPacking.EPS) {
            // 中身の下の余り（指定した高さ・min-height・相殺しない最後の余白）は列の下端で切ってよい
            boolean[] after = takePending(content && contained);
            add(reach, contentBottom, true);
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
        }
        top[n] = t;
        cuttable[n] = c;
        forced[n] = pendingForce;
        avoid[n] = pendingAvoid && !pendingForce; // 強制が避けるに勝つ（§3.1）
        glued[n] = pendingGlue && !pendingForce;
        pendingForce = pendingAvoid = pendingGlue = false;
        bot[n++] = b;
    }

    /** 原子 {@code [from, to)} の下端の最大（無ければ負の無限）。 */
    float bottom(int from, int to) {
        float b = Float.NEGATIVE_INFINITY;
        for (int i = from; i < to; i++) b = Math.max(b, bot[i]);
        return b;
    }
}
