package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.CameraImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.LightImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeImpl;
import io.github.bulixengine.core.l5_host.live_view.ViewportSpace;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Scene3DUploadPlan;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.extension.scene3d.Vector3;
import io.github.bulixengine.extension.scene3d.ViewportStats;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ToneMap3D;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.extension.scene3d.Camera;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.ToneMapping;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.web.Element;

/** {@link Viewport3D} の実装: 値はどれも窓の状態 {@link ViewportState} に置き、ここには写しを持たない。 */
final class ViewportImpl implements Viewport3D {
    private final EngineView ui;
    private final SceneViewport viewport;

    private ViewportImpl(EngineView ui, SceneViewport viewport) {
        this.ui = ui;
        this.viewport = viewport;
    }

    /** 窓 {@code v} の取っ手（いつも同じ実体）。 */
    static ViewportImpl of(EngineView ui, SceneViewport v) {
        if (v.facade() == null) v.facade(new ViewportImpl(ui, v));
        return (ViewportImpl) v.facade();
    }

    private ViewportState state() { return viewport.state(); }

    @Override public Element getElement() { return (Element) viewport.element(); }

    /** 映している場面の中身（無ければ null）。 */
    private SceneParts shown() {
        Scene3DWorld w = state().world();
        return w == null ? null : (SceneParts) w.facade();
    }

    @Override
    public Scene getScene() {
        SceneParts s = shown();
        return s == null ? null : s.scene();
    }

    @Override
    public void setScene(Scene scene) {
        SceneParts was = shown(), next = null;
        if (scene != null) {
            if (!(scene instanceof SceneImpl s)) throw new IllegalArgumentException("別のビューの場面");
            next = s.parts();
            if (next.ui != ui) throw new IllegalArgumentException("別のビューの場面");
        }
        if (was == next) return;
        if (was != null) was.events.left(viewport);
        ui.scene3d().show(viewport, next == null ? null : next.world);
        if (next != null) next.events.joined(viewport);
    }

    @Override
    public Camera getCamera() {
        int id = state().cameraInUse();
        return id == Scene3DArena.NULL_NODE ? null : (Camera) shown().at(id);
    }

    @Override
    public void setCamera(Camera camera) {
        if (camera == null) {
            state().useCamera(Scene3DArena.NULL_NODE);
            return;
        }
        SceneParts s = shown();
        if (s == null || !(camera instanceof CameraImpl c) || c.world != s.world.ref()) throw new IllegalArgumentException("映している場面のカメラでない");
        state().useCamera(c.id());
    }

    @Override
    public void setSampleCount(int samples) {
        if (samples < 1) throw new IllegalArgumentException("samples: " + samples);
        state().msaaSamples(samples);
    }

    @Override
    public void setBloom(double threshold, double intensity, double radius) {
        state().bloom(true, NodeImpl.f(threshold, "threshold"), NodeImpl.f(intensity, "intensity"), NodeImpl.f(radius, "radius"));
    }

    @Override
    public void clearBloom() {
        if (state().look().bloom()) state().bloom(false);
    }

    @Override
    public void setToneMapping(ToneMapping toneMapping) {
        state().toneMap(switch (toneMapping) {
            case NONE -> ToneMap3D.NONE;
            case ACES -> ToneMap3D.ACES;
        }, state().look().exposure());
    }

    @Override
    public void setToneMappingExposure(double exposure) {
        state().toneMap(state().look().toneMap(), LightImpl.atLeastZero(exposure, "exposure"));
    }

    @Override public void setOrbitControls(boolean enabled) { state().orbitControls(enabled); }

    @Override
    public Intersection pick(double x, double y) {
        SceneParts s = shown();
        return s == null ? null : s.pick(viewport, x, y);
    }

    // ---------------------------------------------------------------- 座標

    /** 今のカメラ（縦横比は、要素の今の大きさのもの）。 */
    private CameraSpec camera() {
        ViewportSnapshot shown = state().snapshot();
        int[] size = ViewportSpace.size(ui, viewport);
        if (shown == null) throw new IllegalStateException("場面を映していない窓");
        if (size == null) throw new IllegalStateException("窓の要素がまだ配置されていない");
        return shown.cameraInto(new CameraSpec(), size[0], size[1]);
    }

    @Override
    public Vector3 project(Vector3 point) {
        double[] p = {point.x(), point.y(), point.z()};
        camera().project(p);
        return point.set(p[0], p[1], p[2]);
    }

    @Override
    public Vector3 unproject(Vector3 point) {
        double[] p = {point.x(), point.y(), point.z()};
        camera().unproject(p);
        return point.set(p[0], p[1], p[2]);
    }

    private static double[] placed(double[] at) {
        if (at == null) throw new IllegalStateException("窓の要素がまだ配置されていない");
        return at;
    }

    @Override
    public Vector3 worldToDocument(Vector3 point) {
        Vector3 p = project(point.copy()); // 断るときは、渡された点を変えない
        double[] at = placed(ViewportSpace.toDocument(ui, viewport, p.x(), p.y()));
        return point.set(at[0], at[1], p.z());
    }

    @Override
    public Vector3 documentToWorld(Vector3 point) {
        double[] at = placed(ViewportSpace.toNormalized(ui, viewport, point.x(), point.y()));
        Vector3 w = unproject(new Vector3(at[0], at[1], point.z()));
        return point.set(w.x(), w.y(), w.z());
    }

    @Override
    public ViewportStats getStats() {
        ViewportSnapshot shown = state().snapshot();
        int[] size = ViewportSpace.size(ui, viewport);
        if (shown == null || size == null) return new ViewportStats(0, 0, 0, 0);
        Scene3DSnapshot world = shown.world();
        Scene3DUploadPlan plan = new Scene3DUploadPlan();
        new InstancedBatcher().preparePlan(world, shown.cameraInto(new CameraSpec(), size[0], size[1]), plan);
        long triangles = 0;
        for (int i = 0; i < plan.instanceCount(); i++) triangles += world.triangles(plan.instance(i));
        return new ViewportStats(plan.instanceCount(), plan.culledCount(), plan.batchCount(), triangles);
    }
}
