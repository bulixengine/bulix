package io.github.bulixengine.api.scene3d.animation;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの物の 1 つの性質を動かすキーの列。{@link io.github.bulixengine.api.scene3d.Scene#createAnimationClip Scene#createAnimationClip} に渡すと、中身を写して取り込む。
 *
 * <p>名前は {@code "物の名前.性質"}（{@code "arm.quaternion"}）。物は {@link io.github.bulixengine.api.scene3d.AnimationMixer AnimationMixer} の根の子孫から名前で探し、物の名前が空
 * （{@code ".position"}）なら根そのもの。性質は {@code position}（値は 3 つずつ）・{@code quaternion}（4）・{@code scale}（3）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class KeyframeTrack {
    private final String name;
    private final float[] times, values;
    private final KeyframeInterpolation interpolation;

    /** 間を {@link KeyframeInterpolation#LINEAR} で埋める列。 */
    public KeyframeTrack(String name, float[] times, float[] values) {
        this(name, times, values, KeyframeInterpolation.LINEAR);
    }

    /** @param times キーの時刻（秒。昇順） */
    public KeyframeTrack(String name, float[] times, float[] values, KeyframeInterpolation interpolation) {
        this.name = Objects.requireNonNull(name, "name");
        this.times = Objects.requireNonNull(times, "times");
        this.values = Objects.requireNonNull(values, "values");
        this.interpolation = Objects.requireNonNull(interpolation, "interpolation");
    }

    public String getName() { return name; }

    /** キーの時刻の配列（写しではない）。 */
    public float[] getTimes() { return times; }

    /** 値の配列（写しではない）。 */
    public float[] getValues() { return values; }

    public KeyframeInterpolation getInterpolation() { return interpolation; }
}
