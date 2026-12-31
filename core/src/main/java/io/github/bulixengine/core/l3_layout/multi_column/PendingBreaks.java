package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;

/**
 * 次に足す原子の直前の区切りへ載せる印の保留（{@link Fragmenter} の部品。BX-309 ⑧）: {@code break-before}・{@code break-after} の強制と回避、辺の原子と
 * 隣の原子の間（区切れない）、{@code break-inside: avoid} の箱の中（箱の最初の原子の後ろの区切りを避ける）。
 */
final class PendingBreaks {
    /** 中の区切りを避ける箱が前の列から続く（列の全ての原子の前の区切りを避ける）。 */
    static final int ALL = -2;

    boolean force, avoid, glue;
    /** 歩いている箱が子を行に並べる容器か（{@code BreakRules#rowItems}）と、次に足す原子が行の項目の最初の原子か。 */
    boolean rowItems, item;
    /** 中の区切りを避ける箱の最初の原子の番号（無ければ -1、前の列から続けば {@link #ALL}）。 */
    int avoidFrom = -1;

    void reset() {
        force = avoid = glue = rowItems = item = false;
        avoidFrom = -1;
    }

    /** 強制・回避・辺の保留を消す（スパナーそのものが区切り）。 */
    void clear() {
        force = avoid = glue = false;
    }

    /** 行に並べる容器を出る（項目の印を容器の後ろの原子へ残さない）。{@code outer} は外の箱の {@link #rowItems}。 */
    void leaveRow(boolean outer) {
        rowItems = outer;
        item = false;
    }

    /** {@code break-before} / {@code break-after} の値を、次に足す原子の直前の区切りへ載せる。 */
    void control(PropertyKeywords.BreakBetween v) {
        if (v == null) return;
        if (v.forcesColumn()) force = true;
        else if (v.avoidsColumn()) avoid = true;
    }

    void avoidNext() {
        avoid = true;
    }

    /** 次に足す原子の直前では区切らない（辺の原子と隣の原子の間。強制の区切りだけがここで区切れる）。 */
    void glueNext() {
        glue = true;
    }

    /** 番号 {@code atomNo} の原子の印（{@code extra} に保留を足す）を返し、保留を消す。 */
    int flags(int extra, int atomNo) {
        int f = extra;
        boolean cut = (extra & ColumnBreaker.CUT) != 0;
        if (force) f |= ColumnBreaker.FORCED;
        // 強制が避けるに勝つ（§3.1）。break-inside: avoid の箱の中の区切りも避ける（箱の最初の原子の前は箱の外の区切り。区切れない辺との間には付けない）
        if ((avoid || (avoidFrom != -1 && (avoidFrom == ALL || atomNo > avoidFrom) && !glue)) && !force) f |= ColumnBreaker.AVOID;
        if (glue && !force) f |= ColumnBreaker.GLUED;
        if (cut && avoidFrom != -1) f |= ColumnBreaker.AVOID_CUT;
        if (item) f |= ColumnBreaker.ROW;
        force = avoid = glue = item = false;
        return f;
    }

    /** 保留の強制・回避を取り出して消す。{@code discard} なら捨てて、何も返さない。 */
    boolean[] take(boolean discard) {
        boolean[] r = {force, avoid};
        force = avoid = false;
        return discard ? new boolean[2] : r;
    }

    void restore(boolean[] p) {
        force |= p[0];
        avoid |= p[1];
    }
}
