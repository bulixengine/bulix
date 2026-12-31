package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.Arrays;

/**
 * 1 つの列（器）の区切りを決める（CSS Fragmentation 3 §3・§4。BX-309 ⑧）。上から組む歩き手（{@link Fragmenter}）が列の上端から列の下端の少し先まで
 * 歩いて足した、分けられる単位（原子: 行・分けない箱・箱の辺・中身の下の余り）の上端と下端と区切りの印から、列に入れる原子と、次の列が始まる
 * 区切りの線を決める。原子は列ごとに作り直す（全体を集めない）。
 *
 * <ul>
 *   <li>原子は上端の順に詰める（float の中身と外の流れ・flex や grid の項目は同じ高さに並ぶ平行の流れ）。列に収まらない原子の前で区切り、
 *       強制の区切りでは必ず区切る。列の最初の原子は列より高くても置く（送ると無限に送り続ける）。</li>
 *   <li>避けたい区切り（{@code break-*: avoid}・orphans/widows・{@code break-inside: avoid} の中）と、辺の原子との間（区切れない）は、前の区切れる
 *       位置まで戻す（LayoutNG の {@code EarlyBreak}）。戻れなければ避けるのをやめる。平行の流れでは、区切りをまたぐ分けない原子があれば区切りを
 *       その原子の上端まで上げる。</li>
 *   <li>高さで切ってよい原子（中身の無い箱・中身の下の余り）は列の下端（または区切りの線）で切り、残りを次の列の上端から続ける。</li>
 *   <li>釣り合わせ（{@link ColumnFlow}）のために、列を高くすれば区切りが変わる最小の高さ（{@code minSpaceShortage}）を返す。</li>
 * </ul>
 */
final class ColumnBreaker {
    static final float EPS = Fragmentainer.EPS;
    /** 原子の印。 */
    static final int CUT = 1, FORCED = 2, AVOID = 4, GLUED = 8, AVOID_CUT = 16, CARRIED = 32, FITS = 64, HARD_AFTER = 128, WHOLE = 256, ROW = 512;

    float[] top = new float[32], bot = new float[32];
    /**
     * 原子ごとの列の下端の上限（列の座標。無ければ正の無限）と、次に足す原子の上限 {@link #capNext}。表が続く列では、表の中の原子は繰り返す脚注の
     * 行の分だけ上で区切る（BX-309 ⑨。{@link TableRepeat}）。
     */
    float[] cap = new float[32];
    float capNext = Float.POSITIVE_INFINITY;
    int[] flags = new int[32];
    int n;
    /** 原子を足さず、下端の最大と分けない最も高い原子だけを数える（釣り合わせの最初の見積もり）。 */
    boolean measure;
    float measuredBottom, tallest;

    // 決めた結果
    /** 列が持つ原子（足した順）。 */
    boolean[] held = new boolean[32];
    /** 区切りの線（次の列の上端にあたる列の座標。区切らなければ無限）。 */
    float line;
    /** 列が持つ中身の下端（列の上端から）。 */
    float bottom;
    /** 列を高くすれば区切りが変わる最小の高さ（区切らなければ無限）と、それが切る原子から来たか（高さで切る原子は少し高くするだけで変わる）。 */
    float shortage;
    boolean shortageFromCut;
    /** 列に置いた入れ子の段組の行の数が変わり得る最小の伸び（{@link #noteNested}。分からなければ NaN）。区切りを決めるときに足す。 */
    private float nested;
    /** 区切りを探して、丸ごと数えた原子（{@link #WHOLE}）の直後の位置を退けたか・退けた原子の最も前の番号。 */
    private boolean passedWhole;
    private int passedFrom;
    /** 平行の流れ（上端の順が足した順と違う）。 */
    boolean parallel;

    /** 測るとき、分けない最も高い原子の高さに {@code h} を数える（丸ごと数えた箱の行と辺。{@link #tallest}）。 */
    void noteTall(float h) {
        tallest = Math.max(tallest, h);
    }

    /**
     * 決めた区切りが、丸ごと数えた原子（{@link #WHOLE}）を行ごとに数えても同じか: 全て区切りの線より上で終わって列に残り、区切りを探して
     * その直後の位置を退けていない（退けたなら、行ごとに数えれば中の行の間を探す）。
     */
    boolean holdsWhole() {
        if (passedWhole) return false;
        for (int i = 0; i < n; i++) if (has(i, WHOLE) && (!held[i] || bot[i] > line + EPS)) return false;
        return true;
    }

