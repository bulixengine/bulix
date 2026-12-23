package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.view.SceneViewport;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.ToneMap3D;
import io.github.bulixengine.core.scene3d.ViewportState;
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

    private SceneImpl shown() {
        Scene3DWorld w = state().world();
        return w == null ? null : (SceneImpl) w.facade();
    }

    @Override public Scene getScene() { return shown(); }

    @Override
    public void setScene(Scene scene) {
        SceneImpl was = shown(), next = null;
        if (scene != null) {
            if (!(scene instanceof SceneImpl s) || !s.of(ui)) throw new IllegalArgumentException("別のビューの場面");
            if (s.isDisposed()) throw new IllegalStateException("終わった場面");
            next = s;
        }
        if (was == next) return;
        if (was != null) was.events().left(viewport);
        ui.scene3d().show(viewport, next == null ? null : next.world());
        if (next != null) next.events().joined(viewport);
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
        SceneImpl s = shown();
        if (s == null || !(camera instanceof CameraImpl c) || c.host != s) throw new IllegalArgumentException("映している場面のカメラでない");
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
        SceneImpl s = shown();
        return s == null ? null : s.pick(viewport, x, y);
    }
}
