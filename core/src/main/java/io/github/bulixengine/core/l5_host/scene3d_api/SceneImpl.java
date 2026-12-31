package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_assets.ClipImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_assets.GeometryImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.CameraImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.LightImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.MixerImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeImpl;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.SkinnedMeshImpl;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.Fog3D;
import io.github.bulixengine.core.l1_base.scene3d.gltf_loading.GltfBinaryLoader;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart.LightKind;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Skeleton3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.SkinPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.WorkingColor;
import io.github.bulixengine.extension.scene3d.FogShape;
import io.github.bulixengine.extension.scene3d.AmbientLight;
import io.github.bulixengine.extension.scene3d.AnimationClip;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.ColorSpace;
import io.github.bulixengine.extension.scene3d.DirectionalLight;
import io.github.bulixengine.extension.scene3d.Group;
import io.github.bulixengine.extension.scene3d.KeyframeTrack;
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
import io.github.bulixengine.extension.scene3d.SceneStats;
import io.github.bulixengine.extension.scene3d.Skeleton;
import io.github.bulixengine.extension.scene3d.SkinnedMesh;
import io.github.bulixengine.extension.scene3d.SpotLight;
import io.github.bulixengine.extension.scene3d.Texture;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.FrameRequestCallback;
import java.util.List;
import java.util.Objects;

/**
 * {@link Scene} の実装: 1 つの世界（{@code Scene3DWorld}）を公開 API の型で見せる取っ手。どの窓（{@link ViewportImpl}）が映しているかは知らない。物の木も
 * 受け手も世界の中身（{@link SceneParts}）にあり、ここには世界への道だけを持つ（終わった場面の取っ手から中身へは届かない）。
 */
final class SceneImpl implements Scene {
    private final Lease<Scene3DWorld> world;

    /** 文書 {@code document} の新しい場面。 */
    SceneImpl(EngineView ui, Document document) {
        Scene3DWorld w = ui.scene3d().createWorld();
        this.world = w.ref();
        w.facade(new SceneParts(this, ui, w, document));
    }

    /** 場面の中身（終わっていれば {@code IllegalStateException}）。 */
    SceneParts parts() { return SceneParts.of(world); }

    /** 新しいノード（まだ場面に付いていない）。 */
    private static int node(SceneParts p) { return p.world.arena().allocateDetachedNode(); }

    // ---------------------------------------------------------------- 場面

    @Override public boolean isDisposed() { return world.isClosed(); }

    @Override
    public void dispose() {
        if (!world.isClosed()) parts().end();
    }

    @Override public void add(Object3D child) { parts().attach(child, Scene3DArena.NULL_NODE); }

    @Override public void remove(Object3D child) { parts().detach(child, Scene3DArena.NULL_NODE); }

    @Override public List<Object3D> getChildren() { return parts().children(Scene3DArena.NULL_NODE); }

    @Override
    public Object3D getObjectByName(String name) { return parts().find(Scene3DArena.NULL_NODE, Objects.requireNonNull(name, "name")); }

    @Override
    public void addEventListener(String type, Object3DListener listener) {
        SceneParts p = parts();
        if (SceneEvents.hover(type)) throw new IllegalArgumentException("場面には届かない種類（要素の受け手を使う）: " + type);
        p.events.add(Scene3DArena.NULL_NODE, type, listener);
    }

    @Override
    public void removeEventListener(String type, Object3DListener listener) {
        if (!world.isClosed()) parts().events.remove(Scene3DArena.NULL_NODE, type, listener);
    }

    // ---------------------------------------------------------------- 物を作る

    @Override
    public Group createGroup() {
        SceneParts p = parts();
        return p.handles.at(node(p));
    }

    @Override
    public Mesh createMesh(BufferGeometry geometry, Material material) {
        SceneParts p = parts();
        int mesh = p.assets.meshId(geometry), paint = p.assets.materialId(material); // 断るなら、ノードを作る前に
        return (Mesh) p.handles.at(meshNode(p, mesh, paint));
    }

    private static int meshNode(SceneParts p, int mesh, int material) {
        int id = node(p);
        p.world.arena().setMesh(id, mesh);
        p.world.arena().setMaterial(id, material);
        return id;
    }

    @Override
    public Skeleton createSkeleton(List<? extends Object3D> bones) {
        SceneParts p = parts();
        int[] joints = bones.stream().mapToInt(b -> p.own(b).id()).toArray();
        return new SkinnedMeshImpl.Bones(p.world, Skeleton3D.bind(p.world, joints));
    }

    @Override
    public SkinnedMesh createSkinnedMesh(BufferGeometry geometry, Material material, Skeleton skeleton) {
        SceneParts p = parts();
        if (!(skeleton instanceof SkinnedMeshImpl.Bones b) || b.world != world) throw new IllegalArgumentException("別の場面の骨組み");
        int mesh = p.assets.meshId(geometry), paint = p.assets.materialId(material);
        SkinnedMeshImpl.check(p.world, mesh, b.data());
        int id = meshNode(p, mesh, paint);
        p.world.setPart(id, new SkinPart(b.data()));
        return (SkinnedMesh) p.handles.at(id);
    }

