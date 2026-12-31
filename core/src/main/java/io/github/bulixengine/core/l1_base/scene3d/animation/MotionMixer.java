package io.github.bulixengine.core.l1_base.scene3d.animation;

import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionPath;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionTrack;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 つのノードの部分木を、いくつかの動き {@link MotionAction} を重みで混ぜて動かす。{@link #update} のたびに、動いている全ての動きの今の値を成分
 * （ノードの位置・向き・拡大）ごとに混ぜ、変わった成分だけをノードへ書く。重みの合計が 1 に足りない分は、動かす前の姿勢で埋める。
 *
 * <p>時刻は呼び手が渡す（自分では進まない）。動かすノードは、動きを初めて引いたときに名前で決める。捨てたノードは飛ばす。
 * 動き続ける間、確保はしない。</p>
 */
public final class MotionMixer {
    /** 動かす成分 1 つ。 */
    private static final class Target {
        final int node, generation;
        final MotionPath path;
        /** 動かす前の値・混ぜている値・最後に書いた値。 */
        final float[] rest = new float[4], mixed = new float[4], written = new float[4];
        double weight;
        /** 再生している動きの数（0 なら動かしていない）。 */
        int users;

        Target(int node, int generation, MotionPath path) {
            this.node = node;
            this.generation = generation;
            this.path = path;
        }
    }

    private final Scene3DArena arena;
    private final int root, generation;
    private final List<Target> targets = new ArrayList<>();
    private final List<MotionAction> actions = new ArrayList<>(), playing = new ArrayList<>();
    private final float[] sample = new float[4];
    private double time, timeScale = 1;

    public MotionMixer(Scene3DWorld world, int root) {
        this.arena = world.arena();
        this.root = root;
        this.generation = arena.generation(root);
    }

    public double time() { return time; }

    public double timeScale() { return timeScale; }

    public void timeScale(double scale) { timeScale = scale; }

    /** 動き {@code clip} の再生の状態（同じ動きにはいつも同じ実体）。 */
    public MotionAction action(MotionClip clip) {
        for (MotionAction a : actions) if (a.clip() == clip) return a;
        int[] bound = new int[clip.trackCount()];
        for (int i = 0; i < bound.length; i++) bound[i] = target(clip.track(i));
        MotionAction made = new MotionAction(this, clip, bound);
        actions.add(made);
        return made;
    }

    private int target(MotionTrack track) {
        if (!arena.isAlive(root) || arena.generation(root) != generation) return -1;
        int node = track.node().isEmpty() ? root : arena.find(root, track.node());
        if (node == Scene3DArena.NULL_NODE && track.node().equals(arena.name(root))) node = root;
        if (node == Scene3DArena.NULL_NODE) return -1;
        for (int i = 0; i < targets.size(); i++) if (targets.get(i).node == node && targets.get(i).path == track.path() && alive(targets.get(i))) return i;
        targets.add(new Target(node, arena.generation(node), track.path()));
        return targets.size() - 1;
    }

    private boolean alive(Target t) { return arena.isAlive(t.node) && arena.generation(t.node) == t.generation; }

    void started(MotionAction a) {
        playing.add(a);
        for (int i : a.targets) {
            if (i < 0) continue;
            Target t = targets.get(i);
            if (t.users++ > 0 || !alive(t)) continue;
            arena.pose(t.node, t.path, t.rest);
            System.arraycopy(t.rest, 0, t.written, 0, 4);
        }
    }

    void stopped(MotionAction a) {
        playing.remove(a);
        for (int i : a.targets) {
            if (i < 0) continue;
            Target t = targets.get(i);
            if (--t.users == 0) write(t, t.rest);
        }
    }

    public void stopAll() {
        while (!playing.isEmpty()) playing.get(playing.size() - 1).stop();
    }

    /** {@code dt} 秒進めて、ノードの姿勢を書く。 */
    public void update(double dt) {
        double step = dt * timeScale;
        time += step;
        for (int i = 0; i < targets.size(); i++) targets.get(i).weight = 0;
        for (int i = 0; i < playing.size(); i++) {
            MotionAction a = playing.get(i);
            double at = a.advance(step), weight = a.effectiveWeight();
            if (at < 0 || weight <= 0) continue;
            for (int k = 0; k < a.targets.length; k++) {
                if (a.targets[k] < 0) continue;
                Target t = targets.get(a.targets[k]);
                a.clip().track(k).sample((float) at, sample);
                if (t.weight == 0) System.arraycopy(sample, 0, t.mixed, 0, 4);
                else MotionTrack.mix(t.path, t.mixed, sample, 0, (float) (weight / (t.weight + weight)));
                t.weight += weight;
            }
        }
        for (int i = 0; i < targets.size(); i++) {
            Target t = targets.get(i);
            if (t.users == 0) continue;
            if (t.weight == 0) System.arraycopy(t.rest, 0, t.mixed, 0, 4);
            else if (t.weight < 1) MotionTrack.mix(t.path, t.mixed, t.rest, 0, (float) (1 - t.weight));
            write(t, t.mixed);
        }
    }

    /** 最後に書いた値と違えば、ノードへ書く。 */
    private void write(Target t, float[] value) {
        boolean same = true;
        for (int k = 0; k < t.path.size; k++) same &= t.written[k] == value[k];
        if (same || !alive(t)) return;
        System.arraycopy(value, 0, t.written, 0, 4);
        arena.pose(t.node, t.path, value[0], value[1], value[2], value[3]);
    }
}
