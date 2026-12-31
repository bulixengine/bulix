package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.SkinRange;
import java.util.Arrays;

/**
 * 1 つの世界の、骨で動く物（{@link SkinPart} のノード）の列。変形を解いた後に、骨の動いた骨組みの姿勢を作り直し、その物の箱を直して
 * 「変わった」の印を付ける（骨は別の枝にあるので、骨だけが動くと物のノード自身は解き直されない）。
 */
final class SkinnedNodes {
    private int[] nodes = new int[8], generations = new int[8];
    /** ノードごとの、前に箱を作った姿勢（同じ実体なら動いていない）。 */
    private float[][] poses = new float[8][];
    private int count;
    private int pass;
    private final float[] box = new float[6];

    void add(Scene3DArena arena, int id) {
        if (count == nodes.length) {
            nodes = Arrays.copyOf(nodes, count * 2);
            generations = Arrays.copyOf(generations, count * 2);
            poses = Arrays.copyOf(poses, count * 2);
        }
        nodes[count] = id;
        poses[count] = null;
        generations[count++] = arena.generation(id);
    }

    /** 骨の動いた物を直す（変形は解いてあること）。捨てたノードはここで外す。 */
    void refresh(Scene3DArena arena, GeometryPool geometry) {
        if (count == 0) return;
        pass++;
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int id = nodes[i];
            if (!arena.isAlive(id) || arena.generation(id) != generations[i] || !(arena.part(id) instanceof SkinPart s)) continue;
            s.skeleton().refresh(arena, pass);
            float[] pose = s.skeleton().pose();
            if (pose != poses[i] || arena.isStale(id)) {
                SkinRange skin = skin(arena, geometry, id, s);
                if (skin != null) {
                    skin.boundsInto(pose, box);
                    for (int k = 0; k < 6; k++) arena.bounds().set(id * Scene3DArena.BOUNDS_STRIDE + k, box[k]);
                }
                arena.markStale(id);
            }
            nodes[kept] = id;
            generations[kept] = generations[i];
            poses[kept++] = pose;
        }
        Arrays.fill(poses, kept, count, null);
        count = kept;
    }

    /** ノード {@code id} の形の骨の番号と重み（形に無い・骨組みに足りない番号があるなら null = 骨で動かさない）。 */
    static SkinRange skin(Scene3DArena arena, GeometryPool geometry, int id, SkinPart s) {
        MeshHandle mesh = geometry.meshOrNull(arena.meshId(id));
        SkinRange skin = mesh == null ? null : mesh.skin();
        return skin != null && skin.joints() <= s.skeleton().count() ? skin : null;
    }
}
