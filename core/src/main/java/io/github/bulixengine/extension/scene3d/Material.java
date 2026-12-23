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

    /** 光る強さ（0〜4。1 を超えた分は場面の {@link Scene#setBloom} でにじむ）。 */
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
}
