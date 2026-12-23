package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.element.Scene3DElement;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.scene3d.GltfBinaryLoader;
import io.github.bulixengine.core.scene3d.LinearColor;
import io.github.bulixengine.core.scene3d.NodePart;
import io.github.bulixengine.core.scene3d.NodePart.LightKind;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.ToneMap3D;
import io.github.bulixengine.extension.scene3d.AmbientLight;
import io.github.bulixengine.core.scene3d.Skeleton3D;
import io.github.bulixengine.core.scene3d.SkinPart;
import io.github.bulixengine.extension.scene3d.AnimationClip;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.KeyframeTrack;
import io.github.bulixengine.extension.scene3d.Skeleton;
import io.github.bulixengine.extension.scene3d.SkinnedMesh;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Camera;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.OrthographicCamera;
import io.github.bulixengine.extension.scene3d.Panel3D;
import io.github.bulixengine.extension.scene3d.PerspectiveCamera;
import io.github.bulixengine.extension.scene3d.PointLight;
import io.github.bulixengine.extension.scene3d.Raycaster;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SpotLight;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.extension.scene3d.ToneMapping;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.FrameRequestCallback;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link Scene} の実装: {@code <scene-3d>} 1 つの世界（{@link Scene3DWorld}）を公開 API の型で見せる。物の木は世界の中だけにあり、ここは番号ごとの
 * 取っ手の表（{@link NodeHandles}）と、受け手（{@link SceneEvents}）だけを持つ。
 */
public final class SceneImpl implements Scene, NodeHost {
    private final EngineView ui;
    private final HtmlNode element;
    private final Scene3DWorld world;
    private final SceneAssets assets;
    private final NodeHandles handles = new NodeHandles(this);
    private final SceneEvents events;
    private final Listeners listeners = new Listeners();
    /** この場面の時計（場面を作った文書の窓。要素が文書から外れても、場面が終わるまで同じ時計で止まる）。 */
    private final Window window;
    private FrameRequestCallback loop;
    private int loopRequest;

    private SceneImpl(EngineView ui, HtmlNode element, Scene3DWorld world) {
        this.ui = ui;
        this.element = element;
        this.world = world;
        this.window = ((Element) element).getOwnerDocument().getDefaultView();
        this.assets = new SceneAssets(world);
        this.events = new SceneEvents(this, ui.scene3d(), world, handles, listeners);
    }

    /** 要素 {@code element}（{@code <scene-3d>}）の場面。同じ世界にはいつも同じ実体を返す。 */
    public static Scene of(EngineView ui, HtmlNode element) {
        Scene3DWorld world = ui.scene3d().getOrCreate(element.nodeId());
        if (world.facade() == null) world.facade(new SceneImpl(ui, element, world));
        return (Scene) world.facade();
    }

    private Scene3DArena open() {
        if (world.isClosed()) throw new IllegalStateException("場面は終わった（要素が文書から外れた）");
        return world.arena();
    }

    // ---------------------------------------------------------------- 物の取っ手から頼まれること

    @Override public Scene scene() { return this; }

    @Override public Scene3DWorld world() { return world; }

    @Override public SceneAssets assets() { return assets; }

    @Override public Object3D at(int id) { return handles.at(id); }

    @Override public void listen(Listeners to, String type, Object3DListener listener) { events.add(to, type, listener); }

    @Override public void unlisten(Listeners from, String type, Object3DListener listener) { events.remove(from, type, listener); }

    @Override public void forget(int id) { events.forget(id); }

    private NodeImpl own(Object3D node) {
        if (!(Objects.requireNonNull(node, "node") instanceof NodeImpl n) || n.host != this) throw new IllegalArgumentException("別の場面の物");
        return n;
    }

