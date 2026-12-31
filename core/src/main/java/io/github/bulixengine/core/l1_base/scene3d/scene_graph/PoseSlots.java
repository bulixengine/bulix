package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import java.util.Arrays;

/** 1 つの世界を描く間の、骨の姿勢（{@link Skeleton3D#pose} の実体）ごとの置き場所。同じ姿勢の物（1 つのモデルの部品ごとの形）は 1 か所を読む。 */
public final class PoseSlots {
    private float[][] poses = new float[16][];
    private int[] starts = new int[16];
    private int count, floats;

    public void clear() {
        if (count > 0) Arrays.fill(poses, null);
        count = floats = 0;
    }

    /** 置く float の数。 */
    public int floats() { return floats; }

    private int find(float[] pose) {
        int mask = poses.length - 1, i = System.identityHashCode(pose) & mask;
        while (poses[i] != null && poses[i] != pose) i = (i + 1) & mask;
        return i;
    }

    public void add(float[] pose) {
        int i = find(pose);
        if (poses[i] == pose) return;
        if (++count * 2 > poses.length) {
            float[][] was = poses;
            int[] at = starts;
            poses = new float[was.length * 2][];
            starts = new int[was.length * 2];
            for (int k = 0; k < was.length; k++) {
                if (was[k] == null) continue;
                int j = find(was[k]);
                poses[j] = was[k];
                starts[j] = at[k];
            }
            i = find(pose);
        }
        poses[i] = pose;
        starts[i] = floats;
        floats += pose.length;
    }

    /** {@link #add} した姿勢の、最初の float の位置。 */
    public int at(float[] pose) { return starts[find(pose)]; }

    public int capacity() { return poses.length; }

    /** 表の {@code i} 番目の姿勢（空きなら null）と、その位置。 */
    public float[] pose(int i) { return poses[i]; }

    public int start(int i) { return starts[i]; }
}
