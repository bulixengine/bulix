package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.StyleFacts;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.Arrays;

/**
 * 段組の列をまたぐ流れの外の箱（{@code position: absolute}。M8-7 ⑥。CSS Fragmentation 3 §4・CSS Position 3 §3.5）。段組の容器の中の包含ブロックが
 * 列の幅で組んだ中身の座標に置いた箱が、上端の入る列の下端を超えれば、包含ブロックの断片から外してここへ預け（{@link #defer}）、全ての列を置いた
 * 後で、その箱の中身を器（列）の並びの高さで順に詰めて断片に切り（{@link ColumnPacking}・{@link ColumnSlicer#part}）、段組の容器が置く断片として
 * それぞれの列の位置へ置く（{@link #place}）。
 *
 * <ul>
 *   <li>器の並びは、置いた列の並び（行）ごとに列の数（使わなかった列も、行の高さの器として数える）の器。スパナーは器ではない（箱はスパナーを
 *       飛び越えて後ろの列の並びへ続く。WPT column-balancing-with-span-and-oof-001）。高さの確定した段組では、最後の行の後ろに同じ高さの
 *       はみ出す列が右へ続く。高さ auto の段組は列を足さず、最後の器の下へはみ出す（WPT out-of-flow-in-multicolumn-084）。</li>
 *   <li>最初の断片は上端の入る列の、列の上端からの位置に置き、残りは次からの器の上端から。上端が列の高さより下なら、その分だけ後ろの器へ進む
 *       （WPT out-of-flow-in-multicolumn-003）。器の途中から始まる箱の最初の中身が {@code break-inside: avoid} の箱で器の残りに収まらなければ、
 *       箱の始まりだけを置いて中身を次の器へ送る（-099）。</li>
 *   <li>釣り合わせる（{@code column-fill: balance} か高さ auto の）段組の最後の列の並びは、そこから始まる流れの外の箱も列の数に収まる高さまで
 *       釣り合わせる（{@link #raise}。高さの確定した段組ではその高さが上限。ブラウザと同じ。WPT -069・-070・-094・-099）。それより前の並びの箱は
 *       後ろの器へ続くので釣り合わせに数えない。</li>
 * </ul>
 *
 * <p>LIMITATION(制約): 分けた断片は段組の容器が置く（ブラウザの断片の木と同じく列の子）ので、包含ブロックとの間の箱の切り抜き・効果は掛からない。
 * そのため段組の容器から包含ブロックまでの箱が切り抜き・重なりの文脈（{@code opacity}・{@code transform} ほか）を持てば分けない（今までどおり
 * 上端の入る列にはみ出して描く。{@link #isolates}）。分けない箱（置換要素・スクロールコンテナ）・断片化の器を受けた入れ子の段組の中も分けない。
 * 包含ブロックが列で分かれたときの {@code %} の高さ・{@code bottom} の基準は、組んだ中身の座標の包含ブロックの高さのまま。</p>
 */
final class ColumnOof {
    /** 断片を切る器の数の上限（高い箱を低い器に切り続けるときの止め）。 */
    private static final int MAX_PIECES = 1000;

    private final Multicol.Columns c;
    private final boolean rtl;
    /**
     * 段組の容器の高さが確定しているか、外側の段組の列の中にある（最後の器の後ろに、はみ出す列を右へ足す。入れ子の段組の箱は外側の断片化で
     * 続く。WPT out-of-flow-in-multicolumn-020）。
     */
    private final boolean bounded;
    private final LayoutSession s;
    /** 器（置いた順）: 横の位置・上端（段組の容器の内容ボックス基準）・列の上端の組んだ中身の座標・高さ。 */
    private float[] fx = new float[8], ftop = new float[8], fcut = new float[8], fext = new float[8];
    private int nf;
    /** 最後の行の最初の器の番号と、その行の器の数（後ろのはみ出す列を続ける）。 */
    private int rowFirst, rowCount;
    /** 預けた箱（置いた順）: 箱・置いた余白と追従・組んだ中身の座標の左上・上端の入る器。 */
    private PlacedFragment[] pf = new PlacedFragment[2];
    private float[] px = new float[2], py = new float[2];
    private int[] pat = new int[2];
    private int np;
    /** 釣り合わせに数える箱（{@link #candidate}。原子の列を集める走査が拾う）: 箱・組んだ中身の座標の上端・原子（求めたら持つ）。 */
    private LayoutFragment[] cf = new LayoutFragment[2];
    private float[] cy = new float[2];
    private ColumnAtoms[] ca = new ColumnAtoms[2];
    private int nc;

