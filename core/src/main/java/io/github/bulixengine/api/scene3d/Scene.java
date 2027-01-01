package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.dom.FrameRequestCallback;
import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import io.github.bulixengine.api.scene3d.animation.KeyframeTrack;
import io.github.bulixengine.api.scene3d.camera.OrthographicCamera;
import io.github.bulixengine.api.scene3d.camera.PerspectiveCamera;
import io.github.bulixengine.api.scene3d.light.AmbientLight;
import io.github.bulixengine.api.scene3d.light.DirectionalLight;
import io.github.bulixengine.api.scene3d.light.PointLight;
import io.github.bulixengine.api.scene3d.light.SpotLight;
import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.ColorSpace;
import io.github.bulixengine.api.scene3d.material.FogShape;
import io.github.bulixengine.api.scene3d.material.Material;
import io.github.bulixengine.api.scene3d.material.Texture;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つの 3D の世界（{@link Scene3D#createScene}）。物・形・材質は全てここで作り、この場面だけで使える。どこにどう映すかは窓
 * {@link Viewport3D} が決め、1 つの場面を何枚の窓で映してもよい（映していなくても生きていて、時計も進む）。
 *
 * <p>色は全て sRGB で渡す。照明・霧・合成は線形の光の量で計算する（{@link #setWorkingColorSpace} で変えられる）。</p>
 *
 * <p>{@link #dispose} を呼ぶか、作ったときの文書を替えるか、ビューを閉じると終わり（{@link #isDisposed}）、足した物も消える。窓を文書から外しても
 * 終わらない。終わった場面は形・画像・動き・リスナーを手放すので、ここで作った物を持ち続けてもメモリに残らず、使うと
 * {@link IllegalStateException}（{@code dispose} とリスナーを外すことは、終わった後も黙って済む）。論理の側だけから使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Scene extends SceneNode {

    /** 場面を終える: 物・板の要素・時計を捨て、映していた窓は何も映さなくなる。2 度目からは何もしない。 */
    void dispose();

    /** 場面が終わったか（{@link #dispose} した・文書を替えた・ビューを閉じた）。 */
    boolean isDisposed();

    // ---------------------------------------------------------------- 物を作る（足すまで描かれない）

    Group createGroup();

    Mesh createMesh(BufferGeometry geometry, Material material);

    /**
     * HTML の板を作る。中身を入れる要素（{@link Panel3D#getElement}）は文書の根の要素の子で、文書のスタイルを継ぎ、% の長さはビューの大きさを
     * 基準にする。{@link Object3D#dispose} は要素も外し、要素を外すと次のフレームで板も捨てる。
     */
    Panel3D createPanel();

    /** @param fov 縦の画角（度） */
    PerspectiveCamera createPerspectiveCamera(double fov, double near, double far);

    /** @param height 縦に写すワールドの長さ */
    OrthographicCamera createOrthographicCamera(double height, double near, double far);

    AmbientLight createAmbientLight(int rgb, double intensity);

    /** 初めは真下（-Y）へ照らす。 */
    DirectionalLight createDirectionalLight(int rgb, double intensity);

    PointLight createPointLight(int rgb, double intensity, double range);

    /** 初めは真下（-Y）へ照らす。 */
    SpotLight createSpotLight(int rgb, double intensity, double range, double angle);

    // ---------------------------------------------------------------- 骨と動き

    /** 今のワールドの姿勢を「形を作ったときの姿勢」とする骨組み。骨は {@link #createGroup} などの物で、親子は先に組んでおく。 */
    Skeleton createSkeleton(List<? extends Object3D> bones);

    /**
     * 骨で動く物。{@code geometry} の頂点は、骨組みを作ったときのワールドの座標で置く。
     *
     * @throws IllegalArgumentException 形に {@code skinIndex}・{@code skinWeight} が無い・骨が足りない・別の場面の物
     */
    SkinnedMesh createSkinnedMesh(BufferGeometry geometry, Material material, Skeleton skeleton);

    /** @param duration 長さ（秒）。負なら最後のキーの時刻 */
    AnimationClip createAnimationClip(String name, double duration, List<KeyframeTrack> tracks);

    /** {@code root} とその子孫を動かす再生機。 */
    AnimationMixer createAnimationMixer(Object3D root);

    // ---------------------------------------------------------------- 形と材質

    BufferGeometry createBufferGeometry();

    BufferGeometry createBoxGeometry(double width, double height, double depth);

    /** 緯線の方向に {@code heightSegments}（4 以上）、経線の方向に {@code widthSegments}（6 以上）に分けた球。 */
    BufferGeometry createSphereGeometry(double radius, int widthSegments, int heightSegments);

    /** 上（+Y）を向いた板。 */
    BufferGeometry createPlaneGeometry(double width, double depth);

    /** 白・粗さ 0.55 の材質。 */
    Material createMaterial();

    /** 画素（非事前乗算の ARGB。左上から行ごと）から作る。 */
    Texture createTexture(int width, int height, int[] argb);

    /**
     * 画像のファイルの中身（PNG・JPEG ほか、{@code <img>} で使える静止画）から作る。
     *
     * @throws IllegalArgumentException 読めない・大きすぎる
     */
    Texture createTexture(byte[] encoded);

    /**
     * glTF（{@code .glb}、または {@code data:} で埋め込んだ {@code .gltf}）を読み、節の木をまとめた物を返す（まだ場面に付いていない。骨と動きも読む。{@link Object3D#getAnimations}）。
     *
     * @throws IllegalArgumentException 壊れた・未対応の入力（場面は変わらない）
     */
    Group loadGltf(byte[] data);

    // ---------------------------------------------------------------- 世界の見た目（どの窓でも同じ）

    /** 背景の色（非事前乗算の ARGB。初めは透明）。 */
    void setBackground(int argb);

    /**
     * 霧。視点からの距離 {@code near} から {@code far} へ向けて、物の色を {@code rgb} へ寄せる（背景には掛からないので、同じ色の背景と合わせる）。
     */
    void setFog(int rgb, double near, double far);

    /** 同上で、距離を {@code shape} で測る（正投影のカメラは、形に依らず奥行きで測る）。 */
    @ApiStatus.AvailableSince("2.0")
    void setFog(int rgb, double near, double far, FogShape shape);

    /** 霧をやめる。 */
    void clearFog();

    /** 頂点の {@code light} の 2 つ目（{@link BufferGeometry}）が 1 の所に届く光（松明など。初めは白・1）。 */
    void setBlockLight(int rgb, double intensity);

    /**
     * 色を計算するときの値（初めは {@link ColorSpace#LINEAR_SRGB}）。{@link ColorSpace#SRGB} なら、材質・頂点・画像・光・霧・背景の色を表示の値の
     * まま使う: 画像の画素の間、頂点の色の間、重ねた色、霧、光の強さの掛け算が、どれも表示の値の計算になる。1 つの不透明な色をそのまま出す所
     * （{@link Material#setUnlit}）は、どちらでも同じ色になる。{@link Texture#withMipmaps} の縮めた画像は、どちらでも線形の光の量で平均する。
     *
     * <p>{@link Viewport3D#setToneMapping} と {@link Viewport3D#setToneMappingExposure} は、どちらでも線形の光の量に掛ける（表示の値で計算した場面では、
     * 掛ける前に線形へ直す。どちらも初めの値なら直さない）。{@link Viewport3D#setBloom} のしきい値とにじみは、ここで選んだ値で計算する。後から変えると、
     * 使っている画像を GPU へ送り直す。</p>
     */
    @ApiStatus.AvailableSince("2.0")
    void setWorkingColorSpace(ColorSpace space);

    // ---------------------------------------------------------------- 時刻と当たり

    /**
     * フレームごとに {@code callback} を呼び続ける（{@code null} でやめる）。時刻はビューの時計のミリ秒で、文書の
     * {@code requestAnimationFrame} と同じ拍で動く。何枚の窓で映しても 1 フレームに 1 回で、場面が終わると止まる。
     */
    void setAnimationLoop(@Nullable FrameRequestCallback callback);

    Raycaster createRaycaster();

    /** 場面の今の量（聞いたときだけ数える）。 */
    SceneStats getStats();
}
