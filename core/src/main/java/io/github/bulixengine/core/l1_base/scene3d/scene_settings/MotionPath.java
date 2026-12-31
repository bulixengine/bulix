package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/** アニメーションで動かすノードの姿勢の成分。 */
public enum MotionPath {
    POSITION(3), ROTATION(4), SCALE(3);

    /** 値 1 つの float の数。 */
    public final int size;

    MotionPath(int size) {
        this.size = size;
    }
}
