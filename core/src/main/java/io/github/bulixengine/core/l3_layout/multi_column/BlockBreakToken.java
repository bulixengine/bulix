package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;

/**
 * 器の境で中断した 1 つの箱の、再開の入力（CSS Fragmentation 3。LayoutNG の {@code BlockBreakToken}。BX-309 ⑧）。上から組む歩き手
 * （{@link Fragmenter}）が、列（器）を 1 つ組むたびに途中の箱ごとに作り、次の列はこれを読んで続きから組む。値は 1 回の段組の組みの中だけで使い、
 * 断片にもキャッシュの鍵にも残さない（切り出した断片の印は {@code BreakToken}）。
 *
 * @param consumed 次の断片の上端にあたる、箱の全体の断片の座標（border-box の上端から）。前の断片が持った中身はこれより上
 * @param used     前の断片の高さの和（{@code consumedBlockSize}。指定した高さの箱の残りの高さは、指定した高さからこれを引いた値）
 * @param child    子の流れの通し番号で、まだ始まっていない最初の子（これより前で印の無い子は終わっている。前の列から続く子は自分の印を持ち、これより後ろで先に終わった子は {@link #DONE} を持つ）
 * @param spanner  スパナーの後ろから再開する（列の並びの終わり）
 * @param rows     入れ子の段組を器で分けた行（入れ子の段組でなければ null）
 * @param row      次に置く行の番号（{@link #rows} があるとき）
 * @param from     次の列が子の流れを歩き始める番号（これより前の子は終わっていて、印も無い。{@link #child} 以下）
 * @param markedTo 印を持つ子の最も後ろの番号（無ければ -1、分からなければ {@code Integer#MAX_VALUE}）。これより後ろで列の下端より下の子は歩かない
 * @param fromReach {@link #from} より前の子の下端の最大（親の内容ボックスの上端から。子が無ければ負の無限）
 * @param as       続きを歩く断片（列をまたぐ float を送るために器つきで組み直した箱。{@link FloatPush}。全体の断片を歩くなら null）。印の座標はこの断片の座標
 */
record BlockBreakToken(float consumed, float used, int child, boolean spanner, NestedRows rows, int row, int from, int markedTo, float fromReach,
                       LayoutFragment as) {
    /** まだ始まっていない兄弟より後ろの番号で、前の列で終わった子の印（位置の上下ではなく、印で終わったと分かる）。 */
    static final BlockBreakToken DONE = column(0, 0, 0);

    /** 子の流れの歩き始めを記さない印（子を先頭から歩く）。 */
    static BlockBreakToken column(float consumed, float used, int child) {
        return new BlockBreakToken(consumed, used, child, false, null, 0, 0, Integer.MAX_VALUE, Float.NEGATIVE_INFINITY, null);
    }

    /** 入れ子の段組の行 {@code rows} の {@code row} 番目から再開する印。 */
    static BlockBreakToken rows(float consumed, float used, NestedRows rows, int row) {
        return new BlockBreakToken(consumed, used, 0, false, rows, row, 0, Integer.MAX_VALUE, Float.NEGATIVE_INFINITY, null);
    }

    BlockBreakToken withUsed(float u) {
        return new BlockBreakToken(consumed, u, child, spanner, rows, row, from, markedTo, fromReach, as);
    }

    /** 続きを断片 {@code f} で歩く印（{@link #as}）。 */
    BlockBreakToken walking(LayoutFragment f) {
        return new BlockBreakToken(consumed, used, child, spanner, rows, row, from, markedTo, fromReach, f);
    }
}
