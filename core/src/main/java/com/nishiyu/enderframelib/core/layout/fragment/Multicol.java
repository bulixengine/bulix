package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.css.model.PropertyKeywords;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

/**
 * 段組（multicol。CSS Multicol 1。M3c・M8-7）。{@link BlockFlow} が段組の容器の中身を列の幅で 1 回組み、その結果をここで列に分ける。
 *
 * <ul>
 *   <li>列の数と幅は §3（{@code column-count} と {@code column-width} の組み合わせ。{@code column-gap: normal} は 1em）。</li>
 *   <li>組んだ中身を分けられる単位（原子。{@link ColumnAtoms}）の列にし、上端の順に上から詰める（{@link ColumnPacking}。列は組んだ中身の座標の
 *       窓で、float の中身と横の外の流れは同じ窓で切れる。M8-7 ②）。{@code column-fill: balance}
 *       （既定）は列の数に収まる最小の高さを二分探索で求め、高さが確定していて {@code column-fill: auto} ならその高さまで順に埋める。列の数を超えた分は
 *       右へはみ出す列になる。</li>
 *   <li>途中で列をまたぐ箱は、列ごとの断片に切り出す（{@link ColumnSlicer}）。切り出した断片は制約に印（{@link BreakToken}）を持ち、次のフレームの
 *       照合で箱の全体の断片として使われない。シーンは断片ごとに層を作り、節から層を引く問いは 1 対多で答える。</li>
 *   <li>{@code column-span: all} の箱（スパナー。同じ整形コンテキストなら子孫でもよい）は内容ボックスの幅で組み直して全幅に置き、その前後は別々の
 *       列の並びにする。スパナーの祖先は前後の列の並びで別々の断片になる。スパナーは独立した整形コンテキストの根で、その余白は列の中身とも
 *       祖先とも相殺せず（列の幅で組む流れには余白なしで置く。{@link #lift}）、隣り合うスパナーの余白どうしだけを相殺する。スパナーの前の列の
 *       中身の最後の余白は区切りで切り捨てる。指定した高さの箱は中のスパナーの高さを使わない（M8-7 ④）。</li>
 *   <li>{@code column-rule} は、どちらも中身のある列の間の中央に矩形を置く（{@link LayoutFragment#columnRules}。色は描画が読む）。</li>
 *   <li>外側の段組の列の中の段組の容器（入れ子の段組。M8-7 ①）は、列に丸ごと収まらなければ、外側の列の残りと列の高さを断片化の器
 *       （{@link Fragmentainer}）にして組み直し、列の並び（行）ごとに外側の列をまたぐ（{@link ColumnNest}・{@link ColumnRows}）。外側の中身は
 *       1 回組んだまま使い回し、組み直すのは入れ子の段組の箱だけ（中身の子は前回の断片から引く）。器の中のスパナーは器の切れ目で分け、箱を
 *       はみ出す中身は後ろの器へ続く。スパナーの前の列の並びは常に釣り合わせ、高さ auto の {@code column-fill: auto} の段組は収まっても器を
 *       受けた形で置く（次の列へ進めば器を使い切る）。{@code min-height} の余りも器で分ける（M8-7 ⑤）。</li>
 * </ul>
 *
 * <p>流れの外の子（包含ブロックが置いた箱）・外側の {@code ::marker}・legend を持つ箱も分け、それらは上端の入る列の断片が持つ。段組の容器が置く
 * 流れの外の子孫の静的位置は、それが入る列へ写す（{@link Windows}。M8-7 ②）。</p>
 *
 * <p>flex・grid・表の容器も分ける（M8-7 ③）: 項目・行・セルは組んだ位置の原子になり、同じ高さに並ぶものは上端の順に詰める平行の流れ。並びの後ろの
 * 列へ続く箱の断片は列の下端まで伸び、高さ auto の箱は送った中身の分だけ組んだ高さを超える（CSS Fragmentation 3 §4.4）。{@code break-inside:
 * avoid} は好みで、丸ごと収まる列が無ければ分ける。</p>
 *
 * <p>LIMITATION(制約): スクロールコンテナ・size containment・置換要素は途中で分けない（列より高ければはみ出す）。窓の方式なので、指定した高さの
 * 箱の中で中身を送ると、箱の後ろの兄弟も同じだけ下がる（ブラウザは箱が使った器の高さだけ進める）。flex の行の中の項目は行ごとにまとめて
 * 送らない（平行の流れとして上端の位置で区切る）。表の見出しの行（{@code thead}・{@code tfoot}）を断片ごとに繰り返さない。
 * 列をまたぐ流れの外の箱は、段組の容器から包含ブロックまでに重なりの文脈・切り抜きがあれば分けない（{@link ColumnOof}）。高さ auto の {@code column-fill: auto} の入れ子の段組が、器を受けて
 * 最初の列に順に詰めた形で全体の断片（釣り合わせた形）より高くなり、外側の列の下端に届かなければ、後ろの兄弟を下げられないので全体の断片の
 * まま置く。スパナーの箱が終わった後ろの器へはみ出す中身を持つ入れ子の段組は、箱の終わる器の残りも使い切る（後ろの兄弟はその後ろの器から）。</p>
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
     * 列に分けた結果（容器自身の行・子の並び・内容の高さ・列の間の線・断片化の器の切れ目〔{@link ColumnRows#breaks}〕・組んだ中身の座標から
     * 列の座標への写し〔{@link Windows}〕・列をまたぐ流れの外の子孫を器の並びで分けた断片〔{@link ColumnOof}。border-box 基準。無ければ null〕）。
     */
    record Result(LineFragment[] lines, ChunkedFlow flow, float height, float[] rules, float[] breaks, Windows windows, PlacedFragment[] oof) { }

    /**
     * 列の窓（M8-7 ②）: 組んだ中身の座標（内容ボックス基準）の上端 {@code from} から次の窓の上端までを、横 {@code dx}・縦 {@code dy} だけ動かして
     * 置いた（列・スパナーごと。置いた順）。流れの外の子孫の静的位置を、それが入る列へ写す。
     */
    static final class Windows {
        private float[] w = new float[12];
        private int n;

        void add(float from, float dx, float dy) {
            if (n * 3 == w.length) w = java.util.Arrays.copyOf(w, w.length * 2);
            w[n * 3] = from;
            w[n * 3 + 1] = dx;
            w[n * 3 + 2] = dy;
            n++;
        }

        /** 組んだ中身の座標の点 {@code (x, y)} の流れの外の箱の静的位置 {@code p}（border-box 基準。内容ボックスの上端 {@code insetT}）を写す。 */
        OutOfFlow.Pending map(OutOfFlow.Pending p, float insetT) {
            if (n == 0) return p;
            float y = p.y() - insetT;
            int k = 0;
            for (int i = 1; i < n; i++) if (w[i * 3] <= y + ColumnPacking.EPS) k = i; // 上端が点より上の最後の窓
            return p.shift(w[k * 3 + 1], w[k * 3 + 2]);
        }
    }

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
     * 列の幅で組んだ中身（容器自身の行 {@code lines}、または子の並び {@code flow}。内容ボックス基準）を列に分ける。{@code contentH} は組んだ中身の
     * 高さ、{@code limitH} は確定した内容ボックスの高さ（auto なら NaN）、{@code cw} は内容ボックスの幅、{@code pct} は子の % の高さの基準
     * （スパナーを組み直す制約）、{@code flags} は子に渡す制約の印。{@code insetL}・{@code insetT} は内容ボックスの左上（線を border-box 基準に置く）。
     * {@code fr} は外側の段組の列から受けた断片化の器（入れ子の段組。無ければ null。{@link ColumnRows}）、{@code inColumns} は外側の段組の列の
     * 中にあるか（高さ auto でも、列をまたぐ流れの外の箱は外側の断片化で続くので列を足す。{@link ColumnOof}）。
     */
    static Result fragment(BoxNode node, Columns c, LineFragment[] lines, ChunkedFlow flow, float contentH, float limitH, float cw, float pct,
                           int flags, float insetL, float insetT, Fragmentainer fr, boolean inColumns, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        boolean rtl = st.facts.rtl;
        boolean fillAuto = st.rare.columnFill == PropertyKeywords.ColumnFill.AUTO;
        float ruleW = ruleWidth(st, s);
        List<float[]> rules = new ArrayList<>();
        Windows win = new Windows();
        if (lines != null) {
            ColumnAtoms atoms = new ColumnAtoms();
            for (LineFragment l : lines) atoms.add(l.y(), l.y() + l.height(), false);
            LineFragment[] out = new LineFragment[lines.length];
            ColumnRows rows = new ColumnRows(atoms, c, fr, fillAuto, rtl, limitH, ruleW, insetL, insetT, rules, null);
            rows.group(0, atoms.n, 0, true, false, (p, cols, top, extent) -> {
                for (int col = 0; col < cols; col++) win.add(p.cut(col), c.x(col, rtl), top - p.cut(col));
                for (int i = p.from(); i < p.to(); i++) {
                    int col = p.column(i);
                    if (col >= cols) break;
                    LineFragment l = lines[i];
                    out[i] = l.at(l.x() + c.x(col, rtl), top + l.y() - p.cut(col));
                }
            });
            return new Result(out, null, LayoutUnit.snap(rows.cursor), rulesOf(rules), rows.breaks(), win, null);
        }
        if (flow == null) return new Result(null, null, contentH, null, null, null, null);
        // 子の並び（内容ボックス基準）の原子を集める。スパナー（子孫でもよい）の位置で列の並びを分ける
        List<LayoutFragment> fs = new ArrayList<>();
        List<float[]> at = new ArrayList<>();
        flow.forEach((f, x, y) -> { fs.add(f); at.add(new float[]{x, y}); });
        // 列をまたぐ流れの外の子孫は器の並びで分ける（M8-7 ⑥）。断片化の器を受けた入れ子の段組の中は分けない
        ColumnOof oofs = fr == null ? new ColumnOof(c, rtl, !Float.isNaN(limitH) || inColumns, s) : null;
        ColumnAtoms atoms = new ColumnAtoms();
        atoms.oofs = oofs;
        int[] firstAtom = new int[fs.size() + 1];
        for (int q = 0; q < fs.size(); q++) {
            firstAtom[q] = atoms.n;
            atoms.collect(fs.get(q), at.get(q)[1], s, st);
        }
        firstAtom[fs.size()] = atoms.n;
        atoms.order(); // 分けた float があれば、詰める順を上端の順に（平行の流れ。M8-7 ②）
        ColumnSlicer.Placed out = new ColumnSlicer.Placed(fs.size());
        ColumnRows rows = new ColumnRows(atoms, c, fr, fillAuto, rtl, limitH, ruleW, insetL, insetT, rules, out);
        rows.oofs = oofs;
        ColumnRows.Placer placer = (p, cols, top, extent) -> {
            int base = oofs != null ? oofs.row(p, cols, top, extent) : 0;
            for (int col = 0; col < cols; col++) {
                ColumnSlicer.Cut k = new ColumnSlicer.Cut(atoms, p, col, extent);
                k.oofs = oofs;
                k.frag = base + col;
                float dx = c.x(col, rtl);
                win.add(p.cut(col), dx, top - p.cut(col));
                for (int q = 0; q < fs.size(); q++) {
                    if (firstAtom[q + 1] <= k.lo || firstAtom[q] >= k.hi) continue; // この列に原子を持たない子
                    k.next = firstAtom[q];
                    k.x = at.get(q)[0];
                    LayoutFragment part = ColumnSlicer.part(fs.get(q), at.get(q)[1], k, s);
                    if (part != null) out.add(part, at.get(q)[0] + dx, top + k.top - p.cut(col));
                }
            }
        };
        float start = 0; // 次の列の並びが始まる組んだ中身の座標
        float placed = 0; // 置いた原子の下端の最大（前の列の並びの float がスパナーより下へ伸びても、その分は置いた並びの高さに入っている）
        // スパナーの余白（M8-7 ④）: 列の中身の余白とは相殺せず、隣り合うスパナーの余白どうしだけを相殺する（正の最大と負の最小の組。前のスパナーの
        // 下の余白は、次に列の並びがあればその前に、隣のスパナーならその上の余白と相殺して足す。WPT multicol-span-all-margin-*・non-adjacent-spanners-*）
        float sp = 0, sn = 0;
        for (int g = 0; ; g++) {
            int from = g == 0 ? 0 : atoms.spanAt[g - 1], to = g < atoms.spans ? atoms.spanAt[g] : atoms.n;
            float end = start;
            if (g > 0 && (g == atoms.spans || !atoms.spanAdjacent[g])) { // 前のスパナーとの間に列の並び（中身の無い箱の始まりでもよい）がある
                rows.advance(sp + sn);
                sp = sn = 0;
            }
            if (to > from) {
                // スパナーの前の列の並びは常に釣り合わせる。最後の列の並びは確定した高さの残りを列の高さにする（column-fill: auto なら順に埋め、
                // balance なら釣り合わせた高さを残りで抑える。収まらない分ははみ出す列へ。§7。WPT no-balancing-after-column-span）。スパナーの後ろの
                // 最後の列の並びは確定した高さの残りまで伸びる（列の間の線も内容ボックスの下端まで。WPT multicol-span-all-rule-001）
                rows.group(from, to, start, g == atoms.spans, g > 0, placer);
                end = atoms.bottom(from, to);
                placed = Math.max(placed, end);
            }
            if (g == atoms.spans) {
                // 最後の子の下の余白。前の並びの float が組んだ中身の下端まで伸びていても足さない（WPT float-with-line-after-spanner）
                rows.advance(Math.max(0, contentH - Math.max(Math.max(end, start), placed)));
                break;
            }
            // スパナー: 内容ボックスの幅で、独立した整形コンテキストの根として組み直す。前の列の並びの中身の最後の余白は区切りで切り捨て（CSS
            // Fragmentation 3 §5.2: 強制の区切りの前の余白）、スパナー自身の上の余白を置いた中身の下から足す（負の余白は上へ戻す。WPT
            // multicol-span-all-children-height-009）
            LayoutFragment narrow = atoms.spanFrag[g];
            float ny = atoms.spanY[g];
            ConstraintSpace wide = s.childSpace(narrow.box, cw, Float.NaN, Float.NaN, pct, flags | ConstraintSpace.FORMATTING_ROOT); // % の高さは段組の容器が基準（§6.1）
            LayoutFragment full = s.cache().layout(narrow.box, wide, priorOf(prior, narrow.box), s);
            sp = Math.max(sp, full.topPos);
            sn = Math.min(sn, full.topNeg);
            // 断片化の器を受けていれば、器の切れ目で分けられるスパナーは原子に分けて渡す（M8-7 ⑤）
            ColumnAtoms sa = null;
            if (fr != null && (ColumnAtoms.splittable(full, s) || ColumnAtoms.breakable(full, s))) {
                sa = new ColumnAtoms();
                sa.collectWhole(full, s);
            }
            float y = rows.spanner(sp + sn, full, full.marginLeft, sa, s);
            sp = full.bottomPos;
            sn = full.bottomNeg;
            win.add(ny, 0, y - ny);
            start = ny + narrow.height;
        }
        rows.finish();
        return new Result(null, out.flow(s.space(c.width, Float.NaN, Float.NaN, Float.NaN, flags)), LayoutUnit.snap(rows.cursor), rulesOf(rules),
                rows.breaks(), win, oofs != null ? oofs.place(insetL, insetT) : null);
    }

    /** 前回の容器の断片から、全幅に組んだ子の断片を引く（無ければ null。切り出した断片は照合で外れる）。 */
    private static LayoutFragment priorOf(LayoutFragment prior, BoxNode child) {
        if (prior == null || prior.flow == null) return null;
        for (FlowChunk fc : prior.flow.chunks) {
            for (LayoutFragment f : fc.frags) if (f.box != null && f.box.node == child.node && f.box.pseudo == child.pseudo) return f;
        }
        return null;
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
}
