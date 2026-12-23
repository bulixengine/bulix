package io.github.bulixengine.core.paint.software;

import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.port.PanelImage;
import io.github.bulixengine.core.paint.port.PanelPixels;
import io.github.bulixengine.core.paint.resource.PaintResources;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.scene3d.CameraSpec;
import io.github.bulixengine.core.scene3d.PanelPart;
import io.github.bulixengine.core.scene3d.PanelProjection;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 つの描画器の、描いているフレームの 3D ワールドの写しと、その中の板（{@code <ui-panel-3d>}。P6c）の絵。板の絵は板ごとの入れ子の描画器
 * （{@link PanelSurface}）が、描く世界の絵に出る板だけを、変わった範囲だけ描く。GPU の描画器も板の絵はここで CPU に描かせ、変わった範囲を送る。
 */
final class SceneWorlds implements PanelPixels {
    /** 板の絵の解像度（1 CSS px の画素数）の上限・下限と、1 辺の画素の上限。 */
    static final float MAX_DENSITY = 4f, MIN_DENSITY = 0.25f;
    static final int MAX_SIDE = 4096;

    private final PaintResources resources;
    private final List<PanelSurface> surfaces = new ArrayList<>(0);
    private final CameraSpec camera = new CameraSpec();
    private RenderFrame frame;

    SceneWorlds(PaintResources resources) {
        this.resources = resources;
    }

    /** フレーム {@code frame} を描き始める（文書から消えた板の絵を捨てる）。 */
    void begin(RenderFrame frame) {
        this.frame = frame;
        for (int i = surfaces.size() - 1; i >= 0; i--) if (layerOf(surfaces.get(i).number) == null) surfaces.remove(i);
    }

    private SceneLayer layerOf(int number) {
        return frame.scene() == null ? null : frame.scene().scene().layerByNodeId(number);
    }

    /** 描いているフレームの、番号 {@code worldId} のワールドの写し（無ければ null）。 */
    Scene3DSnapshot world(long worldId) {
        return frame.scene() == null ? null : frame.scene().scene3d().get(worldId);
    }

    /** ワールド {@code world} を {@code w × h} 画素に描く前に、絵に出る板の絵を今のフレームのものにする。描く間、この値から引く。 */
    PanelPixels panels(Scene3DSnapshot world, int w, int h) {
        int n = world.panelCount();
        if (n == 0) return this;
        world.cameraInto(camera, w, h);
        for (int k = 0; k < n; k++) {
            int i = world.panelNode(k);
            if (!camera.intersectsAabb(world.bound(i, 0), world.bound(i, 1), world.bound(i, 2), world.bound(i, 3), world.bound(i, 4), world.bound(i, 5))) {
                continue;
            }
            PanelPart panel = world.panel(i);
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

    private PanelSurface surface(PanelPart panel, float density) {
        for (int i = 0; i < surfaces.size(); i++) {
            PanelSurface s = surfaces.get(i);
            if (s.number != panel.number()) continue;
            if (s.fits(panel, density)) return s;
            surfaces.set(i, s = new PanelSurface(panel, density, resources, s.raster));
            return s;
        }
        PanelSurface s = new PanelSurface(panel, density, resources, surfaces.isEmpty() ? null : surfaces.get(0).raster); // 字形は板どうしで分け合う
        surfaces.add(s);
        return s;
    }

    @Override
    public PanelImage image(PanelPart panel) {
        for (PanelSurface s : surfaces) if (s.number == panel.number()) return s.image();
        return PanelImage.EMPTY;
    }

    /** 比べる相手を捨てる（資源が変わった。次は板の全面を描く）。 */
    void invalidate() {
        for (PanelSurface s : surfaces) s.raster.invalidate();
    }

    /** 板の絵のバイト。 */
    long heldBytes() {
        long sum = 0;
        for (PanelSurface s : surfaces) sum += s.bytes();
        return sum;
    }
}
