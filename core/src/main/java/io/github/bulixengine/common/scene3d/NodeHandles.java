package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.ClipsPart;
import io.github.bulixengine.core.scene3d.NodePart;
import io.github.bulixengine.core.scene3d.PanelPart;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.scene3d.SkinPart;
import io.github.bulixengine.extension.scene3d.Intersection;
import java.util.Arrays;

/** 1 つの場面の、ノードの番号ごとの取っ手の表（同じノードにはいつも同じ実体。番号が使い回されて世代が違えば作り直す）。 */
final class NodeHandles {
    private final NodeHost host;
    private NodeImpl[] handles = new NodeImpl[16];

    NodeHandles(NodeHost host) {
        this.host = host;
    }

    /** 生きているノード {@code id} の取っ手。 */
    NodeImpl at(int id) {
        NodeImpl h = known(id);
        boolean mesh = host.world().arena().meshId(id) >= 0;
        if (h != null && (!mesh || h.getClass() != NodeImpl.class)) return h;
        NodeImpl made = switch (host.world().arena().part(id)) {
            case NodePart.Camera c -> c.orthographic() ? new CameraImpl.Orthographic(host, id) : new CameraImpl.Perspective(host, id);
            case NodePart.Light l -> LightImpl.of(host, id, l.kind());
            case PanelPart p -> new PanelImpl(host, id);
            case SkinPart s when mesh -> new SkinnedMeshImpl(host, id);
            case SkinPart s -> new NodeImpl(host, id);
            case ClipsPart c -> mesh ? new MeshImpl(host, id) : new NodeImpl(host, id);
            case null -> mesh ? new MeshImpl(host, id) : new NodeImpl(host, id);
        };
        if (h != null) { // 形の無かった文書の要素が形を持った: 受け手を引き継ぐ（前の取っ手から足しても同じ列へ入る）
            if (h.listeners == null) h.listeners = new Listeners();
            made.listeners = h.listeners;
        }
        if (id >= handles.length) handles = Arrays.copyOf(handles, Math.max(id + 1, handles.length * 2));
        handles[id] = made;
        return made;
    }

    /** ノード {@code id} の、もう作った取っ手（無ければ null）。 */
    NodeImpl known(int id) {
        NodeImpl h = id < handles.length ? handles[id] : null;
        return h != null && h.alive() ? h : null;
    }

    Intersection intersection(Raycaster3D.Hit h) {
        return new Intersection(at(h.node), h.t, h.x, h.y, h.z, h.triangle, h.u, h.v);
    }
}
