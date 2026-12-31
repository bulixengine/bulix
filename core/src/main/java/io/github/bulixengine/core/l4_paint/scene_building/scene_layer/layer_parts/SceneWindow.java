package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

/**
 * 層が子を組んだスクロールの窓（BX-271。計画書 §1.12 決定 BI・§2.3 の L4a）。不変の値で、組んでいないチャンクを下に持つ子の並び
 * （{@code SceneChildren#window}）だけが持つ。
 *
 * <p>{@link #top}・{@link #bottom} は層の border-box の座標の縦の範囲（見える範囲に先読みの帯を足したもの。無限なら窓なし）で、子のチャンクの
 * うちこの範囲と交わるものを組んだ。{@link #own} は窓を親から受けずに層が決めたか（自分のスクロールで決めたスクロールコンテナと、子を
 * 動かして描くので窓を外した層）。親から受けた窓の層は、受けた窓が同じときだけ使い回す（{@code SceneWindows#reusable}）。
 * {@link #scroller} は自分のスクロール量で決めたか（スクロールが帯の半分より動いたら組み直す。{@code SceneWindows#stale}）。</p>
 */
public final class SceneWindow {
    public final float top, bottom;
    public final boolean own, scroller;

    public SceneWindow(float top, float bottom, boolean own, boolean scroller) {
        this.top = top;
        this.bottom = bottom;
        this.own = own;
        this.scroller = scroller;
    }

    @Override
    public String toString() {
        return "SceneWindow[" + top + ".." + bottom + (scroller ? " scroller" : own ? " own" : "") + "]";
    }
}
