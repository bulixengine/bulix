package io.github.bulixengine.api.scene3d.material;

import io.github.bulixengine.api.scene3d.math.Color;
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

    /** 不透明さ（0〜1）。{@link #setTransparent} が真か、{@link #setBlending} が {@link Blending#NORMAL} でないときだけ効く。 */
    double getOpacity();

    Material setOpacity(double opacity);

    boolean isTransparent();

    /** 透ける物として描く（不透明な物の後に、奥から順に合成する）。 */
    Material setTransparent(boolean transparent);

    /** 色の重ね方（初めは {@link Blending#NORMAL}）。 */
    @ApiStatus.AvailableSince("2.0")
    Blending getBlending();

    /**
     * 先に描いた物の色への合わせ方。{@link Blending#NORMAL} でない材質は、{@link #setTransparent} に依らず透ける物として描く（不透明な物の後に、
     * 奥から順に。奥行きは書かない。影は落とさない）。ライトの影響を受けさせないなら {@link #setUnlit}。霧の中では、足す物は暗く、掛ける物は
     * 薄くなって消える。
     */
    @ApiStatus.AvailableSince("2.0")
    Material setBlending(Blending blending);

    /** 奥行きの比べ方（初めは {@link DepthFunc#LESS_EQUAL}）。 */
    @ApiStatus.AvailableSince("2.0")
    DepthFunc getDepthFunc();

    /**
     * 奥行きの比べ方。同じ奥行きの面が重なると、後に描いた物が見える（描く順は、不透明、{@link #setAlphaTest} の切り抜き、色を書かない物と
     * 手前でなくても描く物、透ける物。同じ組の中の透けない物の順は決まっていないので、重ねる面は {@link #setPolygonOffset} でずらす）。Three.js の
     * {@code depthTest = false} は、{@link DepthFunc#ALWAYS} と {@link #setDepthWrite} の偽。
     */
    @ApiStatus.AvailableSince("2.0")
    Material setDepthFunc(DepthFunc func);

    /** 奥行きを書くか（{@link #setDepthWrite} を呼ぶまでは、透ける物として描くときだけ偽）。 */
    @ApiStatus.AvailableSince("2.0")
    boolean isDepthWrite();

    /** 描いた画素の奥行きを書き、後に描く物を隠すか。 */
    @ApiStatus.AvailableSince("2.0")
    Material setDepthWrite(boolean depthWrite);

    boolean isColorWrite();

    /**
     * 色を書くか（初めは真）。偽なら奥行きだけを書く（船の中の水面のように、見えない形で後ろの物を隠す。隠せるのは後に描く透ける物で、影は落とす。
     * {@link #setDepthFunc} の順）。
     */
    @ApiStatus.AvailableSince("2.0")
    Material setColorWrite(boolean colorWrite);

    double getPolygonOffsetFactor();

    double getPolygonOffsetUnits();

    /**
     * 奥行きを、面の傾きの {@code factor} 倍と、見分けられる最小の差の {@code units} 倍だけずらす（負なら手前へ。0・0 ならずらさない）。同じ面に
     * 重ねる物（貼り紙・ひび・影）のちらつきを防ぐには -1・-1 ほど。Three.js の {@code polygonOffset} と同じで、有効にする口は無い。
     */
    @ApiStatus.AvailableSince("2.0")
    Material setPolygonOffset(double factor, double units);

    double getMetalness();

    Material setMetalness(double metalness);

    double getRoughness();

    Material setRoughness(double roughness);

    /** 自分で光る色（{@code 0xRRGGBB}）。 */
    int getEmissive();

    Material setEmissive(int rgb);

    double getEmissiveIntensity();

    /** 光る強さ（0〜4。1 を超えた分は窓の {@link io.github.bulixengine.api.scene3d.Viewport3D#setBloom Viewport3D#setBloom} でにじむ）。 */
    Material setEmissiveIntensity(double intensity);

    /** 光る色に、頂点の色も掛けるか（初めは偽 = 頂点の色は基本の色にだけ掛かる）。 */
    @ApiStatus.AvailableSince("2.0")
    boolean isEmissiveVertexColors();

    @ApiStatus.AvailableSince("2.0")
    Material setEmissiveVertexColors(boolean vertexColors);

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

    /** 頂点の光で引く、明るさの表（無ければ {@code null}）。 */
    @ApiStatus.AvailableSince("2.0")
    @Nullable
    Texture getLightMap();

    /**
     * 頂点の {@code light}（{@link BufferGeometry}）で {@code table} を引き、その色を周りの光の色にする。横がブロックの光、縦が空の光で、左上の画素が
     * どちらも 0、右下の画素がどちらも 1（{@code light} の無い形は、空の光 1・ブロックの光 0。間は {@link Texture#getFilter} で決める。16 段の光なら 16 × 16 の画像に、頂点の値を {@code 段 / 15} で
     * 入れる）。{@link Texture#update} で書き換えれば、時刻や炎の揺れに合わせて全ての物の明るさがすぐ変わる。
     *
     * <p>ライトを受ける材質では、環境光と {@link io.github.bulixengine.api.scene3d.Scene#setBlockLight Scene#setBlockLight} の光の代わりになる（主ライトは、今までどおり空の光の割合で届く。点とスポットの光も
     * そのまま）。{@link #setUnlit} の材質では、基本の色に掛ける。光る色には掛からず、画像の不透明さと縮めた画像は使わない。{@code null} なら外す。</p>
     */
    @ApiStatus.AvailableSince("2.0")
    Material setLightMap(@Nullable Texture table);

    boolean isFog();

    /** 霧（{@link io.github.bulixengine.api.scene3d.Scene#setFog(int, double, double) Scene#setFog(int, double, double)}）を掛けるか（初めは真。空・太陽・雲のように、霧より遠くに見せる物では偽にする）。 */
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
