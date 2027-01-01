package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;

/** 材質の色を、先に描いた物の色へ合わせる式（{@link Material#setBlending}。計算はどれも {@link io.github.bulixengine.api.scene3d.Scene#setWorkingColorSpace Scene#setWorkingColorSpace} の値で行う）。 */
@ApiStatus.AvailableSince("2.0")
public enum Blending {
    /** 不透明さの分だけ、後ろの色を隠して重ねる。 */
    NORMAL,
    /**
     * 後ろの色に足す（炎・稲妻・光る目・太陽。黒は何も変えない）。場面の背景にも足す。背景が透ける窓（{@link io.github.bulixengine.api.scene3d.Scene#setBackground Scene#setBackground}）では、窓の
     * 後ろの文書の色へは足せず、光の強さの分だけ不透明な色として重なる。
     */
    ADDITIVE,
    /**
     * 後ろの色に掛ける（汚れ・ひび・焼き付けた影。白は何も変えない）。先に描いた物にだけ効き、場面の背景（{@link io.github.bulixengine.api.scene3d.Scene#setBackground Scene#setBackground}）と
     * 窓の後ろの文書の色は変えない。
     */
    MULTIPLY
}
