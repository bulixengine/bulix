package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapFloatColumn;
import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapIntColumn;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;

/**
 * 続き番号の {@link Scene3DArena#CHUNK_SLOTS} 個のスロットの、描けるノード（絵に出て、メッシュを持つ）の不変の値。写し {@link Scene3DSnapshot} は
 * この塊の列を持ち、変わらなかった塊は前の写しと同じ実体を指す（写し直す費用と確保は、変わったノードのある塊の数に比例する）。
 */
public final class NodeChunk {
    static final NodeChunk EMPTY = new NodeChunk(0L, 0);

    /** 描けるノードのビット（ビット {@code i} が塊の {@code i} 番目のスロット）。 */
    final long drawable;
    final int[] meshIds, materialIds, entityTags;
    final float[] matrices, bounds;
    /** 影を落とす・受けるノードのビット。 */
    long casts, receives;
    /** 骨で動くノードの骨の姿勢（{@link Skeleton3D#pose}。塊に 1 つも無ければ null）。 */
    float[][] poses;

    private NodeChunk(long drawable, int lanes) {
        this.drawable = drawable;
        this.meshIds = new int[lanes];
        this.materialIds = new int[lanes];
        this.entityTags = new int[lanes];
        this.matrices = new float[lanes * Scene3DSnapshot.MATRIX_FLOATS];
        this.bounds = new float[lanes * Scene3DSnapshot.BOUNDS_FLOATS];
    }

    private static boolean drawable(MeshHandle mesh) { return mesh != null && !mesh.isEmpty(); }

    /** {@code chunk} 番目の塊（変形は解いてあること）。 */
    static NodeChunk of(Scene3DArena arena, GeometryPool geometry, int chunk) {
        OffHeapIntColumn render = arena.renderRef();
        int from = chunk * Scene3DArena.CHUNK_SLOTS, to = Math.min(arena.highWater(), from + Scene3DArena.CHUNK_SLOTS);
        long mask = 0;
        for (int id = from; id < to; id++) {
            int rb = id * Scene3DArena.RENDER_STRIDE;
            if ((render.get(rb + Scene3DArena.RENDER_FLAGS) & Scene3DArena.FLAG_SHOWN) != 0
                    && drawable(geometry.meshOrNull(render.get(rb + Scene3DArena.RENDER_MESH_ID)))) mask |= 1L << (id - from);
        }
        if (mask == 0) return EMPTY;
        NodeChunk c = new NodeChunk(mask, 64 - Long.numberOfLeadingZeros(mask));
        OffHeapFloatColumn world = arena.worldMat(), box = arena.bounds();
        for (long rest = mask; rest != 0; rest &= rest - 1) {
            int i = Long.numberOfTrailingZeros(rest), id = from + i, rb = id * Scene3DArena.RENDER_STRIDE;
            c.meshIds[i] = render.get(rb + Scene3DArena.RENDER_MESH_ID);
            c.materialIds[i] = render.get(rb + Scene3DArena.RENDER_MATERIAL_ID);
            c.entityTags[i] = render.get(rb + Scene3DArena.RENDER_ENTITY_TAG);
            if (arena.castsShadow(id)) c.casts |= 1L << i;
            if (arena.receivesShadow(id)) c.receives |= 1L << i;
            boolean skinned = arena.part(id) instanceof SkinPart s && SkinnedNodes.skin(arena, geometry, id, s) != null;
            if (skinned) {
                if (c.poses == null) c.poses = new float[c.meshIds.length][];
                c.poses[i] = ((SkinPart) arena.part(id)).skeleton().pose();
            }
            for (int k = 0; k < Scene3DSnapshot.MATRIX_FLOATS; k++) { // 骨で動く頂点は、骨の行列だけでワールドの位置になる
                c.matrices[i * Scene3DSnapshot.MATRIX_FLOATS + k] = skinned ? (k % 5 == 0 ? 1f : 0f) : world.get(id * Scene3DArena.MAT_STRIDE + k);
            }
            for (int k = 0; k < Scene3DSnapshot.BOUNDS_FLOATS; k++) {
                c.bounds[i * Scene3DSnapshot.BOUNDS_FLOATS + k] = box.get(id * Scene3DArena.BOUNDS_STRIDE + k);
            }
        }
        return c;
    }
}
