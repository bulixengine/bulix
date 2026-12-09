package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 段組（multicol。CSS Multicol 1。M3c）。{@link BlockFlow} が段組の容器の中身を列の幅で 1 回組み、その結果をここで列に分ける。
 *
 * <ul>
 *   <li>列の数と幅は §3（{@code column-count} と {@code column-width} の組み合わせ。{@code column-gap: normal} は 1em）。</li>
 *   <li>分けられる単位（原子）は、行と、分けない箱（{@link #splittable} でない箱）。原子を文書の順に上から詰め、列の高さに収まらなくなったら次の列へ
 *       （列の最初の原子は超えても置く）。中身の無い箱（{@link #breakable}。背景だけの箱など）は列の下端で高さで切り、残りを次の列の上端から続ける。{@code column-fill: balance}（既定）は列の数に収まる最小の高さを二分探索で求め、高さが確定していて
 *       {@code column-fill: auto} ならその高さまで順に埋める。列の数を超えた分は右へはみ出す列になる。</li>
 *   <li>途中で列をまたぐ箱は、列ごとの断片（同じ箱の断片が列の数だけある）に切り出す（{@link #part}）。切り出した断片は制約に印
 *       （{@link BreakToken}。前の列から続くか・次の列へ続くか）を持ち、次のフレームの照合で箱の全体の断片として使われない。シーンは断片ごとに層を作り、節から層を引く問いは 1 対多で答える。</li>
 *   <li>{@code column-span: all} の子は内容ボックスの幅で組み直して全幅に置き、その前後は別々の列の並びにする。</li>
 *   <li>{@code column-rule} は、どちらも中身のある列の間の中央に矩形を置く（{@link LayoutFragment#columnRules}。色は描画が読む）。</li>
 * </ul>
 *
 * <p>上下の枠線・パディングを持つ箱も途中で分ける（最初の原子の上と最後の原子の下に辺を足して区切らない。切った辺は持たない）。</p>
 *
 * <p>LIMITATION(制約): スクロールコンテナ・{@code break-inside: avoid}・流れの外の子や外側の
 * {@code ::marker} を持つ箱・flex・grid・表・置換要素は途中で分けない（列より高ければはみ出す）。{@code break-before} / {@code break-after}・
 * {@code orphans} / {@code widows}・入れ子の段組の断片化の連鎖は扱わない。流れの外の子孫の静的位置は列へ移さない。</p>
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

    /** 列に分けた結果（容器自身の行・子の並び・内容の高さ・列の間の線）。 */
    record Result(LineFragment[] lines, ChunkedFlow flow, float height, float[] rules) { }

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
        if (child == null || child.style.rare == null || child.style.rare.columnSpan != com.nishiyu.enderframelib.core.css.model.PropertyKeywords.ColumnSpan.ALL) return false;
        return child.kind.blockLevel() && !OutOfFlow.is(child) && !Floats.is(child) && !child.generated();
    }

    /**
     * 中身を列ごとに分けてよい箱か: 中身（行か子）を持つ {@link #fragmentable} な箱（float を除く）か、匿名の行の塊。分けた箱は中身の原子を
     * 1 つ以上持つ（持たない箱を中身で分けると列から消える。中身の無い箱は {@link #breakable}）。
     */
    static boolean splittable(LayoutFragment f, LayoutSession s) {
        if (!hasContent(f) || f.height <= 0 || f.oof != null || f.space.extras != null) return false;
        return f.box == null || (!Floats.is(f.box) && fragmentable(f, s));
    }

    /** 中身の無い箱を高さで列の境に分けてよいか（背景だけの箱・高さを指定した空の箱。ブラウザと同じく列の高さで切る）。 */
    static boolean breakable(LayoutFragment f, LayoutSession s) {
        // 枠線・パディングを持つ中身の無い箱は分けない（辺の中では区切れず、中身の高さは 0 か指定した高さ）
        return f.box != null && !hasContent(f) && f.height > 0 && f.oof == null && f.space.extras == null && f.insetTop == 0 && bottomEdge(f, s) == 0
                && fragmentable(f, s);
    }

    private static boolean hasContent(LayoutFragment f) {
        return (f.lines != null && f.lines.length > 0) || (f.flow != null && f.flow.size() > 0);
    }

    /**
     * ブロックの流れの箱で、スクロールコンテナでも段組の容器でも {@code break-inside: avoid} でもない。上下の枠線・パディングは持ってよい
     * （切った辺は描き分ける。{@link BreakToken}。M8-7）。読むのはレイアウトの入力だけ（描画だけの値で分け方を変えない）。
     */
    private static boolean fragmentable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        if (FormattingEngine.of(b, s.writingMode()) != BlockFlow.INSTANCE || is(b.style)) return false;
        Style st = b.style;
        if (!st.facts.overflowVisible()) return false;
        if ((st.facts.containment & ComputedStyle.CONTAIN_SIZE) != 0) return false; // size containment の箱は断片化の単位として割れない（CSS Containment 2）
        if (st.rare == null || st.rare.breakInside == null) return true;
        return switch (st.rare.breakInside) { // 列の中の分割を避けるのは avoid・avoid-column だけ（avoid-page・avoid-region は列に効かない）
            case AUTO, AVOID_PAGE, AVOID_REGION -> true;
            case AVOID, AVOID_COLUMN -> false;
        };
    }

    /** 箱の下の枠線とパディング（論理の下辺。最後の原子の下端へ足し、枠線とパディングを最後の行から離して区切らない）。 */
    private static float bottomEdge(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return 0;
        Style st = f.box.style;
        int wm = s.writingMode();
        return BoxGeometry.len(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s)
                + BoxGeometry.len(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s);
    }

    // ==========================================
    // 列に分ける
    // ==========================================

    /**
     * 列の幅で組んだ中身（容器自身の行 {@code lines}、または子の並び {@code flow}。内容ボックス基準）を列に分ける。{@code contentH} は組んだ中身の
     * 高さ、{@code limitH} は確定した内容ボックスの高さ（auto なら NaN）、{@code cw} は内容ボックスの幅（{@code column-span: all} の子を組む幅）、
     * {@code flags} は子に渡す制約の印。{@code insetL}・{@code insetT} は内容ボックスの左上（線を border-box 基準に置く）。
     */
    static Result fragment(BoxNode node, Columns c, LineFragment[] lines, ChunkedFlow flow, float contentH, float limitH, float cw,
                           int flags, float insetL, float insetT, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        boolean rtl = st.facts.rtl;
        boolean fillAuto = st.rare.columnFill == com.nishiyu.enderframelib.core.css.model.PropertyKeywords.ColumnFill.AUTO;
        float ruleW = ruleWidth(st, s);
        List<float[]> rules = new ArrayList<>();
        if (lines != null) {
            Atoms atoms = new Atoms();
            for (LineFragment l : lines) atoms.add(l.y(), l.y() + l.height(), false);
            Packing p = Packing.of(atoms, 0, limit(atoms, 0, c.count, limitH, fillAuto));
            LineFragment[] out = new LineFragment[lines.length];
            for (int i = 0; i < lines.length; i++) {
                LineFragment l = lines[i];
                int col = p.column(i);
                out[i] = l.at(l.x() + c.x(col, rtl), l.y() - p.cut(col));
            }
            addRules(rules, p.used(), c, rtl, 0, p.height(), ruleW, insetL, insetT);
            return new Result(out, null, LayoutUnit.snap(p.height()), rulesOf(rules));
        }
        if (flow == null) return new Result(null, null, contentH, null);
        // 子の並び（内容ボックス基準）を、全幅の子で区切った列の並びに分ける
        List<LayoutFragment> fs = new ArrayList<>();
        List<float[]> at = new ArrayList<>();
        flow.forEach((f, x, y) -> { fs.add(f); at.add(new float[]{x, y}); });
        Placed out = new Placed(fs.size());
        float cursor = 0, start = 0; // cursor: 置いた高さ（最終の座標）・start: 次の列の並びが始まる組んだ中身の座標
        float limit = Float.NaN;
        boolean spans = false;
        for (LayoutFragment f : fs) spans |= f.box != null && spanner(f.box);
        int i = 0;
        while (i <= fs.size()) {
            int j = i;
            while (j < fs.size() && !(fs.get(j).box != null && spanner(fs.get(j).box))) j++;
            Atoms atoms = new Atoms();
            for (int k = i; k < j; k++) collect(fs.get(k), at.get(k)[1], atoms, s, st);
            float end = start;
            if (atoms.n > 0) {
                Packing p = Packing.of(atoms, start, limit(atoms, start, c.count, spans ? Float.NaN : limitH, fillAuto));
                for (int col = 0; col < p.used(); col++) {
                    Cut k = new Cut(p.first(col), p.last(col), p.cut(col), p.end(col));
                    float dx = c.x(col, rtl);
                    for (int q = i; q < j; q++) {
                        LayoutFragment part = part(fs.get(q), at.get(q)[1], k, s);
                        if (part != null) out.add(part, at.get(q)[0] + dx, cursor + k.top - p.cut(col));
                    }
                }
                addRules(rules, p.used(), c, rtl, cursor, p.height(), ruleW, insetL, insetT);
                cursor += p.height();
                end = atoms.bottom();
            }
            if (j == fs.size()) {
                cursor += Math.max(0, contentH - Math.max(end, start)); // 最後の子の下の余白
                break;
            }
            // 全幅の子: 列の幅で組んだ位置との差（前の中身との余白の相殺）を保ち、内容ボックスの幅で組み直す
            LayoutFragment narrow = fs.get(j);
            float ny = at.get(j)[1];
            ConstraintSpace wide = s.space(cw, Float.NaN, Float.NaN, narrow.space.percentHeightBase, narrow.space.availableBlockSize, flags);
            LayoutFragment full = s.cache().layout(narrow.box, wide, priorOf(prior, narrow.box), s);
            float y = cursor + Math.max(0, ny - Math.max(end, start));
            out.add(full, full.marginLeft, y);
            cursor = y + full.height;
            start = ny + narrow.height;
            i = j + 1;
        }
        return new Result(null, out.flow(s.space(c.width, Float.NaN, Float.NaN, Float.NaN, flags)), LayoutUnit.snap(cursor), rulesOf(rules));
    }

    /** 前回の容器の断片から、全幅に組んだ子の断片を引く（無ければ null。切り出した断片は照合で外れる）。 */
    private static LayoutFragment priorOf(LayoutFragment prior, BoxNode child) {
        if (prior == null || prior.flow == null) return null;
        for (FlowChunk fc : prior.flow.chunks) {
            for (LayoutFragment f : fc.frags) if (f.box != null && f.box.node == child.node && f.box.pseudo == child.pseudo) return f;
        }
        return null;
    }

    /** 列の高さの上限（列に収まる最小の高さ、または確定した高さ）。 */
    private static float limit(Atoms atoms, float start, int count, float limitH, boolean fillAuto) {
        if (!Float.isNaN(limitH) && fillAuto) return Math.max(limitH, 0.01f);
        float balanced = balanced(atoms, start, count);
        return Float.isNaN(limitH) ? balanced : Math.min(balanced, Math.max(limitH, 0.01f));
    }

    /** 列の数 {@code count} に収まる最小の列の高さ（二分探索）。 */
    private static float balanced(Atoms atoms, float start, int count) {
        float total = atoms.bottom() - start;
        if (count <= 1) return total;
        float lo = total / count, hi = total;
        if (Packing.columns(atoms, start, lo) <= count) return lo;
        for (int i = 0; i < 24 && hi - lo > 0.01f; i++) {
            float mid = (lo + hi) / 2;
            if (Packing.columns(atoms, start, mid) <= count) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    /**
     * {@code f}（組んだ中身の座標で上端 {@code y}）の原子を文書の順に集める。上の枠線・パディングは最初の原子の前に、下の枠線・パディングは
     * 最後の原子の後ろに、それぞれ 1 つの原子（辺の原子。高さで切らない）として足す。辺の原子と隣の原子の間は区切りを避ける（箱の上端と最初の行の間・
     * 最後の行と箱の下端の間では、強制の区切りのほかは区切らない）ので、辺だけが列の端に取り残されない。
     */
    private static void collect(LayoutFragment f, float y, Atoms atoms, LayoutSession s, Style parent) {
        boolean blockChild = f.box != null && f.box.kind.blockLevel() && !Floats.is(f.box) && !OutOfFlow.is(f.box);
        Style st = f.box != null ? f.box.style : parent;
        if (blockChild && st.rare != null) atoms.control(st.rare.breakBefore);
        if (!splittable(f, s)) {
            atoms.add(y, y + f.height, breakable(f, s));
        } else {
            float base = y + f.insetTop; // 内容ボックスの上端
            boolean contained = f.box != null && (f.box.style.facts.containment & ComputedStyle.CONTAIN_LAYOUT) != 0;
            int edgeTop = f.insetTop > 0 ? atoms.n : -1;
            if (edgeTop >= 0) {
                atoms.add(y, base, false);
                atoms.glueNext();
            }
            int firstContent = atoms.n;
            if (f.lines != null) {
                int n = f.lines.length;
                int orphans = Math.max(1, (int) st.inherited.orphans), widows = Math.max(1, (int) st.inherited.widows);
                for (int k = 0; k < n; k++) {
                    LineFragment l = f.lines[k];
                    // 行の間の区切りは先頭の orphans 行と末尾の widows 行を残す（CSS Fragmentation 3 §3.3）。満たせなければ避けるだけで、他に区切りが無ければ区切る
                    if (k > 0 && (k < orphans || n - k < widows)) atoms.avoidNext();
                    atoms.add(base + l.y(), base + l.y() + l.height(), false);
                }
            }
            if (f.flow != null) f.flow.forEach((c, cx, cy) -> collect(c, base + cy, atoms, s, st));
            boolean content = atoms.n > firstContent;
            if (content) {
                // 最初の子の前の区切りは箱の前へ伝わる（CSS Fragmentation 3 §3.1）。layout containment の箱の外へは伝わらない（CSS Containment 2）
                if (contained) atoms.dropBefore(firstContent);
                else if (edgeTop >= 0) atoms.liftBefore(firstContent, edgeTop);
            }
            float edge = bottomEdge(f, s);
            if (edge > 0) {
                // 最後の子の後ろの区切りは、下の辺の原子の後ろへ伝わる（contained なら捨てる）
                boolean[] after = atoms.takePending(content && contained);
                atoms.glueNext();
                atoms.addAfterLast(edge);
                atoms.restorePending(after);
            } else if (content && contained) {
                atoms.takePending(true);
            }
        }
        if (blockChild && st.rare != null) atoms.control(st.rare.breakAfter);
    }

    /**
     * 1 つの列が持つ原子の範囲 {@code [lo, hi)} と、列の上端・下端にあたる組んだ中身の座標（下端は次の列が原子を切って始まるときだけ有限。
     * 切った原子は両方の列が持つ）。{@code next} は次に訪ねる原子の通し番号。
     */
    private static final class Cut {
        final int lo, hi;
        final float cut, end;
        int next;
        /** 直前に {@link #part} が返した断片の上端（組んだ中身の座標）。 */
        float top;

        Cut(int lo, int hi, float cut, float end) {
            this.lo = lo;
            this.hi = hi;
            this.cut = cut;
            this.end = end;
        }

        boolean holds(int i) {
            return i >= lo && i < hi;
        }
    }

    /**
     * {@code f}（組んだ中身の座標で上端 {@code y}）のうち、列 {@code k} の原子を持つ部分。全部を持てば {@code f} のまま、一部なら切り出した断片、
     * 持たなければ null。上端は {@code k.top} へ書く。原子の通し番号は {@link #collect} と同じ順に進める。切り出した断片は、前の断片から続く
     * （{@code resumed}）なら上の枠線・パディングを、次の断片へ続く（{@code continues}）なら下の枠線・パディングを持たない（描き分けは描画が
     * 印から。{@code box-decoration-break: slice}）。
     */
    private static LayoutFragment part(LayoutFragment f, float y, Cut k, LayoutSession s) {
        if (!splittable(f, s)) {
            if (!k.holds(k.next++)) return null;
            float t = Math.max(y, k.cut), b = Math.min(y + f.height, k.end);
            if (!breakable(f, s) || (t <= y && b >= y + f.height)) {
                k.top = y;
                return f;
            }
            k.top = t; // 高さで切った中身の無い箱の、この列の分
            BreakToken token = new BreakToken(t - y, t > y, b < y + f.height);
            return new LayoutFragment(f.box, f.space.withBreakToken(token), f.width, LayoutUnit.snap(Math.max(0, b - t)), f.marginLeft,
                    0, 0, 0, 0, f.insetLeft, 0, false, null, null, null, null, Float.NaN, Floats.Space.EMPTY, null);
        }
        int first = k.next;
        float base = y + f.insetTop; // 内容ボックスの上端（切る前）
        boolean topHeld = f.insetTop > 0 && k.holds(k.next++); // 上の辺の原子
        List<LineFragment> lines = null;
        float lastBottom = topHeld ? base : Float.NEGATIVE_INFINITY;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                if (!k.holds(k.next++)) continue;
                if (lines == null) lines = new ArrayList<>();
                lines.add(l);
                lastBottom = Math.max(lastBottom, base + l.y() + l.height());
            }
        }
        Placed kids = null;
        if (f.flow != null) {
            Placed p = new Placed(4);
            float[] last = {lastBottom};
            f.flow.forEach((c, cx, cy) -> {
                LayoutFragment cp = part(c, base + cy, k, s);
                if (cp == null) return;
                p.add(cp, cx, k.top);
                last[0] = Math.max(last[0], k.top + cp.height);
            });
            lastBottom = last[0];
            if (p.n > 0) kids = p;
        }
        boolean bottomHeld = bottomEdge(f, s) > 0 && k.holds(k.next++); // 下の辺の原子
        if (lines == null && kids == null && !topHeld && !bottomHeld) return null;
        boolean starts = first >= k.lo, ends = k.next <= k.hi;
        if (starts && ends) {
            k.top = y;
            return f;
        }
        float o = starts ? y : k.cut; // 前の列から続く断片は列の上端から
        float inset = starts ? f.insetTop : 0; // 上の枠線・パディングは箱の先頭の断片だけが持つ
        float h = ends ? y + f.height - o : Math.max(0, lastBottom - o);
        LineFragment[] ls = null;
        if (lines != null) {
            ls = new LineFragment[lines.size()];
            for (int i = 0; i < ls.length; i++) {
                LineFragment l = lines.get(i);
                ls[i] = l.at(l.x(), base + l.y() - o - inset);
            }
        }
        ChunkedFlow flow = null;
        if (kids != null) {
            for (int i = 0; i < kids.n; i++) kids.y[i] -= o + inset;
            flow = kids.flow(f.space);
        }
        k.top = o;
        return new LayoutFragment(f.box, f.space.withBreakToken(new BreakToken(o - y, !starts, !ends)), f.width, LayoutUnit.snap(h), f.marginLeft, 0, 0, 0, 0,
                f.insetLeft, inset, false, flow, ls, null, null, Float.NaN, Floats.Space.EMPTY, null);
    }

    // ==========================================
    // 列の間の線
    // ==========================================

    /** {@code column-rule} の幅（線の種類が none・hidden なら 0）。 */
    private static float ruleWidth(Style st, LayoutSession s) {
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

    /** 中身のある {@code used} 列の間に線の矩形を足す（border-box 基準）。 */
    private static void addRules(List<float[]> out, int used, Columns c, boolean rtl, float top, float height, float ruleW,
                                 float insetL, float insetT) {
        if (ruleW <= 0 || height <= 0) return;
        for (int k = 1; k < used; k++) {
            float center = c.x(rtl ? k : k - 1, rtl) + c.width + c.gap / 2; // 列 k-1 と列 k の間（rtl は列 k の右）
            out.add(new float[]{insetL + center - ruleW / 2, insetT + top, ruleW, height});
        }
    }

    private static float[] rulesOf(List<float[]> rules) {
        if (rules.isEmpty()) return null;
        float[] out = new float[rules.size() * 4];
        for (int i = 0; i < rules.size(); i++) System.arraycopy(rules.get(i), 0, out, i * 4, 4);
        return out;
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

    // ==========================================
    // 作業域
    // ==========================================

    /** 原子の上端と下端（組んだ中身の座標。文書の順）と、高さで切ってよいか。 */
    private static final class Atoms {
        float[] top = new float[16], bot = new float[16];
        boolean[] cuttable = new boolean[16];
        /** 直前に強制の区切り（{@code break-before/after: column} など）がある原子。 */
        boolean[] forced = new boolean[16];
        /** 直前の区切りを避けたい原子（{@code break-*: avoid}・orphans/widows）。 */
        boolean[] avoid = new boolean[16];
        /** 直前で区切れない原子（辺の原子との間）。 */
        boolean[] glued = new boolean[16];
        int n;
        private boolean pendingForce, pendingAvoid, pendingGlue;
        /** 最後の原子の直後に、高さ {@code h} の原子（箱の下の辺。切らない）を足す。 */
        void addAfterLast(float h) {
            float b = n == 0 ? 0 : bot[n - 1];
            add(b, b + h, false);
        }

        /** {@code break-before} / {@code break-after} の値を、次に足す原子の直前の区切りへ載せる。 */
        void control(PropertyKeywords.BreakBetween v) {
            if (v == null) return;
            if (v.forcesColumn()) pendingForce = true;
            else if (v.avoidsColumn()) pendingAvoid = true;
        }

        void avoidNext() {
            pendingAvoid = true;
        }

        /** 次に足す原子 {@code first} の直前の区切り（強制・回避）を、箱の上の辺の原子 {@code edge} の直前へ移す（最初の子の区切りが親の前の区切りになる）。 */
        void liftBefore(int first, int edge) {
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
        void dropBefore(int first) {
            forced[first] = false;
            avoid[first] = false;
        }

        /** 次の原子へ載せる区切りの保留（強制・回避）を取り出して消す。{@code discard} なら捨てて、何も返さない（全て false）。 */
        boolean[] takePending(boolean discard) {
            boolean[] r = {pendingForce, pendingAvoid};
            pendingForce = pendingAvoid = false;
            return discard ? new boolean[2] : r;
        }

        void restorePending(boolean[] p) {
            pendingForce |= p[0];
            pendingAvoid |= p[1];
        }

        /** 次に足す原子の直前では区切らない（辺の原子と隣の原子の間。強制の区切りだけがここで区切れる）。 */
        void glueNext() {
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

        float bottom() {
            float b = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < n; i++) b = Math.max(b, bot[i]);
            return b;
        }
    }

    /**
     * 原子を列の高さ {@code limit} で上から詰めた結果: 原子ごとの始まる列と、列ごとの原子の範囲 {@code [first, last)}・上端・下端（次の列が原子を
     * 切って始まるときの切った位置。それ以外は無限）。高さで切ってよい原子は列の下端で切り、残りを次の列の上端から続ける。
     */
    private record Packing(int[] col, int[] firsts, int[] lasts, float[] cuts, float[] ends, int used, float height) {
        private static final float EPS = 0.01f;
        /** 列の数の上限（低い列に高い原子を切って詰めるときの止め）。 */
        private static final int MAX_COLUMNS = 1000;

        static Packing of(Atoms a, float start, float limit) {
            int[] col = new int[a.n];
            IntSeq firsts = new IntSeq(), lasts = new IntSeq();
            FloatSeq cuts = new FloatSeq(), ends = new FloatSeq(), bottoms = new FloatSeq();
            float cut = start;
            boolean placed = false;
            firsts.add(0);
            cuts.add(start);
            bottoms.add(start);
            for (int i = 0; i < a.n; i++) {
                while (firsts.n < MAX_COLUMNS) {
                    int colFirst = firsts.v[firsts.n - 1];
                    boolean cutsHere = a.cuttable[i] && a.top[i] < cut + limit - EPS;
                    boolean force = a.forced[i] && i > colFirst; // 強制の区切り
                    boolean over = i > colFirst && a.bot[i] - cut > limit + EPS && !cutsHere; // 収まらない
                    if (!force && !over) break;
                    int brk = i;
                    if (!force) {
                        // 避けたい区切りは、前の区切れる位置まで戻す。戻れなければ避けるのをやめ、それでも辺の原子との間（区切れない）しか無ければ区切らない
                        while (brk > colFirst && (a.avoid[brk] || a.glued[brk])) brk--;
                        if (brk <= colFirst) {
                            brk = i;
                            while (brk > colFirst && a.glued[brk]) brk--;
                            if (brk <= colFirst) break;
                        }
                    }
                    lasts.add(brk); // 次の列の上端から
                    ends.add(Float.POSITIVE_INFINITY);
                    bottoms.v[firsts.n - 1] = cuts.v[firsts.n - 1];
                    for (int q = colFirst; q < brk; q++) bottoms.v[firsts.n - 1] = Math.max(bottoms.v[firsts.n - 1], a.bot[q]);
                    cut = a.top[brk];
                    firsts.add(brk);
                    cuts.add(cut);
                    bottoms.add(cut);
                    for (int q = brk; q < i; q++) {
                        col[q] = firsts.n - 1;
                        bottoms.max(a.bot[q]);
                    }
                }
                col[i] = firsts.n - 1;
                while (a.cuttable[i] && a.bot[i] - cut > limit + EPS && firsts.n < MAX_COLUMNS) { // 列の下端で切って次の列へ続ける
                    float y = cut + limit;
                    bottoms.max(y);
                    lasts.add(i + 1);
                    ends.add(y);
                    cut = y;
                    firsts.add(i);
                    cuts.add(cut);
                    bottoms.add(cut);
                }
                bottoms.max(a.bot[i]);
                placed = true;
            }
            lasts.add(a.n);
            ends.add(Float.POSITIVE_INFINITY);
            int used = firsts.n;
            float h = 0;
            for (int c = 0; c < used; c++) h = Math.max(h, bottoms.v[c] - cuts.v[c]);
            return new Packing(col, firsts.array(), lasts.array(), cuts.array(), ends.array(), used, h);
        }

        /** 列の高さ {@code limit} で詰めたときの列の数。 */
        static int columns(Atoms a, float start, float limit) {
            return of(a, start, limit).used;
        }

        int column(int atom) {
            return col[atom];
        }

        int first(int column) {
            return firsts[column];
        }

        int last(int column) {
            return lasts[column];
        }

        float cut(int column) {
            return cuts[column];
        }

        float end(int column) {
            return ends[column];
        }
    }

    /** 伸びる int の並び（詰める間だけの作業域）。 */
    private static final class IntSeq {
        int[] v = new int[8];
        int n;

        void add(int x) {
            if (n == v.length) v = Arrays.copyOf(v, n * 2);
            v[n++] = x;
        }

        int[] array() {
            return Arrays.copyOf(v, n);
        }
    }

    /** 伸びる float の並び（詰める間だけの作業域）。 */
    private static final class FloatSeq {
        float[] v = new float[8];
        int n;

        void add(float x) {
            if (n == v.length) v = Arrays.copyOf(v, n * 2);
            v[n++] = x;
        }

        /** 最後の値を {@code x} との大きい方にする。 */
        void max(float x) {
            v[n - 1] = Math.max(v[n - 1], x);
        }

        float[] array() {
            return Arrays.copyOf(v, n);
        }
    }

    /** 置いた断片の並び（1 つの塊の流れにする）。 */
    private static final class Placed {
        LayoutFragment[] f;
        float[] x, y;
        int n;

        Placed(int cap) {
            f = new LayoutFragment[Math.max(1, cap)];
            x = new float[f.length];
            y = new float[f.length];
        }

        void add(LayoutFragment frag, float px, float py) {
            if (n == f.length) {
                f = Arrays.copyOf(f, n * 2);
                x = Arrays.copyOf(x, n * 2);
                y = Arrays.copyOf(y, n * 2);
            }
            f[n] = frag;
            x[n] = px;
            y[n++] = LayoutUnit.snap(py);
        }

        /** 内容ボックス基準の位置のまま 1 つの塊の流れにする（塊は使い回さない。先頭の余白の相殺の補正も無い）。 */
        ChunkedFlow flow(ConstraintSpace space) {
            float h = 0;
            for (int i = 0; i < n; i++) h = Math.max(h, y[i] + f[i].height);
            FlowChunk fc = new FlowChunk(null, space, Arrays.copyOf(f, n), Arrays.copyOf(x, n), Arrays.copyOf(y, n), LayoutUnit.snap(h),
                    0, 0, 0, 0, false, null, null, 0);
            return new ChunkedFlow(new FlowChunk[]{fc}, new float[]{0}, 0, false);
        }
    }
}
