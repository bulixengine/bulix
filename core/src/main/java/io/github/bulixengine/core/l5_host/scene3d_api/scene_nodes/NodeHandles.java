package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ClipsPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.PanelPart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.SkinPart;
import io.github.bulixengine.extension.scene3d.Intersection;
import java.util.Arrays;

/** 1 つの場面の、ノードの番号ごとの取っ手の表（同じノードにはいつも同じ実体。番号が使い回されて世代が違えば作り直す）。 */
public final class NodeHandles {
    private final Scene3DWorld world;
    private NodeImpl[] handles = new NodeImpl[16];

    public NodeHandles(Scene3DWorld world) {
        this.world = world;
    }

    /** 生きているノード {@code id} の取っ手。 */
    public NodeImpl at(int id) {
        NodeImpl h = known(id);
        if (h != null) return h;
        Lease<Scene3DWorld> ref = world.ref();
        boolean mesh = world.arena().meshId(id) >= 0;
        NodeImpl made = switch (world.arena().part(id)) {
            case NodePart.Camera c -> c.orthographic() ? new CameraImpl.Orthographic(ref, id) : new CameraImpl.Perspective(ref, id);
            case NodePart.Light l -> LightImpl.of(ref, id, l.kind());
            case PanelPart p -> new PanelImpl(ref, id);
            case SkinPart s when mesh -> new SkinnedMeshImpl(ref, id);
            case SkinPart s -> new NodeImpl(ref, id);
            case ClipsPart c -> mesh ? new MeshImpl(ref, id) : new NodeImpl(ref, id);
            case null -> mesh ? new MeshImpl(ref, id) : new NodeImpl(ref, id);
        };
        if (id >= handles.length) handles = Arrays.copyOf(handles, Math.max(id + 1, handles.length * 2));
        handles[id] = made;
        return made;
    }

    /** ノード {@code id} の、もう作った取っ手（無ければ null）。 */
    public NodeImpl known(int id) {
        NodeImpl h = id < handles.length ? handles[id] : null;
        return h != null && h.alive() ? h : null;
    }

    public Intersection intersection(Raycaster3D.Hit h) {
        return new Intersection(at(h.node), h.t, h.x, h.y, h.z, h.triangle, h.u, h.v);
    }
}
