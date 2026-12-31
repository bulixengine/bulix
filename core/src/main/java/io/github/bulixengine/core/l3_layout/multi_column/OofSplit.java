package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.PlacedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.Arrays;

/**
 * 段組の列をまたぐ流れの外の箱（{@code position: absolute}。BX-309 ⑥・⑧。CSS Fragmentation 3 §4・CSS Position 3 §3.5）。段組の容器の中の包含ブロックが
 * 列の幅で組んだ中身に置いた箱が、上端の入る列の下端を超えれば、包含ブロックの断片から外してここへ預け（{@link #defer}）、全ての列を置いた後で、
 * その箱を器（列）の並びで上から組み（{@link Fragmenter}）、段組の容器が置く断片としてそれぞれの列の位置へ置く（{@link #place}）。
 *
 * <ul>
 *   <li>器の並びは、置いた列の並び（行）ごとに列の数（使わなかった列も、行の高さの器として数える）の器。スパナーは器ではない（箱はスパナーを
 *       飛び越えて後ろの列の並びへ続く。WPT column-balancing-with-span-and-oof-001）。高さの確定した段組では、最後の行の後ろに同じ高さの
 *       はみ出す列が右へ続く。高さ auto の段組は列を足さず、最後の器の下へはみ出す（WPT out-of-flow-in-multicolumn-084）。</li>
 *   <li>最初の断片は上端の入る列の、列の上端からの位置に置き、残りは次からの器の上端から。上端が列の高さより下なら、その分だけ後ろの器へ進む
 *       （WPT out-of-flow-in-multicolumn-003）。器の途中から始まる箱の最初の中身が {@code break-inside: avoid} の箱で器の残りに収まらなければ、
 *       箱の始まりだけを置いて中身を次の器へ送る（-099）。</li>
 *   <li>釣り合わせる段組の最後の列の並びは、そこから始まる流れの外の箱も列の数に収まる高さまで釣り合わせる（{@link #raise}。WPT -069・-070・
 *       -094・-099）。</li>
 * </ul>
 *
 * <p>LIMITATION(制約): 分けた断片は段組の容器が置くので、包含ブロックとの間の箱の切り抜き・効果は掛からない。そのため段組の容器から包含ブロック
 * までの箱が切り抜き・重なりの文脈を持てば分けない（上端の入る列にはみ出して描く。{@link BreakRules#isolates}）。分けない箱（置換要素・
 * スクロールコンテナ）・断片化の器を受けた入れ子の段組の中も分けない。包含ブロックが列で分かれたときの {@code %} の高さ・{@code bottom} の基準は、
 * 列の幅で組んだ包含ブロックの高さのまま。</p>
 */
final class OofSplit {
    /** 断片を切る器の数の上限（高い箱を低い器に切り続けるときの止め）。 */
    private static final int MAX_PIECES = 1000;
    /** 配置の格子の 1 px あたりの数（{@link LayoutUnit}）。 */
    private static final float GRID = 64f;

    /** 列の高さ {@code h} で中身の列を試し、使った列の数を返し、列の上端（列の並びの始まりからの座標）を {@code cuts} へ書く。 */
    interface Trial {
        int columns(float h, float[] cuts);
    }

    private final Columns c;
    private final boolean rtl;
    /** 段組の容器の高さが確定しているか、外側の段組の列の中にある（最後の器の後ろに、はみ出す列を右へ足す）。 */
    private final boolean bounded;
    private final LayoutSession s;
    private final Fragmenter fx;
    /** 器（置いた順）: 横の位置・上端（段組の容器の内容ボックス基準）・高さ。 */
    private float[] fxs = new float[8], ftop = new float[8], fext = new float[8];
    private int nf;
    /** 最後の行の最初の器の番号と、その行の器の数（後ろのはみ出す列を続ける）。 */
    private int rowFirst, rowCount;
    /** 預けた箱（置いた順）: 箱・横の位置（段組の容器の内容ボックス基準。列の横の位置を除く）・器の上端からの位置・上端の入る器。 */
    private PlacedFragment[] pf = new PlacedFragment[2];
    private float[] px = new float[2], poff = new float[2];
    private int[] pat = new int[2];
    private int np;
    /** 釣り合わせに数える箱: 箱・列の並びの始まりからの上端。 */
    private LayoutFragment[] cf = new LayoutFragment[2];
    private float[] cy = new float[2];
    private int nc;