    /**
     * 行ごとに数え直す最初の原子の番号（{@link #holdsWhole} が偽のとき）: 列に残らないか区切りの線をまたぐ丸ごとの原子と、区切りを探して直後の
     * 位置を退けた丸ごとの原子のうち最も前。それより前の丸ごとの原子は、行ごとに数えても区切りを変えない。平行の流れは 0（全て数え直す）。
     */
    int wholeFrom() {
        if (parallel) return 0;
        int from = passedWhole ? passedFrom : n;
        for (int i = 0; i < from; i++) {
            if (has(i, WHOLE) && (!held[i] || bot[i] > line + EPS)) {
                from = i;
                break;
            }
        }
        return from;
    }

    void reset(boolean measure) {
        n = 0;
        this.measure = measure;
        measuredBottom = Float.NEGATIVE_INFINITY;
        tallest = 0;
        nested = Float.POSITIVE_INFINITY;
        capNext = Float.POSITIVE_INFINITY;
    }

    /** 原子を足して番号を返す（数えるだけのときは -1）。 */
    int add(float t, float b, int f) {
        if (measure) {
            measuredBottom = Math.max(measuredBottom, b);
            if ((f & CUT) == 0 || (f & AVOID_CUT) != 0) tallest = Math.max(tallest, b - t);
            return -1;
        }
        if (n == top.length) {
            int m = n * 2;
            top = Arrays.copyOf(top, m);
            cap = Arrays.copyOf(cap, m);
            bot = Arrays.copyOf(bot, m);
            flags = Arrays.copyOf(flags, m);
            held = Arrays.copyOf(held, m);
        }
        top[n] = t;
        bot[n] = b;
        cap[n] = capNext;
        flags[n] = f;
        return n++;
    }

    boolean has(int i, int f) {
        return (flags[i] & f) != 0;
    }

    void set(int i, int f, boolean on) {
        if (i < 0) return;
        flags[i] = on ? flags[i] | f : flags[i] & ~f;
    }

    /** 原子 {@code first} の直前の区切り（強制・回避）を、箱の上の辺の原子 {@code edge} の直前へ移す。 */
    void liftBefore(int first, int edge) {
        if (has(first, FORCED)) {
            set(edge, FORCED, true);
            set(first, FORCED, false);
            set(first, GLUED, true);
            set(edge, AVOID, false);
        } else if (has(first, AVOID)) {
            set(edge, AVOID, true);
        }
    }

    /** 原子 {@code first} の直前の区切りを捨てる（layout containment の箱の中の最初の子の区切りは外へ伝わらない）。 */
    void dropBefore(int first) {
        set(first, FORCED, false);
        set(first, AVOID, false);
    }

    /** 列の中に前の列から続く原子か新しい原子があるか（列の先頭の判定）。 */
    boolean isEmpty() {
        return n == 0;
    }

    // ==========================================
    // 区切りを決める
    // ==========================================

    private int[] ord = new int[32];