    ColumnOof(Multicol.Columns c, boolean rtl, boolean bounded, LayoutSession s) {
        this.c = c;
        this.rtl = rtl;
        this.bounded = bounded;
        this.s = s;
    }

    /**
     * 箱 {@code f} が切り抜きか重なりの文脈を持つか（中で置いた流れの外の箱を分けない。分けた断片は段組の容器が置くので、{@code f} の切り抜き・
     * 効果が掛からなくなる）。
     */
    static boolean isolates(LayoutFragment f) {
        if (f.box == null) return false;
        StyleFacts x = f.box.style.facts;
        return !x.overflowVisible() || x.stackingByStyle || x.containsFixed;
    }

    /** 流れの外の箱 {@code f} を列で分けられるか（中身か上下の辺を持つ・中身の無い箱。置換要素・スクロールコンテナは分けない）。 */
    private boolean divisible(LayoutFragment f) {
        return ColumnAtoms.splittable(f, s) || ColumnAtoms.breakable(f, s);
    }

    // ==========================================
    // 器の並び・釣り合わせ
    // ==========================================

    /**
     * 1 行の列（詰めた結果 {@code p} の {@code [0, cols)}・上端 {@code top}・高さ {@code extent}）を器に足し、行の最初の器の番号を返す。列の数に
     * 満たない行も列の数だけの器を持つ（使わなかった列は中身の無い器）。
     */
    int row(ColumnPacking p, int cols, float top, float extent) {
        int base = nf, count = Math.max(cols, c.count());
        for (int col = 0; col < count; col++) {
            if (nf == fx.length) {
                int m = nf * 2;
                fx = Arrays.copyOf(fx, m);
                ftop = Arrays.copyOf(ftop, m);
                fcut = Arrays.copyOf(fcut, m);
                fext = Arrays.copyOf(fext, m);
            }
            fx[nf] = c.x(col, rtl);
            ftop[nf] = top;
            fcut[nf] = col < p.used() ? p.cut(col) : Float.POSITIVE_INFINITY;
            fext[nf++] = extent;
        }
        rowFirst = base;
        rowCount = count;
        return base;
    }

    /** 段組の中の包含ブロックが組んだ中身の座標の上端 {@code y} に置いた箱 {@code p} を、釣り合わせに数える候補にする（{@link ColumnAtoms#collect}）。 */
    void candidate(PlacedFragment p, float y) {
        if (!divisible(p.frag())) return;
        if (nc == cf.length) {
            cf = Arrays.copyOf(cf, nc * 2);
            cy = Arrays.copyOf(cy, nc * 2);
            ca = Arrays.copyOf(ca, nc * 2);
        }
        cf[nc] = p.frag();
        cy[nc++] = y;
    }

    /**
     * 釣り合わせる段組の最後の列の並び（原子 {@code [from, to)}・組んだ中身の座標で {@code start} から）の列の高さ {@code limit} を、そこから始まる
     * 流れの外の箱も列の数 {@code count} に収まる高さまで上げる（二分探索。上げなくてよければ {@code limit}。段組の容器の高さで頭を打つのは
     * 呼び出し側）。
     */
    float raise(ColumnAtoms a, int from, int to, float start, int count, float limit) {
        float hi = limit, tallest = 0;
        boolean any = false;
        for (int i = 0; i < nc; i++) {
            if (cy[i] < start - ColumnPacking.EPS) continue; // 前の並びから始まる箱は後ろの器へ続く
            any = true;
            ColumnAtoms oa = atoms(i);
            float reach = Math.max(cf[i].height, oa.n > 0 ? oa.bottom(0, oa.n) : 0);
            hi = Math.max(hi, cy[i] - start + reach); // 全部が最初の列に入る高さ（必ず収まる）
            // 列の高さは分けない（break-inside: avoid の）最も高い中身を下回らない（中身の釣り合わせ ColumnPacking#balanced と同じ）
            for (int q = 0; q < oa.n; q++) if (!oa.cuttable[q] || oa.avoidCut[q]) tallest = Math.max(tallest, oa.bot[q] - oa.top[q]);
        }
        if (!any) return limit;
        float lo = Math.min(Math.max(limit, tallest), hi);
        if (fitsAll(a, from, to, start, count, lo)) return lo;
        // 配置の格子（1/64 px）の上で、収まらない lo と収まる hi の間を詰める
        long l = (long) Math.floor(lo * GRID), u = (long) Math.ceil(hi * GRID);
        for (int it = 0; it < 40 && u - l > 1; it++) {
            long mid = (l + u) >>> 1;
            if (fitsAll(a, from, to, start, count, mid / GRID)) u = mid;
            else l = mid;
        }
        return u / GRID;
    }

