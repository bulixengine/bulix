package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxNode;

/**
 * 通した流れの外の層の位置の基準（M9-2C。計画書 §3.5 M9-2C の Transform・Scroll の参照）: 層を置いた包含ブロックの層（{@code placer}。流れの外の断片を
 * 持つ断片の箱）と、その層の子の座標での層の位置 {@code (x, y)}。
 *
 * <p>流れの外の層は描く順の親（道の上の重ねの文脈）の子に置くが、位置は包含ブロックに従う。間の層がスクロール・sticky で動くときは、描く順の親からの
 * 位置では表せないので、層を置く式（{@link ScrollTree#place}）がこの基準から求める: 置いた層の子の原点（たどる側が {@link OofBases} で渡す）に
 * {@code (x, y)} を足す。以前は間のスクロールコンテナを列にして量を戻し（{@code AnchorScroll#undone}）、sticky は道を止めた。</p>
 */
record OofBase(BoxNode placer, float x, float y) {
    boolean same(OofBase o) {
        return o != null && o.placer == placer && Float.floatToRawIntBits(o.x) == Float.floatToRawIntBits(x)
                && Float.floatToRawIntBits(o.y) == Float.floatToRawIntBits(y);
    }
}