    /**
     * 列の高さ {@code limit} で区切りを決める。{@code fresh} は新しい列の高さ（{@code break-inside: avoid} の切れる原子を、新しい列に送れば
     * 収まるなら切らない）。
     */
    void decide(float limit, float fresh) {
        if (ord.length < n) ord = new int[held.length];
        for (int i = 0; i < n; i++) {
            ord[i] = i;
            held[i] = false;
        }
        parallel = false;
        passedWhole = false;
        passedFrom = Integer.MAX_VALUE;
        for (int i = 1; i < n; i++) if (top[i] < top[i - 1] - EPS) { parallel = true; break; }
        if (parallel) sortByTop();
        // 同じ上端に並ぶ原子（grid・flex の行の項目）のどれかの前の区切りの印は、その行の前の区切りの印（CSS Flexbox 1 §10: 項目の break-before は
        // 行へ伝わる。強制は避けるに勝つ。WPT grid-item-fragmentation-032・-046・multi-line-row-flex-fragmentation-050）
        for (int p = 1; p < n; p++) {
            int i = ord[p];
            if (!has(i, FORCED) && !has(i, AVOID)) continue;
            int q = has(i, FORCED) ? sameTop(p) : rowStart(p);
            if (q == p) continue;
            if (has(i, FORCED)) {
                set(ord[q], FORCED, true);
                set(ord[q], AVOID, false);
                set(ord[q], GLUED, false);
                for (int r = q + 1; r <= p; r++) set(ord[r], FORCED, false); // 行の前の 1 つの区切り（列の先頭の行なら区切らない）
            } else if (!has(ord[q], FORCED)) {
                set(ord[q], AVOID, true);
            }
        }
        boolean carried = false;
        for (int i = 0; i < n; i++) if (has(i, CARRIED)) { carried = true; break; }
        line = Float.POSITIVE_INFINITY;
        shortage = Float.POSITIVE_INFINITY;
        shortageFromCut = false;
        if (Float.isNaN(nested)) {
            shortage = 0;
            shortageFromCut = true;
        } else {
            noteShortage(nested);
        }
        int firstNew = -1; // 新しい原子の最初の位置（詰める順）
        boolean open = false;
        float openLine = limit; // 切る原子を切る位置（原子の上限のうち最も上）
        int brkPos = n;
        for (int p = 0; p < n; p++) {
            int i = ord[p];
            float li = Math.min(limit, cap[i]);
            if (has(i, CARRIED)) {
                held[i] = true;
                if (bot[i] > li + EPS) {
                    open = true;
                    openLine = Math.min(openLine, li);
                    noteCut(bot[i] - li);
                }
                continue;
            }
            if (open && top[i] >= openLine - EPS) { // 列の下端より下で始まる原子: 切る原子を列の下端で切って次の列へ
                line = openLine;
                brkPos = p;
                break;
            }
            boolean any = firstNew >= 0 || carried;
            boolean cutsHere = top[i] < li - EPS && (cuts(i, fresh) || has(i, FITS));
            boolean force = has(i, FORCED) && any;
            boolean over = any && bot[i] > li + EPS && !cutsHere;
            if (force || over) {
                int minBrk = firstNew >= 0 ? (carried ? firstNew : firstNew + 1) : p;
                int brk = force ? p : back(p, minBrk);
                if (brk >= 0 && !force && parallel) brk = belowStraddlers(brk, minBrk, fresh);
                // 前の列から続く原子だけを残す区切りは、列の上端より下でなければ進まない（同じ位置で区切り続けない）
                if (brk >= 0 && carried && brk == firstNew && top[ord[brk]] <= EPS) brk = -1;
                if (brk >= 0) {
                    line = top[ord[brk]];
                    brkPos = brk;
                    if (over || bot[i] > li + EPS) noteShortage(bot[i] - li);
                    break;
                }
            }
            if (firstNew < 0) firstNew = p;
            held[i] = true;
            if (cuts(i, fresh) && bot[i] > li + EPS) {
                open = true;
                openLine = Math.min(openLine, li);
                noteCut(bot[i] - li);
            } else if (bot[i] > li + EPS) {
                noteShortage(bot[i] - li); // 列の先頭で列より高い原子
            }
            if (has(i, HARD_AFTER)) { // 入れ子の段組の行: 後ろは次の列へ
                line = Math.max(bot[i], top[i]);
                brkPos = p + 1;
                break;
            }
        }
        if (brkPos == n && open) line = openLine;
        for (int p = brkPos; p < n; p++) held[ord[p]] = false;
        // 平行の流れは区切りの線で切る: 上端が線より上の原子だけを持つ（上端の並べ替えで同じ上端の原子が区切りの前後に分かれても、次の列と重ねない）
        if (parallel && line < Float.POSITIVE_INFINITY) for (int i = 0; i < n; i++) held[i] = has(i, CARRIED) || top[i] < line - EPS;
        bottom = 0;
        for (int i = 0; i < n; i++) {
            if (!held[i]) continue;
            bottom = Math.max(bottom, carries(i, limit) ? line : bot[i]);
        }
    }

    /**
     * 前の区切れる位置（避けたい区切り・辺の原子との間・同じ行の項目の間を飛ばす。戻れなければ避けるのをやめ、それでも無ければ -1）。行の項目の間で
     * 区切ると、区切りの線と同じ上端の項目が前の列に残る（行は行ごとに送る。BX-309 ⑨）。
     */
    private int back(int p, int minBrk) {
        int brk = p;
        while (brk >= minBrk && (has(ord[brk], AVOID) || has(ord[brk], GLUED) || rowStart(brk) != brk)) brk = backOne(brk);
        if (brk >= minBrk) return brk;
        brk = p;
        while (brk >= minBrk && (has(ord[brk], GLUED) || rowStart(brk) != brk)) brk = backOne(brk);
        return brk >= minBrk ? brk : -1;
    }

