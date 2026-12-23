package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 材質（金属らしさと粗さの物理ベース）。変えると、使っている全ての物にすぐ効く。設定の口は自分を返す。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Material {

    /** 基本の色（{@code 0xRRGGBB}）。 */
    int getColor();

    Material setColor(int rgb);

    Material setColor(Color color);

    /** 不透明さ（0〜1）。{@link #setTransparent} が真のときだけ透ける。 */
    double getOpacity();

    Material setOpacity(double opacity);

    boolean isTransparent();

    /** 透ける物として描く（不透明な物の後に、奥から順に合成する）。 */
    Material setTransparent(boolean transparent);

    double getMetalness();

    Material setMetalness(double metalness);

    double getRoughness();

    Material setRoughness(double roughness);

    /** 自分で光る色（{@code 0xRRGGBB}）。 */
    int getEmissive();

    Material setEmissive(int rgb);

    double getEmissiveIntensity();

    /** 光る強さ（0〜4。1 を超えた分は窓の {@link Viewport3D#setBloom} でにじむ）。 */
    Material setEmissiveIntensity(double intensity);

    /** ライトの影響を受けず、色をそのまま出すか。 */
    boolean isUnlit();

    Material setUnlit(boolean unlit);

    boolean isDoubleSided();

    /** 裏から見ても描く。 */
    Material setDoubleSided(boolean doubleSided);

    /** 基本の色に掛ける画像（無ければ {@code null}）。 */
    @Nullable
    Texture getMap();

    Material setMap(@Nullable Texture map);

    boolean isMapRepeat();

    /** 画像を uv の 0〜1 の外でも繰り返すか（偽なら端の色が伸びる）。 */
    Material setMapRepeat(boolean repeat);

    boolean isFog();

    /** 霧（{@link Scene#setFog}）を掛けるか（初めは真。空・太陽・雲のように、霧より遠くに見せる物では偽にする）。 */
    Material setFog(boolean fog);

    /** 描く不透明さの下限（0〜1。0 なら使わない）。 */
    double getAlphaTest();

    /** 不透明さ（色・画像・頂点の色の積）がこれより小さい画素を描かない（葉や柵の切り抜き。{@link #setTransparent} と違い、並べ替えが要らない）。 */
    Material setAlphaTest(double alphaTest);

    /**
     * 材質を捨てる。使っている物は残り、既定の白い材質になる。もう 1 度呼んでも何も起きず、捨てた材質の設定は {@link IllegalStateException}。
     */
    void dispose();
}