    OofSplit(Columns c, boolean rtl, boolean bounded, LayoutSession s) {
        this.c = c;
        this.rtl = rtl;
        this.bounded = bounded;
        this.s = s;
        this.fx = new Fragmenter(s);
    }

    /** 流れの外の箱 {@code f} を器で分けられるか（中身か上下の辺を持つ・中身の無い箱。置換要素・スクロールコンテナは分けない）。 */
    private boolean divisible(LayoutFragment f) {
        return BreakRules.splittable(f, s) || BreakRules.breakable(f, s);
    }

    // ==========================================
    // 器の並び・釣り合わせ
    // ==========================================

    /** 1 行の列（{@code cols} 本・上端 {@code top}・高さ {@code extent}）を器に足し、行の最初の器の番号を返す。列の数に満たない行も列の数だけ持つ。 */
    int row(int cols, float top, float extent) {
        int base = nf, count = Math.max(cols, c.count());
        for (int col = 0; col < count; col++) {
            if (nf == fxs.length) {
                int m = nf * 2;
                fxs = Arrays.copyOf(fxs, m);
                ftop = Arrays.copyOf(ftop, m);
                fext = Arrays.copyOf(fext, m);
            }
            fxs[nf] = c.x(col, rtl);
            ftop[nf] = top;
            fext[nf++] = extent;
        }
        rowFirst = base;
        rowCount = count;
        return base;
    }

    void clearCandidates() {
        for (int i = 0; i < nc; i++) cf[i] = null;
        nc = 0;
    }

    /** 段組の中の包含ブロックが列の並びの始まりから {@code y} に置いた箱 {@code p} を、釣り合わせに数える候補にする。 */
    void candidate(PlacedFragment p, float y) {
        if (!divisible(p.frag())) return;
        if (nc == cf.length) {
            cf = Arrays.copyOf(cf, nc * 2);
            cy = Arrays.copyOf(cy, nc * 2);
        }
        cf[nc] = p.frag();
        cy[nc++] = y;
    }

    /**
     * 釣り合わせる段組の最後の列の並びの列の高さ {@code limit} を、そこから始まる流れの外の箱も列の数 {@code count} に収まる高さまで上げる（配置の
     * 格子の上の二分探索。上げなくてよければ {@code limit}。段組の容器の高さで頭を打つのは呼び出し側）。
     */
    float raise(Trial trial, int count, float limit) {
        if (nc == 0) return limit;
        float hi = limit, tallest = 0;
        for (int i = 0; i < nc; i++) {
            fx.measure(LayoutFragment.walkerRoot(cf[i]), cf[i].box.style, null);
            hi = Math.max(hi, cy[i] + Math.max(cf[i].height, fx.breaker.measuredBottom)); // 全部が最初の列に入る高さ（必ず収まる）
            tallest = Math.max(tallest, fx.breaker.tallest);
        }
        float lo = Math.min(Math.max(limit, tallest), hi);
        if (fitsAll(trial, count, lo)) return lo;
        long l = (long) Math.floor(lo * GRID), u = (long) Math.ceil(hi * GRID);
        for (int it = 0; it < 40 && u - l > 1; it++) {
            long mid = (l + u) >>> 1;
            if (fitsAll(trial, count, mid / GRID)) u = mid;
            else l = mid;
        }
        return u / GRID;
    }

