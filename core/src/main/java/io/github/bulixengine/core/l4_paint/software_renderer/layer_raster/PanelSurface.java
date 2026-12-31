package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelImage;
import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.MotionFrame;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;

/**
 * 1 枚の窓が映す 3D の板 1 枚の絵: 板の層を根にしたシーンを、板の大きさの CPU の画素へ描く入れ子の描画器（BX-213J。{@link SceneWorlds} が持つ）。主のフレームの
 * スクロール量・補間・平行移動・3D の写しをそのまま使うので、板だけのためのフレームの値は要らない。描き直すのは前のフレームとの違いだけ。
 */
final class PanelSurface {
    final long viewport;
    final int number;
    final SceneRasterizer raster;
    private final int width, height;
    /** 板の層を根にしたシーン（層が同じ間は同じ実体）と、その変形の木（補間の曲線が同じ間は時刻だけを替える）。 */
    private DisplayScene scene;
    private TransformTree transform;
    private MotionFrame motion;
    private PanelImage image = PanelImage.EMPTY;

    PanelSurface(long viewport, PanelFace panel, float density, PaintResources resources, SceneRasterizer prior) {
        this.viewport = viewport;
        this.number = panel.number();
        this.width = panel.width();
        this.height = panel.height();
        this.raster = prior != null ? prior.resized(width, height, density) : new SceneRasterizer(width, height, density, resources, SceneRasterizer.Switches.DEFAULT);
        raster.retained.enabled = false; // 板の中は層を保たない（範囲だけを描き直す）
    }

    boolean fits(PanelFace panel, float density) {
        return panel.width() == width && panel.height() == height && raster.dpr == density;
    }

    /** フレーム {@code frame} の板の層 {@code layer} を描く（変わっていなければ何もしない）。 */
    void draw(RenderFrame frame, SceneLayer layer) {
        SceneSource from = frame.scene();
        MotionFrame curves = from.properties().transform.motion();
        PaintOffsets offsets = frame.offsets();
        if (scene == null || scene.root != layer) {
            scene = new DisplayScene(layer, false);
            transform = null;
        }
        transform = transform != null && motion == curves ? transform.at(frame.nowMs(), offsets) : TransformTree.of(scene, curves, offsets, frame.nowMs());
        motion = curves;
        PropertyTrees trees = PropertyTrees.of(from.properties().scroll.offsets(), width, height, transform);
        SceneSource source = new SceneSource(scene, trees, from.keyframes(), from.devicePixelRatio(), from.scene3d());
        PreparedFrame p = raster.prepare(new RenderFrame(frame.panelOverlays(number), offsets, source, frame.exclude(), frame.nowMs()));
        if (!p.needsRepaint()) return;
        long full = raster.fullFrames;
        raster.paint(p);
        if (image.pixels() != raster.pixmap()) image = new PanelImage(raster.pixmap());
        else if (raster.fullFrames != full) image.changed(0, 0, image.pixels().width(), image.pixels().height());
        else if (!raster.damage.isEmpty()) image.changed(raster.damage.x0(), raster.damage.y0(), raster.damage.x1(), raster.damage.y1());
    }

    PanelImage image() { return image; }

    long bytes() { return 4L * image.pixels().width() * image.pixels().height(); }
}
