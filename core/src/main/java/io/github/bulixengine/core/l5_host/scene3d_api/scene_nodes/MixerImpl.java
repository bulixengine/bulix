package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionAction;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import io.github.bulixengine.core.l1_base.scene3d.animation.MotionMixer;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_assets.ClipImpl;
import io.github.bulixengine.extension.scene3d.AnimationAction;
import io.github.bulixengine.extension.scene3d.AnimationClip;
import io.github.bulixengine.extension.scene3d.AnimationLoop;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.Object3D;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * {@link AnimationMixer} の実装: 動かす木の根だけを持ち、再生の状態は場面から借りる。根を捨てた後と場面が終わった後は {@code IllegalStateException}。
 */
public final class MixerImpl implements AnimationMixer {
    /** 場面から借りた状態と、動きごとの取っ手（同じ動きにはいつも同じ物）。 */
    private record State(MotionMixer mixer, Map<MotionClip, Action> actions) {
    }

    /** 場面から借りた再生 1 つと、それを作った動き。 */
    private record Playing(ClipImpl clip, MotionAction motion) {
    }

    private final NodeImpl root;
    private final Lease<State> state;

    public MixerImpl(NodeImpl root) {
        this.root = root;
        MotionMixer mixer = new MotionMixer(root.world.get(), root.id());
        this.state = root.world.get().lend(new State(mixer, new IdentityHashMap<>()));
    }

    /** 書き換える相手（根を捨てた・場面が終わったなら断る）。 */
    private MotionMixer live() {
        root.id();
        return state.get().mixer();
    }

    @Override public Object3D getRoot() { return root; }

    @Override
    public AnimationAction clipAction(AnimationClip clip) {
        if (!(clip instanceof ClipImpl c)) throw new IllegalArgumentException("Scene から得た動きではない");
        MotionAction action = live().action(c.data());
        return state.get().actions().computeIfAbsent(c.data(), k -> new Action(root, root.world.get().lend(new Playing(c, action))));
    }

    @Override
    public void update(double deltaSeconds) { live().update(finite(deltaSeconds, "deltaSeconds")); }

    @Override public double getTime() { return state.get().mixer().time(); }

    @Override public double getTimeScale() { return state.get().mixer().timeScale(); }

    @Override public void setTimeScale(double timeScale) { live().timeScale(finite(timeScale, "timeScale")); }

    @Override public void stopAllAction() { live().stopAll(); }

    private static double finite(double v, String what) {
        if (!Double.isFinite(v)) throw new IllegalArgumentException(what + ": " + v);
        return v;
    }

    private static double positive(double v, String what) {
        if (!(v >= 0 && v < Double.POSITIVE_INFINITY)) throw new IllegalArgumentException(what + ": " + v);
        return v;
    }

    /** {@link AnimationAction} の実装（状態は {@link MotionAction} が持つ）。 */
    private record Action(NodeImpl root, Lease<Playing> playing) implements AnimationAction {
        /** 書き換える相手（根を捨てた・場面が終わったなら断る）。 */
        private MotionAction live() {
            root.id();
            return motion();
        }

        private MotionAction motion() { return playing.get().motion(); }

        @Override public AnimationClip getClip() { return playing.get().clip(); }

        @Override
        public AnimationAction play() {
            live().play();
            return this;
        }

        @Override
        public AnimationAction stop() {
            live().stop();
            return this;
        }

        @Override
        public AnimationAction reset() {
            live().reset();
            return this;
        }

        @Override public boolean isRunning() { return motion().isRunning(); }

        @Override public boolean isPaused() { return motion().isPaused(); }

        @Override
        public AnimationAction setPaused(boolean paused) {
            live().setPaused(paused);
            return this;
        }

        @Override public double getTime() { return motion().getTime(); }

        @Override
        public AnimationAction setTime(double seconds) {
            live().setTime(finite(seconds, "seconds"));
            return this;
        }

        @Override public double getTimeScale() { return motion().getTimeScale(); }

        @Override
        public AnimationAction setTimeScale(double timeScale) {
            live().setTimeScale(finite(timeScale, "timeScale"));
            return this;
        }

        @Override public double getWeight() { return motion().getWeight(); }

        @Override
        public AnimationAction setWeight(double weight) {
            live().setWeight(positive(weight, "weight"));
            return this;
        }

        @Override public double getEffectiveWeight() { return motion().effectiveWeight(); }

        @Override
        public AnimationAction setLoop(AnimationLoop loop, double repetitions) {
            if (!(repetitions >= 1)) throw new IllegalArgumentException("repetitions: " + repetitions);
            switch (loop) {
                case ONCE -> live().loopOnce();
                case REPEAT -> live().loopRepeat(repetitions);
                case PING_PONG -> live().loopPingPong(repetitions);
            }
            return this;
        }

        @Override public boolean isClampWhenFinished() { return motion().isClampWhenFinished(); }

        @Override
        public AnimationAction setClampWhenFinished(boolean clamp) {
            live().setClampWhenFinished(clamp);
            return this;
        }

        @Override
        public AnimationAction fadeIn(double seconds) {
            live().fade(true, positive(seconds, "seconds"));
            return this;
        }

        @Override
        public AnimationAction fadeOut(double seconds) {
            live().fade(false, positive(seconds, "seconds"));
            return this;
        }

        @Override
        public AnimationAction crossFadeTo(AnimationAction next, double seconds) {
            next.fadeIn(seconds);
            return fadeOut(seconds);
        }
    }
}