    /** 列の高さ {@code h} で、中身と、並びから始まる流れの外の箱が列の数に収まるか。 */
    private boolean fitsAll(Trial trial, int count, float h) {
        if (h <= Fragmentainer.EPS) return false; // 高さ 0 の列には中身のある箱が入らない
        float[] cuts = new float[count + 2];
        int used = trial.columns(h, cuts);
        if (used > count) return false;
        for (int i = 0; i < nc; i++) {
            int j = 0;
            while (j + 1 < used && cuts[j + 1] <= cy[i] + Fragmentainer.EPS) j++;
            if (run(cf[i], j, cy[i] - cuts[j], h, null) + 1 > count) return false;
        }
        return true;
    }

    // ==========================================
    // 預けて置く
    // ==========================================

    /**
     * 包含ブロックが置いた箱 {@code p}（横 {@code x}。器 {@code j}〔高さ {@code extent}〕の上端から {@code at}）が、器の下端を超えて器をまたぐなら
     * 預けて true を返す（包含ブロックの断片から外す）。器に収まる・分けない・器の上端より上から始まる箱は預けない。
     */
    boolean defer(PlacedFragment p, float x, float at, int j, float extent) {
        LayoutFragment f = p.frag();
        if (j < 0 || at < -Fragmentainer.EPS || at + f.height <= extent + Fragmentainer.EPS && fits(f, at, extent)) return false;
        if (!divisible(f)) return false;
        if (np == pf.length) {
            int m = np * 2;
            pf = Arrays.copyOf(pf, m);
            px = Arrays.copyOf(px, m);
            poff = Arrays.copyOf(poff, m);
            pat = Arrays.copyOf(pat, m);
        }
        pf[np] = p;
        px[np] = x;
        poff[np] = at;
        pat[np++] = j;
        return true;
    }

    /** 箱 {@code f}（上端 {@code y}）の中身が下端 {@code bottom} までに収まるか（箱の高さを超えて下へはみ出す中身も数える。WPT out-of-flow-in-multicolumn-002）。 */
    private static boolean fits(LayoutFragment f, float y, float bottom) {
        float base = y + f.insetTop, reach = base;
        if (f.lines != null) for (LineFragment l : f.lines) reach = Math.max(reach, base + l.y() + l.height());
        if (f.flow != null) {
            float[] r = {reach};
            f.flow.forEach((ch, cx, cyy) -> r[0] = Math.max(r[0], base + cyy + ch.height));
            reach = r[0];
        }
        return reach <= bottom + Fragmentainer.EPS;
    }

    /** 預けた箱を器の並びで切り、段組の容器の border-box 基準（内容ボックスの左上 {@code (insetL, insetT)}）の置いた断片にする（無ければ null）。 */
    PlacedFragment[] place(float insetL, float insetT) {
        if (np == 0 || nf == 0) return null;
        PlacedFragment[][] outP = {new PlacedFragment[np * 2]};
        int[] n = {0};
        for (int i = 0; i < np; i++) {
            PlacedFragment p = pf[i];
            float ox = insetL + px[i];
            Sink sink = (part, j, dy) -> {
                if (n[0] == outP[0].length) outP[0] = Arrays.copyOf(outP[0], n[0] * 2);
                outP[0][n[0]++] = new PlacedFragment(part, ox + x(j), insetT + top(j) + dy, p.margins(), p.follow(), p.path());
            };
            if (run(p.frag(), pat[i], poff[i], Float.NaN, sink) < 0) sink.piece(p.frag(), pat[i], poff[i]); // 高さ 0 の器しか無い: 分けない
        }
        return n[0] == 0 ? null : Arrays.copyOf(outP[0], n[0]);
    }

    /** 切った断片を、器 {@code j} の上端から {@code dy} の位置に受け取る。 */
    private interface Sink {
        void piece(LayoutFragment part, int j, float dy);
    }

