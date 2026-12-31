package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.LayerPaths;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.MovingLayers;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;

/**
 * 1 回の走査の、描く範囲の外でもたどる範囲（BX-236・BX-283。計画書 §1.4 決定 Y）: フレームの木の変形の木が持つ不変の値（曲線を持つ節から根まで。
 * {@link io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree#unculled}）と、層割りが持つ保つ層の錨への道（{@link LayerPaths}。BX-313K）。
 * 走査器は値を求めず読むだけ（以前は毎フレーム動いている節から根までを引いた）。
 *
 * <p>補間の始まりはスタイルの解決の段が決め、論理の側の補間の書き手が曲線を作る（{@code StyleAnimator}・{@code MotionTable}。
 * BX-282・BX-329 ⑦）ので、走査は「始まりうる層」を探さない。以前は
 * 描くときに目標の変化で始めたので、前に描いたシーンと違う実体で補間を宣言した層を、見えなくても組んだ（前後のシーンの層を位置で対にした）。</p>
 */
final class WalkMotion {
    /** 曲線を持つ節の無い走査。 */
    static final WalkMotion NONE = new WalkMotion(MovingLayers.NONE);

    private final MovingLayers layers;
    /** 前に描いたフレームの後に止まった曲線の節から根まで（描く前の走査だけが持つ。BX-313K。無ければ {@link MovingLayers#NONE}）。 */
    private final MovingLayers settled;
    /** 保つ層の錨への道（描く走査だけが持つ。BX-313K。無ければ {@link LayerPaths#NONE}）。 */
    private final LayerPaths reach;

    WalkMotion(MovingLayers layers) {
        this(layers, MovingLayers.NONE, LayerPaths.NONE);
    }

    /**
     * 変形の木の値 {@code layers} に、前に描いたフレームの後に止まった曲線の節から根まで {@code settled}（描く前の走査が、終わった後の姿勢の範囲を
     * 求める。論理の側が捨てた曲線の節は変形の木の値に無い）と、保つ層の錨への道 {@code reach}（描く走査が、根の段の範囲の外の層の中身へ届く）を
     * 足した範囲（BX-313K）。
     */
    WalkMotion(MovingLayers layers, MovingLayers settled, LayerPaths reach) {
        this.layers = layers != null ? layers : MovingLayers.NONE;
        this.settled = settled != null ? settled : MovingLayers.NONE;
        this.reach = reach != null ? reach : LayerPaths.NONE;
    }

    /** 曲線を持つ節か保つ層の錨がチャンク {@code c} の下にあるか（描く範囲の外でも全部組む）。 */
    boolean moving(SceneChunk c) {
        return layers.contains(c) || settled.contains(c) || reach.contains(c);
    }

    /** 層 {@code l} が曲線を持つ節か保つ層の錨の層か、その祖先か（描く範囲の外でも組む。BX-322 ④）。 */
    boolean moving(SceneLayer l) {
        return layers.contains(l) || settled.contains(l) || reach.contains(l);
    }
}