    /** 配置の格子の 1 px あたりの数（{@link LayoutUnit}）。 */
    private static final float GRID = 64f;

    /** 列の高さ {@code h} で、中身と、並びから始まる流れの外の箱が列の数に収まるか。 */
    private boolean fitsAll(ColumnAtoms a, int from, int to, float start, int count, float h) {
        if (h <= ColumnPacking.EPS) return false; // 高さ 0 の列には中身のある箱が入らない
        ColumnPacking p = ColumnPacking.of(a, from, to, start, h);
        if (p.used() > count) return false;
        for (int i = 0; i < nc; i++) {
            if (cy[i] < start - ColumnPacking.EPS) continue;
            int j = 0;
            while (j + 1 < p.used() && p.cut(j + 1) <= cy[i] + ColumnPacking.EPS) j++;
            int last = run(cf[i], atoms(i), j, cy[i] - p.cut(j), h, null);
            if (last + 1 > count) return false;
        }
        return true;
    }

    private ColumnAtoms atoms(int i) {
        if (ca[i] == null) {
            ca[i] = new ColumnAtoms();
            ca[i].collectWhole(cf[i], s);
        }
        return ca[i];
    }

    // ==========================================
    // 預けて置く
    // ==========================================

    /**
     * 包含ブロックが置いた箱 {@code p}（組んだ中身の座標で左上 {@code (x, y)}。列 {@code k} が持つ包含ブロックの断片の中）が、列の下端を超えて
     * 器をまたぐなら預けて true を返す（包含ブロックの断片から外す）。列に収まる・分けない・列の上端より上から始まる箱は預けない。
     */
    boolean defer(PlacedFragment p, float x, float y, ColumnSlicer.Cut k) {
        LayoutFragment f = p.frag();
        if (y < k.cut - ColumnPacking.EPS || y + f.height <= k.bottom + ColumnPacking.EPS && fits(f, y, k.bottom)) return false;
        if (!divisible(f)) return false;
        if (np == pf.length) {
            int m = np * 2;
            pf = Arrays.copyOf(pf, m);
            px = Arrays.copyOf(px, m);
            py = Arrays.copyOf(py, m);
            pat = Arrays.copyOf(pat, m);
        }
        pf[np] = p;
        px[np] = x;
        py[np] = y;
        pat[np++] = k.frag;
        return true;
    }

    /** 箱 {@code f}（上端 {@code y}）の中身が下端 {@code bottom} までに収まるか（箱の高さを超えて下へはみ出す中身も数える。WPT out-of-flow-in-multicolumn-002）。 */
    private static boolean fits(LayoutFragment f, float y, float bottom) {
        float base = y + f.insetTop, reach = base;
        if (f.lines != null) for (LineFragment l : f.lines) reach = Math.max(reach, base + l.y() + l.height());
        if (f.flow != null) {
            float[] r = {reach};
            f.flow.forEach((ch, cx, cy) -> r[0] = Math.max(r[0], base + cy + ch.height));
            reach = r[0];
        }
        return reach <= bottom + ColumnPacking.EPS;
    }

    /**
     * 預けた箱を器の並びで切り、段組の容器の border-box 基準（内容ボックスの左上 {@code (insetL, insetT)}）の置いた断片にする（無ければ null）。
     */
    PlacedFragment[] place(float insetL, float insetT) {
        if (np == 0 || nf == 0) return null;
        PlacedFragment[][] out = {new PlacedFragment[np * 2]};
        int[] n = {0};
        for (int i = 0; i < np; i++) {
            PlacedFragment p = pf[i];
            float ox = insetL + px[i];
            Sink sink = (part, j, dy) -> {
                if (n[0] == out[0].length) out[0] = Arrays.copyOf(out[0], n[0] * 2);
                out[0][n[0]++] = new PlacedFragment(part, ox + x(j), insetT + top(j) + dy, p.margins(), p.follow());
            };
            ColumnAtoms atoms = new ColumnAtoms();
            atoms.collectWhole(p.frag(), s);
            int j = pat[i];
            if (run(p.frag(), atoms, j, py[i] - fcut[j], Float.NaN, sink) < 0) sink.piece(p.frag(), j, py[i] - fcut[j]); // 高さ 0 の器しか無い: 分けない
        }
        return n[0] == 0 ? null : Arrays.copyOf(out[0], n[0]);
    }

