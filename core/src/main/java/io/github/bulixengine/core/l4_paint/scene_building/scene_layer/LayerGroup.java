package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.AnchorScroll;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.CollapsedBorders;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.LayerEffects;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StickyConstraint;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;

/**
 * 層 {@link SceneLayer} が自分と子孫をまとめて動かす・切る・合成する・並べる性質（BX-399C）: 変形・切り抜き・角丸・効果・重なりの順・{@code sticky}・
 * アンカーへの追従・補間。描画と当たり判定が読む。どれも層を組むときに 1 度だけ解いた値で、読む側はスタイルへ戻らない。
 *
 * <p>持つ層は少ない（変形か効果を持つ層は、どの見本の文書でも 7% 以下）ので、何も持たない層は {@link #PLAIN} の 1 個を分け合う。</p>
 */
public final class LayerGroup {
    /** 何も持たない（重なりの順は 0）。 */
    static final LayerGroup PLAIN = new LayerGroup(null, null, null, null, null, SceneLayer.NO_LAYERS, null, null, 0, null, 0, null, false, null, null);

    /** {@code ::backdrop} の解いた値（ビューポートの全面に塗る色と不透明度）。 */
    public record Backdrop(int color, float opacity) {
        /** 何かを塗るか。 */
        public boolean paints() { return color >>> 24 != 0 && opacity > 0f; }
    }

    final Transform2D transform;
    final ClipShape clip;
    final ClipShape corners;
    public final LayerEffects effects;
    final StickyConstraint sticky;
    final SceneLayer[] stickyDescendants;
    final AnchorScroll follow;
    public final CollapsedBorders tableBorders;
    final int zIndex;
    final AnimationSpec anchorAnimation;
    /** 自分の命令の補間が描き続けさせる長さ（ms。{@link SceneLayer#motionMs}）。 */
    final int motionMs;
    final AnimationSpec textColorAnimation;
    final boolean transitionsTextColor;
    final DrawOps maskOps;
    public final Backdrop backdrop;

    private LayerGroup(Transform2D transform, ClipShape clip, ClipShape corners, LayerEffects effects, StickyConstraint sticky,
                       SceneLayer[] stickyDescendants, AnchorScroll follow, CollapsedBorders tableBorders, int zIndex, AnimationSpec anchorAnimation,
                       int motionMs, AnimationSpec textColorAnimation, boolean transitionsTextColor, DrawOps maskOps, Backdrop backdrop) {
        this.transform = transform;
        this.clip = clip;
        this.corners = corners;
        this.effects = effects;
        this.sticky = sticky;
        this.stickyDescendants = stickyDescendants;
        this.follow = follow;
        this.tableBorders = tableBorders;
        this.zIndex = zIndex;
        this.anchorAnimation = anchorAnimation;
        this.motionMs = motionMs;
        this.textColorAnimation = textColorAnimation;
        this.transitionsTextColor = transitionsTextColor;
        this.maskOps = maskOps;
        this.backdrop = backdrop;
    }

    /** 解いた値の組（全て初期値なら {@link #PLAIN}）。 */
    public static LayerGroup of(SceneLayerProps.Computed p, SceneLayer[] stickyDescendants, CollapsedBorders tableBorders, Motion m, DrawOps maskOps,
                         Backdrop backdrop) {
        if (p.transform() == null && p.clip() == null && p.corners() == null && p.effects() == null && p.sticky() == null
                && stickyDescendants.length == 0 && tableBorders == null && p.zIndex() == 0 && m == Motion.NONE && backdrop == null) return PLAIN;
        return new LayerGroup(p.transform(), p.clip(), p.corners(), p.effects(), p.sticky(), stickyDescendants, null, tableBorders, p.zIndex(),
                m.anchor, m.ms, m.textColor, m.transitionsTextColor, maskOps, backdrop);
    }

    /** 置き方（{@code sticky} の動ける範囲・アンカーへの追従）だけを替えた組。 */
    LayerGroup placed(StickyConstraint sticky, AnchorScroll follow) {
        return new LayerGroup(transform, clip, corners, effects, sticky, stickyDescendants, follow, tableBorders, zIndex, anchorAnimation, motionMs,
                textColorAnimation, transitionsTextColor, maskOps, backdrop);
    }

    /**
     * 層が自分で宣言した補間の、描画が読む値。
     *
     * @param anchor               節の錨のキーフレーム（{@link SceneLayer#anchorAnimation}）
     * @param ms                   描き続けさせる長さ
     * @param textColor            子孫の文字が継ぐ文字色のキーフレーム（無ければ null）
     * @param transitionsTextColor 文字色の遷移を宣言しているか
     */
    public record Motion(AnimationSpec anchor, int ms, AnimationSpec textColor, boolean transitionsTextColor) {
        public static final Motion NONE = new Motion(null, 0, null, false);
    }
}
