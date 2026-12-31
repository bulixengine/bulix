package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;

/**
 * 描画側（{@link Painter}）が描く項目について走査器（{@link SceneWalker}）に問う、層の文脈（BX-234。計画書 §3.4）。
 * 描画側は項目の列の位置で走査器に姿勢・祖先・範囲を問わず、走査器が渡すこの文脈だけを読む（走査器がシーンを直接たどる BX-206B で、
 * 文脈の出どころを列から層の階層に替えても描画側は変わらない）。
 *
 * <p>走査器は文脈の実体を使い回す: 渡された呼び出しの間だけ有効で、描画側は持ち続けない（同一性で覚えない。覚えるなら鍵で）。</p>
 */
public interface LayerContext {
    /**
     * 持ち主が、項目の属する保つ層（BX-293。{@link Painter#retained}）の外にある印（{@link #owner} が返す）。描画側はその持ち主のクリップの部品を
     * 層の中では掛けず、層を重ねるときに掛ける。
     */
    Resolved OUTSIDE = new Resolved(io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D.IDENTITY, 1f, 1f, java.util.List.of(), null);

    /**
     * 文脈の祖先の箱（自分を含む）のうち、錨の鍵が {@code key}（{@link io.github.bulixengine.core.l4_paint.paint_item.PaintItem#key}）の箱の姿勢（無ければ null）。
     * クリップの持ち主は項目の祖先の箱なので、持ち主の鍵から姿勢を引く（{@code id} では引かない。祖先と子孫が同じ {@code id} のことがある）。同じフレームの中では、同じ箱は同じ実体を返す（{@link Resolved} の同一性で、作ったクリップの前提を確かめられる）。
     */
    Resolved owner(long key);

    /** 描く項目の文脈（{@link Painter#drawItem}）。 */
    interface Item extends LayerContext {
        /** 項目の姿勢（親から引き継ぐ変形）と祖先の不透明度。 */
        Resolved resolved();

        /** 項目の補間値（色など。姿勢を親と共有する項目でも、その項目自身のもの）。 */
        AnimatedValues anim();
    }
}
