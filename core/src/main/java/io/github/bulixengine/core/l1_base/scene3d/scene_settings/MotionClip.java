package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import java.util.List;
import java.util.Objects;

/** ひとまとまりの動き（キーの列の組）。不変で、実体の同一性で見分ける。 */
public final class MotionClip {
    private final String name;
    private final float duration;
    private final MotionTrack[] tracks;

    /** @param duration 長さ（秒）。負なら最後のキーの時刻 */
    public MotionClip(String name, double duration, List<MotionTrack> tracks) {
        this.name = Objects.requireNonNull(name, "name");
        this.tracks = tracks.toArray(new MotionTrack[0]);
        float end = 0f;
        for (MotionTrack t : this.tracks) end = Math.max(end, t.end());
        this.duration = duration < 0 ? end : (float) duration;
        if (!Float.isFinite(this.duration)) throw new IllegalArgumentException("duration: " + duration);
    }

    public String name() { return name; }

    public float duration() { return duration; }

    public int trackCount() { return tracks.length; }

    public MotionTrack track(int i) { return tracks[i]; }
}
