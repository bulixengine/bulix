package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_assets.SceneAssets;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeHandles;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeHost;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeImpl;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l2_document.dom.document_object.DomWindow;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.FrameRequestCallback;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 1 つの場面の中身のうち、公開の側の物（BX-382）: 物・形・材質の取っ手の表と、受け手と、{@code setAnimationLoop} の頼みと、場面を作った文書。世界の
 * 中身として {@link Scene3DWorld#facade} に置くので、世界が終わると一緒に消える（取っ手は世界の券 {@link Lease} だけを持ち、使うたびに {@link #of} で引く）。
 */
final class SceneParts implements NodeHost, Scene3DWorlds.PanelOwner {
    private final Scene scene;
    final EngineView ui;
    final Scene3DWorld world;
    final SceneAssets assets;
    final NodeHandles handles;
    final SceneEvents events;
    /** 場面を作った文書（板の要素を置く）と、その時計（どの窓が映していても 1 フレームに 1 度だけ進む）。 */
    final Document document;
    private final DomWindow window;
    private FrameRequestCallback loop;
    private int loopRequest;

    SceneParts(Scene scene, EngineView ui, Scene3DWorld world, Document document) {
        this.scene = scene;
        this.ui = ui;
        this.world = world;
        this.document = document;
        this.window = (DomWindow) document.getDefaultView();
        this.assets = new SceneAssets(world);
        this.handles = new NodeHandles(world);
        this.events = new SceneEvents(scene, window, ui.scene3d(), world, handles);
    }

    /** 生きている場面の中身。終わっていれば {@code IllegalStateException}。 */
    static SceneParts of(Lease<Scene3DWorld> world) { return (SceneParts) world.get().facade(); }

    /**
     * 場面を終える: 次のフレームの頼み・窓の要素の受け手・板の要素を文書から外し、世界を閉じる（この中身ごと消える）。どれかを外し損ねても、残りと世界は
     * 必ず片付ける。
     */
    void end() {
        OwnedResources ending = new OwnedResources(); // 足した逆の順に片付ける
        ending.own(() -> ui.scene3d().close(world));
        for (int i = 0; i < world.panels().count(); i++) ending.own(((Element) world.panels().element(i))::remove);
        ending.own(events::end);
        ending.own(() -> animationLoop(null));
        ending.close();
    }

    // ---------------------------------------------------------------- 物の取っ手から頼まれること

    @Override public Scene scene() { return scene; }

    @Override public SceneAssets assets() { return assets; }

    @Override public Object3D at(int id) { return handles.at(id); }

    @Override public void listen(int node, String type, Object3DListener listener) { events.add(node, type, listener); }

    @Override public void unlisten(int node, String type, Object3DListener listener) { events.remove(node, type, listener); }

    @Override public void forget(int id) { events.forget(id); }

    /** この場面の物（別の場面の物なら断る）。 */
    NodeImpl own(Object3D node) {
        if (!(Objects.requireNonNull(node, "node") instanceof NodeImpl n) || n.world != world.ref()) throw new IllegalArgumentException("別の場面の物");
        return n;
    }

    @Override
    public void attach(Object3D child, int parent) {
        int id = own(child).id();
        for (int p = parent; p != Scene3DArena.NULL_NODE; p = world.arena().parentOf(p)) {
            if (p == id) throw new IllegalArgumentException("自分か自分の祖先は子にできない");
        }
        world.arena().setParent(id, parent);
    }

    @Override
    public void detach(Object3D child, int parent) {
        NodeImpl n = own(child);
        if (!n.alive()) return;
        Scene3DArena a = world.arena();
        if (!a.isDetached(n.id()) && a.parentOf(n.id()) == parent) a.detach(n.id());
    }

    @Override
    public List<Object3D> children(int parent) {
        List<Object3D> out = new ArrayList<>();
        for (int c = world.arena().firstChild(parent); c != Scene3DArena.NULL_NODE; c = world.arena().nextSibling(c)) out.add(handles.at(c));
        return List.copyOf(out);
    }

    @Override
    public Object3D find(int root, String name) {
        int at = world.arena().find(root, name);
        return at == Scene3DArena.NULL_NODE ? null : handles.at(at);
    }

    @Override
    public Element panelElement(int number) { return (Element) world.panels().elementOf(number); }

    @Override public void disposePanel(int node) { handles.at(node).dispose(); }

    @Override
    public void dropPanels() {
        for (Object e; (e = world.panels().takeDead()) != null; ) ((Element) e).remove();
    }

    // ---------------------------------------------------------------- 時刻と当たり

    void animationLoop(FrameRequestCallback callback) {
        if (loop != null) window.cancelAnimationFrame(loopRequest);
        loop = callback;
        if (callback != null) loopRequest = window.requestAnimationFrame(this::tick);
    }

    private void tick(double time) {
        if (loop == null || world.isClosed()) return;
        loopRequest = window.requestAnimationFrame(this::tick); // 先に頼む（中で替えた・やめたら取り消せる。例外を投げても続く）
        loop.call(time);
    }

    /** ビューの点 {@code (x, y)} にある、窓 {@code v} でいちばん手前の物（無ければ null）。 */
    Intersection pick(SceneViewport v, double x, double y) {
        Scene3DWorlds.Pick p = ui.scene3d().pick(x, y);
        return p == null || p.viewport() != v ? null : handles.intersection(p.hit());
    }
}
