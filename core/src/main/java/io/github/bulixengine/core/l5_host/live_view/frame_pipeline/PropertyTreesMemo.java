package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l3_layout.scroll_and_viewport.ScrollOffsets;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollCurve;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;

/**
 * 直近のシーンの property tree（スクロール位置・ビューポートの寸法と、動いている錨の曲線・利用者の平行移動）の 1 層のメモ（計画書 §2.3）。鍵はシーンの根・
 * スクロール量の写し・減速の曲線の列・動いている値・平行移動の表の実体（{@code ==}）と、ビューポートの大きさ・時刻（動いている節があるときだけ）。動いている節が無い
 * フレームは、量が変わるまで同じ値を返す。論理の側の部品で、文書ごとに 1 つ（{@code LiveDocument}）。
 */
public final class PropertyTreesMemo {
    private Object root;
    private ScrollOffsets scroll;
    private ScrollCurve[] curves;
    private int width = -1, height = -1;
    /** スクロール量（と減速の曲線）とビューポートだけの木（錨の目標を渡す走査が読む）。 */
    private PropertyTrees scrollTrees;

    private MotionFrame motion;
    private PaintOffsets offsets;
    private double time;
    /** 変形の木（{@link #root} のシーンと {@link #motion} の曲線で作った。BX-283）と、それを添えた木。 */
    private TransformTree transform;
    private PropertyTrees trees;

    public PropertyTrees of(DisplayScene scene, ScrollOffsets scrolled, ScrollCurve[] easing, int w, int h, MotionFrame moving, PaintOffsets moved, double now) {
        if (scrollTrees == null || root != scene.root || scroll != scrolled || curves != easing || width != w || height != h) {
            if (root != scene.root) transform = null; // 変形の木はシーンの層を指す（BX-283）
            root = scene.root;
            scroll = scrolled;
            curves = easing;
            width = w;
            height = h;
            scrollTrees = PropertyTrees.of(scene, scrolled, easing, w, h);
            trees = null;
        }
        if (trees == null || moving != motion || moved != offsets || (!moving.isEmpty() && now != time)) {
            // 変形の木（BX-280・BX-281）。同じシーン・同じ曲線なら、時刻と平行移動だけを替えてカリングから外す層の列を共有する（BX-283）
            transform = transform != null && moving == motion ? transform.at(now, moved) : TransformTree.of(scene, moving, moved, now);
            motion = moving;
            offsets = moved;
            time = now;
            trees = scrollTrees.withTransform(transform);
        }
        return trees;
    }
}