    /**
     * 箱 {@code f} を、器 {@code j} の上端から {@code off} の位置から器の並びで上から組み、断片を {@code sink} へ渡す（null なら組むだけ）。器の高さは
     * {@code h} が NaN でなければどれも {@code h}（釣り合わせの判定）、NaN なら置いた器の高さ。最後に使った器の番号を返す（高さを持つ器が無ければ -1）。
     */
    private int run(LayoutFragment f, int j, float off, float h, Sink sink) {
        int guard = 0;
        while (off >= extOf(j, h) - Fragmentainer.EPS && guard++ < MAX_PIECES) { // 上端が器の下端より下: 後ろの器へ進む
            off -= extOf(j, h);
            j = nextOf(j, h);
        }
        if (guard >= MAX_PIECES || extOf(j, h) <= Fragmentainer.EPS) return -1;
        LayoutFragment root = LayoutFragment.walkerRoot(f);
        float avail = extOf(j, h) - off;
        BreakTokens token = null;
        boolean first = true;
        PlacedFlow kids = new PlacedFlow(1);
        for (int piece = 0; piece < MAX_PIECES; piece++) {
            float lim = Math.max(avail, Fragmentainer.EPS), fresh = extOf(nextOf(j, h), h);
            fx.scan(root, f.box.style, token, lim, fresh);
            int lead = f.insetTop > 0 ? 1 : 0; // 上の辺の原子の後ろの、最初の中身の原子
            if (first && off > Fragmentainer.EPS && lead < fx.breaker.n && fx.breaker.has(lead, ColumnBreaker.AVOID_CUT)
                    && fx.breaker.bottom > avail + Fragmentainer.EPS) {
                // 器の途中から始まり、最初の中身の break-inside: avoid の箱が器の残りに収まらない: 箱の始まり（上の辺）だけをこの器に置き、中身は次の器の
                // 上端から（WPT out-of-flow-in-multicolumn-099）。分けない中身は送らない（その場ではみ出す。WPT tall-content-inside-constrained-block-003/004）
                if (sink != null) sink.piece(lead(f, avail), j, off);
                token = new BreakTokens();
                token.put(root, BlockBreakToken.column(0, 0, 0));
                token.put(f, BlockBreakToken.column(f.insetTop, Math.max(avail, f.insetTop), 0));
                first = false;
                off = 0;
                j = nextOf(j, h);
                avail = extOf(j, h);
                continue;
            }
            first = false;
            kids.n(0);
            BreakTokens next = fx.build(root, f.box.style, token, lim, lim, kids, null, 0, 0, -1);
            if (sink != null && kids.n() > 0) sink.piece(kids.f()[0], j, off + kids.y()[0]);
            if (next == null) return j;
            token = next;
            off = 0;
            j = nextOf(j, h);
            avail = extOf(j, h);
        }
        return j;
    }

