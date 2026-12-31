package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapFloatColumn;
import io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapIntColumn;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;

/**
 * 変わったノード（{@link Scene3DArena} の列）の部分木だけの、ワールド行列・ワールドの境界箱・見え方を解く。確保しない。
 * 費用は変わった部分木の大きさに比例し、場面の大きさには依らない。
 */
final class Transform3DSystem {

    private Transform3DSystem() {}

    static void update(Scene3DArena arena, GeometryPool geometry) {
        int n = arena.pendingCount();
        if (n == 0) return;
        int[] pending = arena.pending();
        for (int i = 0; i < n; i++) {
            int id = pending[i];
            if (!queued(arena, id)) continue; // 解放した・先に解いた祖先の部分木に入っていた
            int top = id; // 列に入っているいちばん上の祖先から解けば、部分木を 1 度でたどれる
            for (int p = arena.parentOf(id); p != Scene3DArena.NULL_NODE; p = arena.parentOf(p)) if (queued(arena, p)) top = p;
            solve(arena, geometry, top);
        }
        arena.clearPending();
    }

    private static boolean queued(Scene3DArena arena, int id) {
        return (arena.renderRef().get(id * Scene3DArena.RENDER_STRIDE + Scene3DArena.RENDER_FLAGS) & Scene3DArena.FLAG_PENDING) != 0;
    }

