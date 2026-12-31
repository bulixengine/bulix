package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.Arrays;

/**
 * 段組の容器が列を置くたびに残す印を記録する部品（{@link ColumnFlow}。BX-309）: 列の間の線（{@code column-rule}）と、組んだ中身の座標から列の座標への
 * 窓（流れの外の子孫の静的位置を列へ写す。{@link #map}）。
 */
public final class ColumnMarks {
    private static final float EPS = Fragmentainer.EPS;

    private final Columns c;
    private final boolean rtl;
    private final float ruleW, insetL, insetT;
    /** 線の矩形 {x, y, w, h}（border-box 基準）を 4 つずつ。 */
    private float[] rules = new float[0];
    private int nr;
    /** 窓の上端（組んだ中身の座標）・横・縦の移し・列が最初に中身を置く子の番号（列・スパナーごと。置いた順。番号の無い窓は -1）。 */
    private float[] win = new float[16];
    private int nw;

    ColumnMarks(Columns c, boolean rtl, float ruleW, float insetL, float insetT) {
        this.c = c;
        this.rtl = rtl;
        this.ruleW = ruleW;
        this.insetL = insetL;
        this.insetT = insetT;
    }

    /** 中身のある {@code used} 列の間（列の並びの上端 {@code top}・高さ {@code height}。内容ボックスの上端から）に線の矩形を足す。 */
    void addRules(int used, float top, float height) {
        if (ruleW <= 0 || height <= 0) return;
        for (int k = 1; k < used; k++) {
            float center = c.x(rtl ? k : k - 1, rtl) + c.width() + c.gap() / 2; // 列 k-1 と列 k の間（rtl は列 k の右）
            if (nr * 4 == rules.length) rules = Arrays.copyOf(rules, Math.max(8, rules.length * 2));
            rules[nr * 4] = insetL + center - ruleW / 2;
            rules[nr * 4 + 1] = insetT + top;
            rules[nr * 4 + 2] = ruleW;
            rules[nr * 4 + 3] = height;
            nr++;
        }
    }

    /** 線の矩形（無ければ null）。 */
    float[] rules() {
        return nr == 0 ? null : Arrays.copyOf(rules, nr * 4);
    }

    /**
     * 組んだ中身の座標 {@code from} から下を、横 {@code dx}・縦の位置 {@code dy}（内容ボックスの上端から）へ写す窓を足す。{@code first} は窓（列）が
     * 最初に中身を置く子の流れの番号（前の列から続く子か、まだ始まっていない子。無ければ -1）。
     */
    void addWindow(float from, float dx, float dy, int first) {
        if (nw * 4 == win.length) win = Arrays.copyOf(win, win.length * 2);
        win[nw * 4] = from;
        win[nw * 4 + 1] = dx;
        win[nw * 4 + 2] = dy - from;
        win[nw * 4 + 3] = first;
        nw++;
    }

    /** 窓の 4 つ組（無ければ null。{@link ColumnResult#windows}）。 */
    float[] windows() {
        return nw == 0 ? null : Arrays.copyOf(win, nw * 4);
    }

    /**
     * 組んだ中身の座標の点の流れの外の箱の静的位置 {@code p}（border-box 基準。内容ボックスの上端 {@code insetT}）を、それが入る列へ写す（{@code w} は
     * {@link ColumnResult#windows}。BX-309 ②）。区切りの位置にちょうど置いた、次の流れの中の子の前の箱（{@link PendingOof#next}）は、
     * その子が次の列で始まるなら区切りの前の列に入る（LayoutNG と同じく、前の兄弟の {@code break-after}・次の兄弟が収まらない区切りは、次の流れの中の
     * 子の前で取る。WPT css-break multi-line-row-flex-fragmentation-021・single-line-row-flex-fragmentation-014。BX-309 ⑨）。
     */
    public static PendingOof map(float[] w, PendingOof p, float insetT) {
        if (w == null || w.length == 0) return p;
        float y = p.y() - insetT;
        int k = 0;
        for (int i = 1; i * 4 < w.length; i++) {
            if (w[i * 4] > y + EPS) continue; // 上端が点より下の窓
            boolean tie = w[i * 4] >= y - EPS, first = w[i * 4 + 3] >= 0;
            if (tie && first && p.next() >= 0 && p.next() <= w[i * 4 + 3]) continue; // 窓の最初の中身より前の箱
            k = i; // 上端が点より上の最後の窓
        }
        return p.shift(w[k * 4 + 1], w[k * 4 + 2]);
    }
}
