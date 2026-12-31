package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

/** 線形の明るさを表示の 0〜1 へ収める方法。 */
public enum ToneMap3D {
    /** 1 で切る。 */
    NONE,
    /** ACES の近似（1 を超える明るさをなだらかに白へ寄せる）。 */
    ACES
}