    /** 中身を次の器へ送った箱の、この器の断片（上の辺と、器の下端までの空き）。 */
    private static LayoutFragment lead(LayoutFragment f, float avail) {
        return LayoutFragment.slice(f, new BreakToken(false, true), LayoutUnit.snap(Math.max(avail, f.insetTop))).inset(f.insetLeft, f.insetTop).build();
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
        } while (j < nf && fext[j] <= Fragmentainer.EPS);
        return j;
    }

    private float x(int j) {
        return j < nf ? fxs[j] : c.x(rowCount + (j - nf), rtl);
    }

    private float top(int j) {
        return j < nf ? ftop[j] : ftop[rowFirst];
    }

    private float ext(int j) {
        if (!bounded && j >= nf - 1) return Float.POSITIVE_INFINITY; // 高さ auto: 最後の器の下へはみ出す
        return j < nf ? fext[j] : fext[rowFirst];
    }

    // ==========================================
    // 歩き手の箱の置いた断片
    // ==========================================

    /**
     * 箱 {@code f}（全体の断片の上端が列の座標 {@code origin}、横 {@code boxX}）の置いた断片のうち、上端が {@code [lo, hi)} にあるものを、上端
     * {@code o} の断片の座標へ移して返す（無ければ null）。器 {@code column}（列の高さ {@code extent}）をまたぐ箱は預けて外す。
     */
    PlacedFragment[] placedIn(LayoutFragment f, float origin, float lo, float hi, float o, float boxX, int column, float extent) {
        PlacedFragment[] outP = null;
        int n = 0;
        for (PlacedFragment p : f.oof) {
            float at = origin + p.y();
            if (at < lo - Fragmentainer.EPS || at >= hi - Fragmentainer.EPS) continue;
            if (defer(p, boxX + p.x(), at, column, extent)) continue;
            if (outP == null) outP = new PlacedFragment[f.oof.length];
            outP[n++] = new PlacedFragment(p.frag(), p.x(), p.y() + origin - o, p.margins(), p.follow(), p.path());
        }
        return outP == null ? null : Arrays.copyOf(outP, n);
    }

    /** 箱の全体を持つ断片 {@code f}（上端 {@code origin}）の置いた断片（器をまたぐ箱を預けて外せば外した並び、外さなければ {@code f.oof}）。 */
    PlacedFragment[] keep(LayoutFragment f, float origin, float boxX, int column, float extent) {
        PlacedFragment[] outP = null;
        int n = 0;
        for (int i = 0; i < f.oof.length; i++) {
            PlacedFragment p = f.oof[i];
            if (defer(p, boxX + p.x(), origin + p.y(), column, extent)) {
                if (outP == null) {
                    outP = Arrays.copyOf(f.oof, f.oof.length);
                    n = i;
                }
                continue;
            }
            if (outP != null) outP[n++] = p;
        }
        if (outP == null) return f.oof;
        return n == 0 ? null : Arrays.copyOf(outP, n);
    }

    /**
     * 歩き手の箱 {@code f} の置いた断片のうち上端が {@code [lo, hi)} にあるもの（{@link #placedIn}）。{@code to} は預け先（無ければ null）、{@code open}
     * は分けてよい文脈か。分けなければ範囲で選ぶだけ。
     */
    static PlacedFragment[] placedIn(OofSplit to, boolean open, LayoutFragment f, float origin, float lo, float hi, float o, float boxX, int column,
                                     float extent) {
        return splits(to, open, f) ? to.placedIn(f, origin, lo, hi, o, boxX, column, extent) : placedIn(f.oof, origin, lo, hi, o);
    }

    /** 歩き手の箱の全体を持つ断片 {@code f} の置いた断片（{@link #keep}。分けなければ {@code f.oof}）。 */
    static PlacedFragment[] keep(OofSplit to, boolean open, LayoutFragment f, float origin, float boxX, int column, float extent) {
        return splits(to, open, f) ? to.keep(f, origin, boxX, column, extent) : f.oof;
    }

    /** 箱 {@code f} が置いた流れの外の箱を器で分けるか（預け先があり、分けてよい文脈で、{@code f} が切り抜き・重なりの文脈を持たない）。 */
    static boolean splits(OofSplit to, boolean open, LayoutFragment f) {
        return f.oof != null && to != null && open && !BreakRules.isolates(f);
    }

    /**
     * 箱（全体の断片の上端が {@code y}）の置いた断片 {@code all}（border-box 基準）のうち、上端が {@code [lo, hi)} にあるものを、上端 {@code o} の断片の
     * 座標へ移して返す（無ければ null）。
     */
    static PlacedFragment[] placedIn(PlacedFragment[] all, float y, float lo, float hi, float o) {
        if (all == null) return null;
        PlacedFragment[] outP = null;
        int n = 0;
        for (PlacedFragment p : all) {
            float at = y + p.y();
            if (at < lo - Fragmentainer.EPS || at >= hi - Fragmentainer.EPS) continue;
            if (outP == null) outP = new PlacedFragment[all.length];
            outP[n++] = new PlacedFragment(p.frag(), p.x(), p.y() + y - o, p.margins(), p.follow(), p.path());
        }
        return outP == null ? null : Arrays.copyOf(outP, n);
    }
}
