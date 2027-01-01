package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l5_host.scene3d_api.SceneService;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.extension.scene3d.Scene3D;

/** 公開 API を通さずに、3D の世界と窓をじかに組む試験の道具。 */
public final class TestScenes {
    private TestScenes() { }

    /** 世界 {@code world} を映す、文書の外の窓（番号 1）。 */
    public static ViewportState of(Scene3DWorld world) { return new ViewportState(1).show(world); }

    /** 要素 {@code id} の窓。まだ何も映していなければ新しい世界を映す。窓の要素が無ければ null。 */
    public static ViewportState viewport(EngineView ui, String id) {
        SceneViewport v = ui.scene3d().viewport(ui.findNode(id));
        if (v == null) return null;
        if (v.state().world() == null) ui.scene3d().show(v, ui.scene3d().createWorld());
        return v.state();
    }

    public static ViewportState viewport(StandaloneHost host, String id) { return viewport(host.ui(), id); }

    /** 公開の 3D のサービス（標準の拡張を入れた {@code View} と同じ実体。スレッドは確かめない）。 */
    public static Scene3D api(StandaloneHost host) { return new SceneService(host.ui(), what -> { }); }

    /** {@link #viewport} の世界。 */
    public static Scene3DWorld world(StandaloneHost host, String id) { return viewport(host, id).world(); }
}
