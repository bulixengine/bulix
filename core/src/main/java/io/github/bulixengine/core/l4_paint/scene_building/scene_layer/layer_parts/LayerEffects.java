package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.CompositeOp;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;

import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import java.util.List;

/**
 * スタッキングコンテキストの合成効果（不透明度・フィルター・混合モード・マスク・{@code backdrop-filter}）。
 * 全て既定値なら {@code SceneLayer#effects} は {@code null} にする。{@code maskComposites} はマスクの層ごとの {@code mask-composite}
 * の演算（先頭が一番上の層。全て {@code add} なら空。BX-323B ②）。
 */
public record LayerEffects(
        float opacity,
        List<FilterOp> filters,
        BlendMode blendMode,
        boolean isolate,
        boolean masked,
        boolean luminanceMask,
        List<CompositeOp> maskComposites,
        List<FilterOp> backdropFilters,
        ClipShape backdropShape
) {
    public LayerEffects {
        filters = filters == null || filters.isEmpty() ? List.of() : List.copyOf(filters);
        backdropFilters = backdropFilters == null || backdropFilters.isEmpty() ? List.of() : List.copyOf(backdropFilters);
        if (blendMode == null) blendMode = BlendMode.NORMAL;
        maskComposites = maskComposites == null || maskComposites.isEmpty() ? List.of() : List.copyOf(maskComposites);
    }

    public boolean hasBackdrop() {
        return !backdropFilters.isEmpty();
    }

    /**
     * フィルターが層の画素を外へ広げる幅（CSS px。ぼかしと影。無ければ 0）。描き直す範囲（{@code SceneDamage}）と層の包含矩形
     * （{@code SceneLayer#boundsMinX} ほか。描くフレームのカリング）が同じ規則で広げる。
     */
    public float filterReach() {
        return reachOf(filters);
    }

    /** フィルターの列 {@code filters} が画素を外へ広げる幅（フィルターの座標の単位。{@link #filterReach} と同じ規則）。 */
    public static float reachOf(List<FilterOp> filters) {
        float outset = 0f;
        for (FilterOp f : filters) {
            if (f.kind() == FilterOp.Kind.BLUR) outset += 3f * f.amount() + DrawOps.INK_PAD;
            else if (f.kind() == FilterOp.Kind.DROP_SHADOW) outset += Math.max(Math.abs(f.dx()), Math.abs(f.dy())) + 3f * f.amount() + DrawOps.INK_PAD;
        }
        return outset;
    }

    /**
     * 背景のフィルターの列 {@code filters} が貼る形の外を読む幅（フィルターの座標の単位。BX-313I）: ぼかしの 3σ と影のずれの両軸の和（描画器の
     * 読む範囲〈{@code LayerFx.backdropArea}〉と同じ式）に縁の余白を足す。座標を写した後に足す丸めの余白は {@link #BACKDROP_READ_PAD}。
     * 描き直す範囲（{@code SceneDamage}）と走査器の記録（{@code BackdropRecord}）が同じ規則で読む範囲を決める。
     */
    public static float backdropReachOf(List<FilterOp> filters) {
        float reach = 0f;
        for (FilterOp f : filters) {
            if (f.kind() == FilterOp.Kind.BLUR) reach += 3f * f.amount() + DrawOps.INK_PAD;
            else if (f.kind() == FilterOp.Kind.DROP_SHADOW) reach += Math.abs(f.dx()) + Math.abs(f.dy()) + 3f * f.amount() + DrawOps.INK_PAD;
        }
        return reach;
    }

    /** 背景の読む範囲に、座標を写した後で足す余白（CSS px。描画器はデバイス画素へ外へ丸めて 2 px 広げる。画素比 0.75 以上を覆う）。 */
    public static final float BACKDROP_READ_PAD = 4f;
}