    /** 詰める順の位置 {@code p} の原子と同じ上端に並ぶ、前の列から続かない高さのある原子の最初の位置。 */
    private int sameTop(int p) {
        float t = top[ord[p]];
        int q = p;
        while (q > 0 && Math.abs(top[ord[q - 1]] - t) <= EPS && bot[ord[q - 1]] > top[ord[q - 1]] + EPS && !has(ord[q - 1], CARRIED)) q--;
        return q;
    }

    /**
     * 位置 {@code p} の原子が始める flex・grid の行の最初の位置（{@link #sameTop} のうち、行の項目の最初の原子 {@link #ROW} どうしが並ぶ範囲。
     * float と横の中身のように同じ上端に並ぶだけの原子は行にしない。WPT class-c-breakpoint-after-float-000）。
     */
    private int rowStart(int p) {
        if (!has(ord[p], ROW)) return p;
        int q = p;
        while (q > 0 && has(ord[q - 1], ROW) && sameTop(q) < q) q--;
        return q;
    }

    /** 区切りの位置 {@code brk} を退けて 1 つ前へ（直前が丸ごと数えた原子なら印を残す）。 */
    private int backOne(int brk) {
        if (brk > 0 && has(ord[brk - 1], WHOLE)) {
            passedWhole = true;
            passedFrom = Math.min(passedFrom, ord[brk - 1]);
        }
        return brk - 1;
    }

    /** 平行の流れ: 区切り {@code brk} の上端をまたぐ、列が持つ分けない原子があれば、区切りをその原子の前へ上げる。 */
    private int belowStraddlers(int brk, int minBrk, float fresh) {
        for (boolean moved = true; moved; ) {
            moved = false;
            float y = top[ord[brk]];
            for (int q = Math.max(0, minBrk - 1); q < brk; q++) {
                int a = ord[q];
                if (!held[a] || has(a, CARRIED) || cuts(a, fresh) || top[a] >= y - EPS || bot[a] <= y + EPS) continue;
                if (q < minBrk) return brk;
                brk = q;
                moved = true;
                break;
            }
        }
        return brk;
    }

    /** 原子 {@code i} を列の下端で切るか（{@code break-inside: avoid} の中なら、列の上端から始まって新しい列にも収まらないときだけ）。 */
    private boolean cuts(int i, float fresh) {
        return has(i, CUT) && !(has(i, AVOID_CUT) && (bot[i] - top[i] <= fresh + EPS || top[i] > EPS));
    }

    /** 列が持つ切ってよい原子 {@code i} を、区切りの線で切って次の列へ続けるか。 */
    boolean carries(int i, float limit) {
        if (!held[i] || !Float.isFinite(line) || bot[i] <= line + EPS) return false;
        return has(i, CARRIED) || (has(i, CUT) && (parallel || bot[i] > Math.min(limit, cap[i]) + EPS));
    }

    private void noteShortage(float s) {
        if (s > EPS && s < shortage) {
            shortage = s;
            shortageFromCut = false;
        }
    }

    /**
     * 列に置いた入れ子の段組の行の数が変わり得る列の高さの最小の伸び {@code s}（{@link NestedRows#shortage}）を数える。分からなければ（NaN）
     * 高さで切る原子と同じく二分探索へ回す。
     */
    void noteNested(float s) {
        nested = Float.isNaN(s) || Float.isNaN(nested) ? Float.NaN : Math.min(nested, s);
    }

    private void noteCut(float s) {
        if (s > EPS && s < shortage) {
            shortage = s;
            shortageFromCut = true;
        }
    }

    /** 詰める順を上端の順に（同じ上端は足した順。安定な挿入の並べ替え。列の原子は少ない）。 */
    private void sortByTop() {
        for (int a = 1; a < n; a++) {
            int v = ord[a];
            int b = a - 1;
            while (b >= 0 && top[ord[b]] > top[v]) {
                ord[b + 1] = ord[b];
                b--;
            }
            ord[b + 1] = v;
        }
    }
}
