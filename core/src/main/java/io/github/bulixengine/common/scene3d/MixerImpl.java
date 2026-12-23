package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.core.scene3d.MotionAction;
import io.github.bulixengine.core.scene3d.MotionClip;
import io.github.bulixengine.core.scene3d.MotionMixer;
import io.github.bulixengine.extension.scene3d.AnimationAction;
import io.github.bulixengine.extension.scene3d.AnimationClip;
import io.github.bulixengine.extension.scene3d.AnimationLoop;
import io.github.bulixengine.extension.scene3d.AnimationMixer;
import io.github.bulixengine.extension.scene3d.Object3D;
import java.util.IdentityHashMap;
import java.util.Map;

/** {@link AnimationMixer} の実装（状態は {@link MotionMixer} が持つ）。根を捨てた後と場面が終わった後は {@link IllegalStateException}。 */
final class MixerImpl implements AnimationMixer {
    private final NodeImpl root;
    private final MotionMixer mixer;
    private final Map<MotionClip, Action> actions = new IdentityHashMap<>();

    MixerImpl(NodeImpl root) {
        this.root = root;
        this.mixer = new MotionMixer(root.host.world(), root.id());
    }

    private MotionMixer live() {
        root.id();
        return mixer;
    }

    @Override public Object3D getRoot() { return root; }

    @Override
    public AnimationAction clipAction(AnimationClip clip) {
        if (!(clip instanceof ClipImpl c)) throw new IllegalArgumentException("Scene から得た動きではない");
        MotionAction action = live().action(c.data());
        return actions.computeIfAbsent(c.data(), k -> new Action(c, action));
    }

    @Override
    public void update(double deltaSeconds) { live().update(finite(deltaSeconds, "deltaSeconds")); }

    @Override public double getTime() { return mixer.time(); }

    @Override public double getTimeScale() { return mixer.timeScale(); }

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
    private final class Action implements AnimationAction {
        private final ClipImpl clip;
        private final MotionAction action;

        Action(ClipImpl clip, MotionAction action) {
            this.clip = clip;
            this.action = action;
        }

        /** 書き換える相手（根を捨てた・場面が終わったなら断る）。 */
        private MotionAction live() {
            root.id();
            return action;
        }

        @Override public AnimationClip getClip() { return clip; }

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

        @Override public boolean isRunning() { return action.isRunning(); }

        @Override public boolean isPaused() { return action.isPaused(); }

        @Override
        public AnimationAction setPaused(boolean paused) {
            live().setPaused(paused);
            return this;
        }

        @Override public double getTime() { return action.getTime(); }

        @Override
        public AnimationAction setTime(double seconds) {
            live().setTime(finite(seconds, "seconds"));
            return this;
        }

        @Override public double getTimeScale() { return action.getTimeScale(); }

        @Override
        public AnimationAction setTimeScale(double timeScale) {
            live().setTimeScale(finite(timeScale, "timeScale"));
            return this;
        }

        @Override public double getWeight() { return action.getWeight(); }

        @Override
        public AnimationAction setWeight(double weight) {
            live().setWeight(positive(weight, "weight"));
            return this;
        }

        @Override public double getEffectiveWeight() { return action.effectiveWeight(); }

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

        @Override public boolean isClampWhenFinished() { return action.isClampWhenFinished(); }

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
