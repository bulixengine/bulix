package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 1 を超える明るさを画面の色へ収める方法（{@link io.github.bulixengine.api.scene3d.Viewport3D#setToneMapping Viewport3D#setToneMapping}）。 */
@ApiStatus.AvailableSince("2.0")
public enum ToneMapping {
    /** 1 で切る。光の当たらない色（{@link Material#setUnlit}）と背景は、指定した色のまま出る。 */
    NONE,
    /** 映画のような階調（ACES の近似）。明るい所がなだらかに白へ寄り、全体の色も変わる。 */
    ACES
}
