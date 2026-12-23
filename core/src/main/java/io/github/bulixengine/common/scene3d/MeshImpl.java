package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Material;
import io.github.bulixengine.extension.scene3d.Mesh;

/** {@link Mesh} の実装（形と材質はノードの番号の欄だけが持つ）。 */
final class MeshImpl extends NodeImpl implements Mesh {
    MeshImpl(NodeHost host, int id) {
        super(host, id);
    }

    @Override public BufferGeometry getGeometry() { return host.assets().geometry(arena().meshId(id())); }

    @Override
    public void setGeometry(BufferGeometry geometry) {
        arena().setMesh(owned("形"), host.assets().meshId(geometry));
    }

    @Override public Material getMaterial() { return host.assets().material(arena().materialId(id())); }

    @Override
    public void setMaterial(Material material) {
        arena().setMaterial(id(), host.assets().materialId(material));
    }
}