    /** {@code top} の部分木を親から順に解く（{@code top} の親はもう解いてある）。 */
    private static void solve(Scene3DArena arena, GeometryPool geometry, int top) {
        OffHeapFloatColumn trs = arena.localTrs();
        OffHeapFloatColumn world = arena.worldMat();
        OffHeapFloatColumn bounds = arena.bounds();
        OffHeapIntColumn render = arena.renderRef();
        int[] stack = arena.stack();
        int sp = 0;
        stack[sp++] = top;
        while (sp > 0) {
            int id = stack[--sp];
            for (int c = arena.firstChild(id); c != Scene3DArena.NULL_NODE; c = arena.nextSibling(c)) stack[sp++] = c;
            int rBase = id * Scene3DArena.RENDER_STRIDE;
            int flags = render.get(rBase + Scene3DArena.RENDER_FLAGS);
            int parent = arena.parentOf(id);
            boolean shown = (flags & Scene3DArena.FLAG_VISIBLE) != 0 && (flags & Scene3DArena.FLAG_DETACHED) == 0
                    && (parent == Scene3DArena.NULL_NODE || arena.isShown(parent));
            render.set(rBase + Scene3DArena.RENDER_FLAGS,
                    (flags & ~(Scene3DArena.FLAG_PENDING | Scene3DArena.FLAG_SHOWN)) | (shown ? Scene3DArena.FLAG_SHOWN : 0));
            arena.markStale(id);

            int tb = id * Scene3DArena.TRS_STRIDE;
            float px = trs.get(tb + Scene3DArena.TRS_POS_X);
            float py = trs.get(tb + Scene3DArena.TRS_POS_Y);
            float pz = trs.get(tb + Scene3DArena.TRS_POS_Z);
            float qx = trs.get(tb + Scene3DArena.TRS_ROT_X);
            float qy = trs.get(tb + Scene3DArena.TRS_ROT_Y);
            float qz = trs.get(tb + Scene3DArena.TRS_ROT_Z);
            float qw = trs.get(tb + Scene3DArena.TRS_ROT_W);
            float sx = trs.get(tb + Scene3DArena.TRS_SCALE_X);
            float sy = trs.get(tb + Scene3DArena.TRS_SCALE_Y);
            float sz = trs.get(tb + Scene3DArena.TRS_SCALE_Z);

            float xx = qx * qx, yy = qy * qy, zz = qz * qz;
            float xy = qx * qy, xz = qx * qz, yz = qy * qz;
            float wx = qw * qx, wy = qw * qy, wz = qw * qz;

            float l0 = (1.0f - 2.0f * (yy + zz)) * sx;
            float l1 = (2.0f * (xy + wz)) * sx;
            float l2 = (2.0f * (xz - wy)) * sx;
            float l4 = (2.0f * (xy - wz)) * sy;
            float l5 = (1.0f - 2.0f * (xx + zz)) * sy;
            float l6 = (2.0f * (yz + wx)) * sy;
            float l8 = (2.0f * (xz + wy)) * sz;
            float l9 = (2.0f * (yz - wx)) * sz;
            float l10 = (1.0f - 2.0f * (xx + yy)) * sz;

            int wb = id * Scene3DArena.MAT_STRIDE;
            float m0, m1, m2, m4, m5, m6, m8, m9, m10, m12, m13, m14;
            if (parent == Scene3DArena.NULL_NODE) {
                m0 = l0; m1 = l1; m2 = l2;
                m4 = l4; m5 = l5; m6 = l6;
                m8 = l8; m9 = l9; m10 = l10;
                m12 = px; m13 = py; m14 = pz;
            } else {
                int pb = parent * Scene3DArena.MAT_STRIDE;
                float p0 = world.get(pb), p1 = world.get(pb + 1), p2 = world.get(pb + 2);
                float p4 = world.get(pb + 4), p5 = world.get(pb + 5), p6 = world.get(pb + 6);
                float p8 = world.get(pb + 8), p9 = world.get(pb + 9), p10 = world.get(pb + 10);
                float p12 = world.get(pb + 12), p13 = world.get(pb + 13), p14 = world.get(pb + 14);

                m0 = p0 * l0 + p4 * l1 + p8 * l2;
                m1 = p1 * l0 + p5 * l1 + p9 * l2;
                m2 = p2 * l0 + p6 * l1 + p10 * l2;

                m4 = p0 * l4 + p4 * l5 + p8 * l6;
                m5 = p1 * l4 + p5 * l5 + p9 * l6;
                m6 = p2 * l4 + p6 * l5 + p10 * l6;

                m8 = p0 * l8 + p4 * l9 + p8 * l10;
                m9 = p1 * l8 + p5 * l9 + p9 * l10;
                m10 = p2 * l8 + p6 * l9 + p10 * l10;

                m12 = p0 * px + p4 * py + p8 * pz + p12;
                m13 = p1 * px + p5 * py + p9 * pz + p13;
                m14 = p2 * px + p6 * py + p10 * pz + p14;
            }

            world.set(wb, m0);   world.set(wb + 1, m1);   world.set(wb + 2, m2);   world.set(wb + 3, 0.0f);
            world.set(wb + 4, m4);   world.set(wb + 5, m5);   world.set(wb + 6, m6);   world.set(wb + 7, 0.0f);
            world.set(wb + 8, m8);   world.set(wb + 9, m9);   world.set(wb + 10, m10); world.set(wb + 11, 0.0f);
            world.set(wb + 12, m12); world.set(wb + 13, m13); world.set(wb + 14, m14); world.set(wb + 15, 1.0f);

            int meshId = render.get(rBase + Scene3DArena.RENDER_MESH_ID);
            int bb = id * Scene3DArena.BOUNDS_STRIDE;
            MeshHandle mesh = (meshId >= 0 && geometry != null) ? geometry.meshOrNull(meshId) : null;
            if (mesh == null || mesh.isEmpty()) {
                bounds.set(bb, m12);
                bounds.set(bb + 1, m13);
                bounds.set(bb + 2, m14);
                bounds.set(bb + 3, m12);
                bounds.set(bb + 4, m13);
                bounds.set(bb + 5, m14);
            } else {
                // Arvo の AABB 変換
                float lx0 = mesh.minX(), ly0 = mesh.minY(), lz0 = mesh.minZ();
                float lx1 = mesh.maxX(), ly1 = mesh.maxY(), lz1 = mesh.maxZ();

                float minX = m12 + (m0 >= 0 ? m0 * lx0 : m0 * lx1)
                        + (m4 >= 0 ? m4 * ly0 : m4 * ly1)
                        + (m8 >= 0 ? m8 * lz0 : m8 * lz1);
                float maxX = m12 + (m0 >= 0 ? m0 * lx1 : m0 * lx0)
                        + (m4 >= 0 ? m4 * ly1 : m4 * ly0)
                        + (m8 >= 0 ? m8 * lz1 : m8 * lz0);

                float minY = m13 + (m1 >= 0 ? m1 * lx0 : m1 * lx1)
                        + (m5 >= 0 ? m5 * ly0 : m5 * ly1)
                        + (m9 >= 0 ? m9 * lz0 : m9 * lz1);
                float maxY = m13 + (m1 >= 0 ? m1 * lx1 : m1 * lx0)
                        + (m5 >= 0 ? m5 * ly1 : m5 * ly0)
                        + (m9 >= 0 ? m9 * lz1 : m9 * lz0);

                float minZ = m14 + (m2 >= 0 ? m2 * lx0 : m2 * lx1)
                        + (m6 >= 0 ? m6 * ly0 : m6 * ly1)
                        + (m10 >= 0 ? m10 * lz0 : m10 * lz1);
                float maxZ = m14 + (m2 >= 0 ? m2 * lx1 : m2 * lx0)
                        + (m6 >= 0 ? m6 * ly1 : m6 * ly0)
                        + (m10 >= 0 ? m10 * lz1 : m10 * lz0);

                bounds.set(bb, minX);
                bounds.set(bb + 1, minY);
                bounds.set(bb + 2, minZ);
                bounds.set(bb + 3, maxX);
                bounds.set(bb + 4, maxY);
                bounds.set(bb + 5, maxZ);
            }
        }
    }
}
