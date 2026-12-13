package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.MovingLayers;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

/**
 * 1 回の走査の、補間でカリングから外す範囲（M3b-4.26・M3d-7。計画書 §1.4 決定 Y）: フレームの木の変形の木が持つ不変の値（曲線を持つ節から根まで。
 * {@link com.nishiyu.enderframelib.core.paint.scene.TransformTree#unculled}）。走査器は値を求めず読むだけ（以前は毎フレーム動いている節から根までを
 * 引いた）。
 *
 * <p>補間の始まりはスタイルの解決の段が決め、論理の側が曲線を作る（{@link StyleMotion}。M3d-6）ので、走査は「始まりうる層」を探さない。以前は
 * 描くときに目標の変化で始めたので、前に描いたシーンと違う実体で補間を宣言した層を、見えなくても組んだ（前後のシーンの層を位置で対にした）。</p>
 */
final class WalkMotion {
    /** 曲線を持つ節の無い走査。 */
    static final WalkMotion NONE = new WalkMotion(MovingLayers.NONE);

    private final MovingLayers layers;

    WalkMotion(MovingLayers layers) {
        this.layers = layers != null ? layers : MovingLayers.NONE;
    }

    /** 曲線を持つ節がチャンク {@code c} の下にあるか（描く範囲の外でも全部組む）。 */
    boolean moving(SceneChunk c) {
        return layers.contains(c);
    }

    /** 層 {@code l} が曲線を持つ節の層か、その祖先か（描く範囲の外でも組む。M9-1 ④）。 */
    boolean moving(SceneLayer l) {
        return layers.contains(l);
    }
}