    @Override
    public void attach(Object3D child, int parent) {
        int id = own(child).owned("親子");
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
        if (!a.isDetached(n.id()) && a.parentOf(n.id()) == parent) a.detach(n.owned("親子"));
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

    // ---------------------------------------------------------------- 場面

    @Override public Element getElement() { return (Element) element; }

    @Override public boolean isDisposed() { return world.isClosed(); }

    @Override
    public void add(Object3D child) {
        open();
        attach(child, Scene3DArena.NULL_NODE);
    }

    @Override
    public void remove(Object3D child) {
        open();
        detach(child, Scene3DArena.NULL_NODE);
    }

    @Override
    public List<Object3D> getChildren() {
        open();
        return children(Scene3DArena.NULL_NODE);
    }

    @Override
    public Object3D getObjectByName(String name) {
        open();
        return find(Scene3DArena.NULL_NODE, Objects.requireNonNull(name, "name"));
    }

    @Override
    public void addEventListener(String type, Object3DListener listener) {
        open();
        if (SceneEvents.hover(type)) throw new IllegalArgumentException("場面には届かない種類（要素の受け手を使う）: " + type);
        events.add(listeners, type, listener);
    }

    @Override public void removeEventListener(String type, Object3DListener listener) { events.remove(listeners, type, listener); }

    /** 板の要素（この場面の中の {@code <ui-panel-3d>} で、節の番号が {@code number}）。 */
    @Override
    public Element panelElement(int number) {
        HtmlNode found = panelIn(element, number);
        if (found == null) throw new IllegalStateException("板の要素は文書から外れた");
        return (Element) found;
    }

    private static HtmlNode panelIn(HtmlNode parent, int number) {
        for (HtmlNode c : parent.children()) {
            if (c.is(ElementRole.SCENE_PANEL)) {
                if (c.nodeId() == number) return c;
                continue;
            }
            HtmlNode in = panelIn(c, number);
            if (in != null) return in;
        }
        return null;
    }

    // ---------------------------------------------------------------- 物を作る

    @Override public Group createGroup() { return handles.at(open().allocateDetachedNode()); }

    @Override
    public Mesh createMesh(BufferGeometry geometry, Material material) {
        Scene3DArena a = open();
        int mesh = assets.meshId(geometry), paint = assets.materialId(material); // 断るなら、ノードを作る前に
        int id = a.allocateDetachedNode();
        a.setMesh(id, mesh);
        a.setMaterial(id, paint);
        return (Mesh) handles.at(id);
    }

    @Override
    public Skeleton createSkeleton(List<? extends Object3D> bones) {
        open();
        int[] joints = bones.stream().mapToInt(b -> own(b).id()).toArray();
        return new SkinnedMeshImpl.Bones(this, Skeleton3D.bind(world, joints));
    }

    @Override
    public SkinnedMesh createSkinnedMesh(BufferGeometry geometry, Material material, Skeleton skeleton) {
        Scene3DArena a = open();
        if (!(skeleton instanceof SkinnedMeshImpl.Bones b) || b.host() != this) throw new IllegalArgumentException("別の場面の骨組み");
        int mesh = assets.meshId(geometry), paint = assets.materialId(material);
        SkinnedMeshImpl.check(world, mesh, b.data());
        int id = a.allocateDetachedNode();
        a.setMesh(id, mesh);
        a.setMaterial(id, paint);
        world.setPart(id, new SkinPart(b.data()));
        return (SkinnedMesh) handles.at(id);
    }

    @Override
    public AnimationClip createAnimationClip(String name, double duration, List<KeyframeTrack> tracks) { return ClipImpl.of(name, duration, tracks); }

    @Override
    public AnimationMixer createAnimationMixer(Object3D root) {
        open();
        return new MixerImpl(own(root));
    }

    @Override
    public Panel3D createPanel() {
        open();
        Element e = getElement().getOwnerDocument().createElement(Scene3DElement.PANEL_NAME);
        getElement().appendChild(e); // 番号は文書に入ったときに決まる
        int id = world.arena().allocateDetachedNode();
        world.panels().add(id, ((HtmlNode) e).nodeId());
        return (Panel3D) handles.at(id);
    }

    private NodeImpl part(NodePart part) {
        int id = open().allocateDetachedNode();
        world.setPart(id, part);
        return handles.at(id);
    }

    @Override
    public PerspectiveCamera createPerspectiveCamera(double fov, double near, double far) {
        CameraImpl.checkClipping(false, near, far);
        return (PerspectiveCamera) part(new NodePart.Camera(false, CameraImpl.fov(fov), 0f, (float) near, (float) far, 0f, 0f, 0f));
    }

    @Override
    public OrthographicCamera createOrthographicCamera(double height, double near, double far) {
        CameraImpl.checkClipping(true, near, far);
        return (OrthographicCamera) part(new NodePart.Camera(true, 0f, CameraImpl.height(height), (float) near, (float) far, 0f, 0f, 0f));
    }

    @Override
    public AmbientLight createAmbientLight(int rgb, double intensity) {
        return (AmbientLight) part(LightImpl.part(LightKind.AMBIENT, rgb, intensity, 0, 0, 0));
    }

    @Override
    public DirectionalLight createDirectionalLight(int rgb, double intensity) {
        DirectionalLight l = (DirectionalLight) part(LightImpl.part(LightKind.DIRECTIONAL, rgb, intensity, 0, 0, 0));
        l.setDirection(0, -1, 0);
        return l;
    }

    @Override
    public PointLight createPointLight(int rgb, double intensity, double range) {
        return (PointLight) part(LightImpl.part(LightKind.POINT, rgb, intensity, range, 0, 0));
    }

    @Override
    public SpotLight createSpotLight(int rgb, double intensity, double range, double angle) {
        double outer = LightImpl.angle(angle);
        SpotLight l = (SpotLight) part(LightImpl.part(LightKind.SPOT, rgb, intensity, range, outer, outer));
        l.setDirection(0, -1, 0);
        return l;
    }

    // ---------------------------------------------------------------- 形と材質

    @Override
    public BufferGeometry createBufferGeometry() {
        open();
        return new GeometryImpl(world);
    }

    private static float size(double v, String what) {
        if (!(v > 0)) throw new IllegalArgumentException(what + ": " + v);
        return NodeImpl.f(v, what);
    }

    @Override
    public BufferGeometry createBoxGeometry(double width, double height, double depth) {
        open();
        return assets.shape(world.geometry().createBox(size(width, "width"), size(height, "height"), size(depth, "depth")));
    }

    @Override
    public BufferGeometry createSphereGeometry(double radius, int widthSegments, int heightSegments) {
        open();
        if (widthSegments < 6 || heightSegments < 4) throw new IllegalArgumentException("segments: " + widthSegments + ", " + heightSegments);
        return assets.shape(world.geometry().createSphere(size(radius, "radius"), heightSegments, widthSegments));
    }

    @Override
    public BufferGeometry createPlaneGeometry(double width, double depth) {
        open();
        return assets.shape(world.geometry().createPlane(size(width, "width"), size(depth, "depth")));
    }

    @Override
    public Material createMaterial() {
        open();
        return assets.material(world.materials().registerColor(0xFFFFFFFF).materialId());
    }

    @Override public Texture createTexture(int width, int height, int[] argb) { return assets.texture(width, height, argb); }

    @Override public Texture createTexture(byte[] encoded) { return assets.texture(encoded); }

    @Override
    public Group loadGltf(byte[] data) {
        int id = open().allocateDetachedNode();
        try {
            GltfBinaryLoader.load(data, world, id);
        } catch (IllegalArgumentException e) {
            world.arena().freeNode(id);
            throw e;
        }
        return handles.at(id);
    }

    // ---------------------------------------------------------------- 写し方

    @Override
    public Camera getCamera() {
        open();
        int id = world.cameraInUse();
        return id == Scene3DArena.NULL_NODE ? null : (Camera) handles.at(id);
    }

    @Override
    public void setCamera(Camera camera) {
        open();
        world.useCamera(camera == null ? Scene3DArena.NULL_NODE : own(camera).id());
    }

    @Override
    public void setBackground(int argb) {
        open();
        world.clearColorArgb(argb);
    }

    @Override
    public void setBloom(double threshold, double intensity, double radius) {
        open();
        world.bloom(true, NodeImpl.f(threshold, "threshold"), NodeImpl.f(intensity, "intensity"), NodeImpl.f(radius, "radius"));
    }

    @Override
    public void clearBloom() {
        open();
        if (world.look().bloom()) world.bloom(false);
    }

    @Override
    public void setFog(int rgb, double near, double far) {
        open();
        if (!(near >= 0 && far > near)) throw new IllegalArgumentException("fog: " + near + ", " + far);
        world.fog(rgb, NodeImpl.f(near, "near"), NodeImpl.f(far, "far"));
    }

    @Override
    public void clearFog() {
        open();
        world.clearFog();
    }

    @Override
    public void setToneMapping(ToneMapping toneMapping) {
        open();
        world.toneMap(switch (toneMapping) {
            case NONE -> ToneMap3D.NONE;
            case ACES -> ToneMap3D.ACES;
        }, world.look().exposure());
    }

    @Override
    public void setToneMappingExposure(double exposure) {
        open();
        world.toneMap(world.look().toneMap(), LightImpl.atLeastZero(exposure, "exposure"));
    }

    @Override
    public void setBlockLight(int rgb, double intensity) {
        open();
        float k = LightImpl.atLeastZero(intensity, "intensity");
        world.blockLight(LinearColor.channel(rgb, 16) * k, LinearColor.channel(rgb, 8) * k, LinearColor.channel(rgb, 0) * k);
    }

    @Override
    public void setOrbitControls(boolean enabled) {
        open();
        world.orbitControls(enabled);
    }

    // ---------------------------------------------------------------- 時刻と当たり

    @Override
    public void setAnimationLoop(FrameRequestCallback callback) {
        open();
        if (loop != null) window.cancelAnimationFrame(loopRequest);
        loop = callback;
        if (callback != null) loopRequest = window.requestAnimationFrame(this::tick);
    }

    private void tick(double time) {
        if (loop == null || world.isClosed()) return;
        loopRequest = window.requestAnimationFrame(this::tick); // 先に頼む（中で替えた・やめたら取り消せる。例外を投げても続く）
        loop.call(time);
    }

    @Override
    public Intersection pick(double x, double y) {
        open();
        Raycaster3D.Hit h = events.hit(x, y);
        return h == null ? null : handles.intersection(h);
    }

    @Override
    public Raycaster createRaycaster() {
        open();
        return new RaycasterImpl(this, handles, ui, element.nodeId());
    }
}