    @Override
    public AnimationClip createAnimationClip(String name, double duration, List<KeyframeTrack> tracks) { return ClipImpl.of(name, duration, tracks); }

    @Override public AnimationMixer createAnimationMixer(Object3D root) { return new MixerImpl(parts().own(root)); }

    @Override
    public Panel3D createPanel() {
        SceneParts p = parts();
        if (p.document.getDocumentElement() == null) throw new IllegalStateException("文書に根の要素が無い");
        Element e = p.document.createElement(Scene3DElement.PANEL_NAME);
        p.document.getDocumentElement().appendChild(e); // 番号は文書に入ったときに決まる
        int id = Scene3DArena.NULL_NODE;
        try {
            HtmlNode content = (HtmlNode) e;
            content.attachment(world); // 板の要素がある間、場面を手放さない
            id = node(p);
            p.world.panels().add(id, content.nodeId(), content);
            return (Panel3D) p.handles.at(id);
        } catch (RuntimeException | Error x) { // 板にならなかった要素とノードを残さない
            if (id != Scene3DArena.NULL_NODE) p.world.arena().freeNode(id);
            e.remove();
            throw x;
        }
    }

    private NodeImpl part(NodePart part) {
        SceneParts p = parts();
        int id = node(p);
        p.world.setPart(id, part);
        return p.handles.at(id);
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
        return new GeometryImpl(world);
    }

    private static float size(double v, String what) {
        if (!(v > 0)) throw new IllegalArgumentException(what + ": " + v);
        return NodeImpl.f(v, what);
    }

    @Override
    public BufferGeometry createBoxGeometry(double width, double height, double depth) {
        SceneParts p = parts();
        return p.assets.shape(p.world.geometry().createBox(size(width, "width"), size(height, "height"), size(depth, "depth")));
    }

    @Override
    public BufferGeometry createSphereGeometry(double radius, int widthSegments, int heightSegments) {
        SceneParts p = parts();
        if (widthSegments < 6 || heightSegments < 4) throw new IllegalArgumentException("segments: " + widthSegments + ", " + heightSegments);
        return p.assets.shape(p.world.geometry().createSphere(size(radius, "radius"), heightSegments, widthSegments));
    }

    @Override
    public BufferGeometry createPlaneGeometry(double width, double depth) {
        SceneParts p = parts();
        return p.assets.shape(p.world.geometry().createPlane(size(width, "width"), size(depth, "depth")));
    }

    @Override
    public Material createMaterial() {
        SceneParts p = parts();
        return p.assets.material(p.world.materials().registerColor(0xFFFFFFFF).materialId());
    }

    @Override public Texture createTexture(int width, int height, int[] argb) { return parts().assets.texture(width, height, argb); }

    @Override public Texture createTexture(byte[] encoded) { return parts().assets.texture(encoded); }

    @Override
    public Group loadGltf(byte[] data) {
        SceneParts p = parts();
        int id = node(p);
        try {
            GltfBinaryLoader.load(data, p.world, id);
        } catch (RuntimeException | Error e) {
            p.world.arena().freeNode(id);
            throw e;
        }
        return p.handles.at(id);
    }

    // ---------------------------------------------------------------- 写し方

    @Override public void setBackground(int argb) { world.get().clearColorArgb(argb); }

    @Override public void setFog(int rgb, double near, double far) { setFog(rgb, near, far, FogShape.SPHERE); }

    @Override
    public void setFog(int rgb, double near, double far, FogShape shape) {
        Scene3DWorld w = world.get();
        if (!(near >= 0 && far > near)) throw new IllegalArgumentException("fog: " + near + ", " + far);
        w.fog(rgb, NodeImpl.f(near, "near"), NodeImpl.f(far, "far"), Fog3D.valueOf(shape.name()));
    }

    @Override public void clearFog() { world.get().clearFog(); }

    @Override
    public void setBlockLight(int rgb, double intensity) {
        Scene3DWorld w = world.get();
        w.blockLight(rgb, LightImpl.atLeastZero(intensity, "intensity"));
    }

    @Override
    public void setWorkingColorSpace(ColorSpace space) {
        world.get().working(switch (space) {
            case LINEAR_SRGB -> WorkingColor.LINEAR;
            case SRGB -> WorkingColor.DISPLAY;
        });
    }

    // ---------------------------------------------------------------- 時刻と当たり

    @Override public void setAnimationLoop(FrameRequestCallback callback) { parts().animationLoop(callback); }

    @Override public Raycaster createRaycaster() { return new RaycasterImpl(world); }

    @Override
    public SceneStats getStats() {
        Scene3DWorld w = world.get();
        Scene3DSnapshot now = w.snapshot();
        long triangles = 0;
        for (int i = now.next(0); i >= 0; i = now.next(i + 1)) triangles += now.triangles(i);
        return new SceneStats(w.arena().aliveCount(), now.count(), triangles, w.geometry().reservedBytes(), w.caster().rebuilds(), w.caster().refits());
    }
}
