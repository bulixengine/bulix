package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;

/**
 * 箱の整形の種類と、書字方向の根の判定（BX-419B）。箱の入力だけから決まる純粋関数で、どの実装が組むかは知らない（種類から実装を選ぶのは
 * {@code FormattingEngines} だけ）。「この箱は flex か」のような問いは、実装の実例を比べずにここへ聞く。
 */
public enum FormattingKind {
    BLOCK, FLEX, GRID, TABLE,
    /** 中身を整形しない置換要素。 */
    REPLACED,
    /** 書字方向が置かれた流れと違う箱（書字方向の根。中身は根の書字方向で {@link #ofBox} の種類が組む）。 */
    ORTHOGONAL;
    /** 書字方向 {@code wm} の流れに置かれた箱の種類（根の中身を根の書字方向で組むときは {@code wm} が根の書字方向なので、{@link #ofBox}）。 */
    public static FormattingKind of(BoxNode node, int wm) {
        return adapts(node, wm) ? ORTHOGONAL : ofBox(node);
    }

    /** 書字方向を見ない、箱そのものの種類。 */
    public static FormattingKind ofBox(BoxNode node) {
        if (replaced(node)) return REPLACED;
        if (node.kind.flexContainer()) return FLEX;
        if (node.kind.tableContainer()) return TABLE;
        return node.kind.gridContainer() ? GRID : BLOCK;
    }

    /** 中身を整形しない置換要素か（入力側が写しを作った箱。{@code button} は中身を持つので含めない）。 */
    public static boolean replaced(BoxNode n) {
        return n.replaced() != null && n.pseudo == BoxNode.Pseudo.NONE;
    }

    /** 書字方向 {@code wm} の流れに置かれた箱 {@code n} を書字方向の根として別に組むか（書字方向の根で、自分の書字方向が {@code wm} と違う）。 */
    public static boolean adapts(BoxNode n, int wm) {
        return n.orthogonal != 0 && n.kind != BoxKind.NONE && wm != ownFlow(n);
    }

    /**
     * 書字方向 {@code wm} の流れに置かれた箱 {@code n} が制約の使えるブロックの寸法（{@link ConstraintSpace#availableBlockSize}）を読むか:
     * 直交フローの根だけ（行の長さの上限。平行な根は親の寸法をそのまま使う）。
     */
    public static boolean readsAvailableBlockSize(BoxNode n, int wm) {
        return n.orthogonal != 0 && WritingModes.orthogonal(wm, ownFlow(n));
    }

    /** 書字方向の根の書字方向（{@code WritingModes} の定数）。 */
    public static int ownFlow(BoxNode n) {
        return n.orthogonal & 0x0F;
    }

    /**
     * 書字方向 {@code wm} の流れに置かれた箱 {@code b} の中身を組む書字方向（{@code WritingModes} の定数）: 書字方向の根なら自分の、それ以外（根に
     * ならない疑似要素を含む）は置かれた流れの書字方向。
     */
    public static int ownFlow(BoxNode b, int wm) {
        return b.orthogonal != 0 ? ownFlow(b) : wm;
    }
}