    /** 切った断片を、器 {@code j} の上端から {@code dy} の位置に受け取る。 */
    private interface Sink {
        void piece(LayoutFragment part, int j, float dy);
    }

    /**
     * 箱 {@code f}（原子 {@code oa}）を、器 {@code j} の上端から {@code off} の位置から器の並びで順に詰めて切り、断片を {@code sink} へ渡す（null なら
     * 詰めるだけ）。器の高さは {@code h} が NaN でなければどれも {@code h}（釣り合わせの判定）、NaN なら置いた器の高さ。最後に使った器の番号を返す
     * （高さを持つ器が無ければ -1）。
     */
    private int run(LayoutFragment f, ColumnAtoms oa, int j, float off, float h, Sink sink) {
        int guard = 0;
        while (off >= extOf(j, h) - ColumnPacking.EPS && guard++ < MAX_PIECES) { // 上端が器の下端より下: 後ろの器へ進む
            off -= extOf(j, h);
            j = nextOf(j, h);
        }
        if (guard >= MAX_PIECES || extOf(j, h) <= ColumnPacking.EPS) return -1;
        float avail = extOf(j, h) - off, start = 0;
        int from = 0;
        boolean first = true;
        for (int piece = 0; piece < MAX_PIECES; piece++) {
            ColumnPacking pk = ColumnPacking.of(oa, from, oa.n, start, Math.max(avail, ColumnPacking.EPS), extOf(nextOf(j, h), h), null, 1);
            int lead = f.insetTop > 0 && oa.n > 0 ? 1 : 0; // 上の辺の原子の後ろの、最初の中身の原子
            if (first && off > ColumnPacking.EPS && lead < oa.n && oa.avoidCut[lead] && pk.columnHeight(0) > avail + ColumnPacking.EPS) {
                // 器の途中から始まり、最初の中身の break-inside: avoid の箱が器の残りに収まらない: 箱の始まり（上の辺）だけをこの器に置き、
                // 中身は次の器の上端から（WPT out-of-flow-in-multicolumn-099）。分けない中身は送らない（その場ではみ出す。WPT
                // tall-content-inside-constrained-block-003/004）
                if (sink != null) sink.piece(lead(f, avail), j, off);
                from = lead;
                start = from == 1 ? oa.bot[0] : 0;
                first = false;
                off = 0;
                j = nextOf(j, h);
                avail = extOf(j, h);
                continue;
            }
            first = false;
            if (sink != null) {
                ColumnSlicer.Cut k = new ColumnSlicer.Cut(oa, pk, 0, avail);
                k.next = 0;
                LayoutFragment part = ColumnSlicer.part(f, 0, k, s);
                if (part != null) sink.piece(part, j, off + k.top - pk.cut(0));
            }
            if (pk.used() <= 1) return j;
            off = 0;
            from = pk.first(1);
            start = pk.cut(1);
            j = nextOf(j, h);
            avail = extOf(j, h);
        }
        return j;
    }

    /** 中身を次の器へ送った箱の、この器の断片（上の辺と、器の下端までの空き）。 */
    private static LayoutFragment lead(LayoutFragment f, float avail) {
        return new LayoutFragment(f.box, f.space.withBreakToken(new BreakToken(0, false, true)), f.width, LayoutUnit.snap(Math.max(avail, f.insetTop)),
                f.marginLeft, 0, 0, 0, 0, f.insetLeft, f.insetTop, false, null, null, null, null, Float.NaN, Floats.Space.EMPTY, null);
    }

    // 器 j（置いた器の後ろは、最後の行の列の並びが右へ続くはみ出す列）

    private int nextOf(int j, float h) {
        return Float.isNaN(h) ? next(j) : j + 1;
    }

    private float extOf(int j, float h) {
        return Float.isNaN(h) ? ext(j) : h;
    }

    /** 器 {@code j} の次の、高さを持つ器（置いた器の中の高さ 0 の器〔中身の無い列の並び〕は飛ばす）。 */
    private int next(int j) {
        do {
            j++;
        } while (j < nf && fext[j] <= ColumnPacking.EPS);
        return j;
    }

    private float x(int j) {
        return j < nf ? fx[j] : c.x(rowCount + (j - nf), rtl);
    }

    private float top(int j) {
        return j < nf ? ftop[j] : ftop[rowFirst];
    }

    private float ext(int j) {
        if (!bounded && j >= nf - 1) return Float.POSITIVE_INFINITY; // 高さ auto: 最後の器の下へはみ出す
        return j < nf ? fext[j] : fext[rowFirst];
    }
}
