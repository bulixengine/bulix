package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.scene.MovingLayers;
import com.nishiyu.enderframelib.core.paint.scene.SceneChunk;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;

/**
 * 1 回の走査の、補間でカリングから外す範囲（M3b-4.26。計画書 §1.4 決定 Y）: いま動いている節から根まで（{@link MovingLayers}）。
 *
 * <p>補間の始まりはスタイルの解決の段が決め、論理の側が曲線を作る（{@link StyleMotion}。M3d-6）ので、走査は「始まりうる層」を探さない。以前は
 * 描くときに目標の変化で始めたので、前に描いたシーンと違う実体で補間を宣言した層を、見えなくても組んだ（前後のシーンの層を位置で対にした）。</p>
 */
final class WalkMotion {
    /** 動いている節の無い走査。 */
    static final WalkMotion NONE = new WalkMotion(MovingLayers.NONE);

    final MovingLayers moving;

    WalkMotion(MovingLayers moving) {
        this.moving = moving != null ? moving : MovingLayers.NONE;
    }

    /** 補間が動いている節がチャンク {@code c} の下にあるか（描く範囲の外でも全部組む）。 */
    boolean moving(SceneChunk c) {
        return moving.contains(c);
    }

    /** 層 {@code l} の下で補間が動いているか。 */
    boolean below(SceneLayer l) {
        return moving.contains(l);
    }
}
