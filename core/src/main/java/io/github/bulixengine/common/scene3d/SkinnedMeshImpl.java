package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.core.scene3d.Skeleton3D;
import io.github.bulixengine.core.scene3d.SkinPart;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Skeleton;
import io.github.bulixengine.extension.scene3d.SkinnedMesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@link SkinnedMesh} の実装（骨組みはノードの {@link SkinPart} が持つ）。 */
final class SkinnedMeshImpl extends MeshImpl implements SkinnedMesh {
    SkinnedMeshImpl(NodeHost host, int id) {
        super(host, id);
    }

    private Skeleton3D skeleton() { return ((SkinPart) arena().part(id())).skeleton(); }

    @Override public Skeleton getSkeleton() { return new Bones(host, skeleton()); }

    @Override
    public void setGeometry(BufferGeometry geometry) {
        check(host.world(), host.assets().meshId(geometry), skeleton());
        super.setGeometry(geometry);
    }

    /** 形に骨の番号と重みがあり、骨組みに足りることを確かめる。 */
    static void check(Scene3DWorld world, int meshId, Skeleton3D skeleton) {
        MeshHandle mesh = world.geometry().meshOrNull(meshId);
        if (mesh.isEmpty()) return;
        if (mesh.skin() == null) throw new IllegalArgumentException("形に skinIndex と skinWeight が無い");
        if (mesh.skin().joints() > skeleton.count()) {
            throw new IllegalArgumentException("骨が足りない: " + skeleton.count() + " < " + mesh.skin().joints());
        }
    }

    /** {@link Skeleton} の実装（同じ骨組みどうしは等しい）。 */
    record Bones(NodeHost host, Skeleton3D data) implements Skeleton {
        @Override
        public List<Object3D> getBones() {
            List<Object3D> out = new ArrayList<>(data.count());
            for (int i = 0; i < data.count(); i++) {
                int joint = data.joint(host.world().arena(), i);
                out.add(joint == Scene3DArena.NULL_NODE ? null : host.at(joint));
            }
            return Collections.unmodifiableList(out);
        }
    }
}
