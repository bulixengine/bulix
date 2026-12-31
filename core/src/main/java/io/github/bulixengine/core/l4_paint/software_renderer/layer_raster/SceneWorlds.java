package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelImage;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelPixels;
import io.github.bulixengine.core.l4_paint.image_resources.PaintResources;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.PanelFace;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.PanelProjection;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 つの描画器の、描いているフレームの 3D の窓の写しと、その中の板（BX-213J）の絵。板の絵は、映す窓ごとに要る解像度が違うので、窓と板の組ごとの
 * 入れ子の描画器（{@link PanelSurface}）が、絵に出る板だけを、変わった範囲だけ描く。GPU の描画器も板の絵はここで CPU に描かせ、変わった範囲を送る。
 */
public final class SceneWorlds implements PanelPixels {
    /** 板の絵の解像度（1 CSS px の画素数）の上限・下限と、1 辺の画素の上限。 */
    static final float MAX_DENSITY = 4f, MIN_DENSITY = 0.25f;
    static final int MAX_SIDE = 4096;

    private final PaintResources resources;
    private final List<PanelSurface> surfaces = new ArrayList<>(0);
    private final CameraSpec camera = new CameraSpec();
    private RenderFrame frame;
    /** 今描いている窓の番号（{@link #image} が引く）。 */
    private long drawing;

    SceneWorlds(PaintResources resources) {
        this.resources = resources;
    }

    /** フレーム {@code frame} を描き始める（文書から消えた板・窓の絵を捨てる）。 */
    void begin(RenderFrame frame) {
        this.frame = frame;
        for (int i = surfaces.size() - 1; i >= 0; i--) {
            PanelSurface s = surfaces.get(i);
            if (layerOf(s.number) == null || frame.scene3d().get(s.viewport) == null) surfaces.remove(i);
        }
    }

    private SceneLayer layerOf(int number) {
        return frame.scene() == null ? null : frame.scene().scene().layerByNodeId(number);
    }

    /** 描いているフレームの、番号 {@code id} の窓の写し（何も映していなければ null）。 */
    ViewportSnapshot viewport(long id) { return frame.scene3d().get(id); }

    /** 窓 {@code view} を {@code w × h} 画素に描く前に、絵に出る板の絵を今のフレームのものにする。描く間、この値から引く。 */
    PanelPixels panels(ViewportSnapshot view, int w, int h) {
        Scene3DSnapshot world = view.world();
        int n = view.panels() ? world.panelCount() : 0;
        if (n == 0) return NONE;
        drawing = view.id();
        view.cameraInto(camera, w, h);
        for (int k = 0; k < n; k++) {
            int i = world.panelNode(k);
            if (!camera.intersectsAabb(world.bound(i, 0), world.bound(i, 1), world.bound(i, 2), world.bound(i, 3), world.bound(i, 4), world.bound(i, 5))) {
                continue;
            }
            PanelFace panel = world.panel(i);
            SceneLayer layer = layerOf(panel.number());
            if (layer == null) continue;
            float density = density(new PanelProjection(world, i, camera, w, h).density(), panel.width(), panel.height());
            surface(panel, density).draw(frame, layer);
        }
        return this;
    }

    /** 画面で 1 CSS px が {@code wanted} 画素になる {@code w × h} CSS px の板の解像度: それを下回らない 2 の冪（少しの超えは許す）を、上限と下限へ収める。 */
    static float density(double wanted, int w, int h) {
        float d = MIN_DENSITY;
        while (d < MAX_DENSITY && d * 1.1 < wanted) d *= 2f;
        while (Math.max(w, h) * (double) d > MAX_SIDE) d *= 0.5f;
        return d;
    }

    private PanelSurface surface(PanelFace panel, float density) {
        for (int i = 0; i < surfaces.size(); i++) {
            PanelSurface s = surfaces.get(i);
            if (s.number != panel.number() || s.viewport != drawing) continue;
            if (s.fits(panel, density)) return s;
            surfaces.set(i, s = new PanelSurface(drawing, panel, density, resources, s.raster));
            return s;
        }
        PanelSurface s = new PanelSurface(drawing, panel, density, resources, surfaces.isEmpty() ? null : surfaces.get(0).raster); // 字形は板どうしで分け合う
        surfaces.add(s);
        return s;
    }

    @Override
    public PanelImage image(PanelFace panel) {
        for (PanelSurface s : surfaces) if (s.number == panel.number() && s.viewport == drawing) return s.image();
        return PanelImage.EMPTY;
    }

    /** 比べる相手を捨てる（資源が変わった。次は板の全面を描く）。 */
    void invalidate() {
        for (PanelSurface s : surfaces) s.raster.invalidate();
    }

    /** 板の絵のバイト。 */
    public long heldBytes() {
        long sum = 0;
        for (PanelSurface s : surfaces) sum += s.bytes();
        return sum;
    }
}
