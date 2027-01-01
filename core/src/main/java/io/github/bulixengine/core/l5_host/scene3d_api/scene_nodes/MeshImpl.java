package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.api.scene3d.Mesh;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;

/** {@link Mesh} の実装（形と材質はノードの番号の欄だけが持つ）。 */
class MeshImpl extends NodeImpl implements Mesh {
    MeshImpl(Lease<Scene3DWorld> world, int id) {
        super(world, id);
    }

    @Override
    public BufferGeometry getGeometry() {
        int mesh = arena().meshId(id());
        return mesh < 0 ? null : host().assets().geometry(mesh);
    }

    @Override
    public void setGeometry(BufferGeometry geometry) {
        arena().setMesh(id(), host().assets().meshId(geometry));
    }

    @Override
    public Material getMaterial() {
        int material = arena().materialId(id());
        return material == 0 ? null : host().assets().material(material); // 0 は既定の白（捨てた材質の代わり）
    }

    @Override
    public void setMaterial(Material material) {
        arena().setMaterial(id(), host().assets().materialId(material));
    }

    @Override public boolean isCastShadow() { return arena().castsShadow(id()); }

    @Override public void setCastShadow(boolean cast) { arena().setShadow(id(), cast, arena().receivesShadow(id())); }

    @Override public boolean isReceiveShadow() { return arena().receivesShadow(id()); }

    @Override public void setReceiveShadow(boolean receive) { arena().setShadow(id(), arena().castsShadow(id()), receive); }
}
