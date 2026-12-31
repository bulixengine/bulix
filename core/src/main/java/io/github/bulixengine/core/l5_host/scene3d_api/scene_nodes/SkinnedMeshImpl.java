package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Skeleton3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.SkinPart;
import io.github.bulixengine.extension.scene3d.BufferGeometry;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Skeleton;
import io.github.bulixengine.extension.scene3d.SkinnedMesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@link SkinnedMesh} の実装（骨組みはノードの {@link SkinPart} が持つ）。 */
public final class SkinnedMeshImpl extends MeshImpl implements SkinnedMesh {
    SkinnedMeshImpl(Lease<Scene3DWorld> world, int id) {
        super(world, id);
    }

    private Skeleton3D skeleton() { return ((SkinPart) arena().part(id())).skeleton(); }

    @Override public Skeleton getSkeleton() { return new Bones(world.get(), skeleton()); }

    @Override
    public void setGeometry(BufferGeometry geometry) {
        check(world.get(), host().assets().meshId(geometry), skeleton());
        super.setGeometry(geometry);
    }

    /** 形に骨の番号と重みがあり、骨組みに足りることを確かめる。 */
    public static void check(Scene3DWorld world, int meshId, Skeleton3D skeleton) {
        MeshHandle mesh = world.geometry().meshOrNull(meshId);
        if (mesh.isEmpty()) return;
        if (mesh.skin() == null) throw new IllegalArgumentException("形に skinIndex と skinWeight が無い");
        if (mesh.skin().joints() > skeleton.count()) {
            throw new IllegalArgumentException("骨が足りない: " + skeleton.count() + " < " + mesh.skin().joints());
        }
    }

    /** {@link Skeleton} の実装: 世界の中の番号だけを持ち、骨の列は場面から借りる（同じ骨組みどうしは等しい）。 */
    public static final class Bones implements Skeleton {
        public final Lease<Scene3DWorld> world;
        private final int number;
        private final Lease<Skeleton3D> data;

        public Bones(Scene3DWorld world, Skeleton3D data) {
            this.world = world.ref();
            this.number = data.number();
            this.data = world.lend(data);
        }

        public Skeleton3D data() { return data.get(); }

        @Override
        public List<Object3D> getBones() {
            Skeleton3D bones = data();
            NodeHost host = (NodeHost) world.get().facade();
            List<Object3D> out = new ArrayList<>(bones.count());
            for (int i = 0; i < bones.count(); i++) {
                int joint = bones.joint(world.get().arena(), i);
                out.add(joint == Scene3DArena.NULL_NODE ? null : host.at(joint));
            }
            return Collections.unmodifiableList(out);
        }

        @Override public boolean equals(Object o) { return o instanceof Bones b && b.world == world && b.number == number; }

        @Override public int hashCode() { return number; }
    }
}
