package io.github.bulixengine.core.l5_host.scene3d_api.scene_assets;

import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import io.github.bulixengine.api.scene3d.animation.KeyframeTrack;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionCurve;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionPath;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionTrack;
import java.util.List;

/** {@link AnimationClip} の実装（中身は不変の {@link MotionClip}。同じ中身どうしは等しい）。 */
public record ClipImpl(MotionClip data) implements AnimationClip {

    public static ClipImpl of(String name, double duration, List<KeyframeTrack> tracks) {
        return new ClipImpl(new MotionClip(name, duration, tracks.stream().map(ClipImpl::track).toList()));
    }

    private static MotionTrack track(KeyframeTrack t) {
        int dot = t.getName().lastIndexOf('.');
        MotionPath path = switch (t.getName().substring(dot + 1)) {
            case "position" -> MotionPath.POSITION;
            case "quaternion" -> MotionPath.ROTATION;
            case "scale" -> MotionPath.SCALE;
            default -> null;
        };
        if (dot < 0 || path == null) throw new IllegalArgumentException("名前は「物の名前.position か quaternion か scale」: " + t.getName());
        return new MotionTrack(t.getName().substring(0, dot), path, t.getTimes(), t.getValues(), switch (t.getInterpolation()) {
            case DISCRETE -> MotionCurve.STEP;
            case LINEAR -> MotionCurve.LINEAR;
            case CUBIC_SPLINE -> MotionCurve.CUBIC;
        });
    }

    @Override public String getName() { return data.name(); }

    @Override public double getDuration() { return data.duration(); }
}
