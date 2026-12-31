package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/** キーとキーの間の値の決め方（glTF の {@code interpolation} と同じ 3 つ）。 */
public enum MotionCurve {
    /** 前のキーの値のまま。 */
    STEP,
    /** 直線（向きは球面の上の最短の弧）。 */
    LINEAR,
    /** 3 次のエルミート曲線（キー 1 つに、入る傾き・値・出る傾きの 3 つの値を並べる）。 */
    CUBIC
}
