package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.FrameRequestCallback;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 文書の {@code <scene-3d>} 1 つの場面（{@link Scene3D#scene}）。物・形・材質は全てここで作り、この場面だけで使える。
 *
 * <p>色は全て sRGB で渡し、照明・霧・合成は線形の光の量で計算する。</p>
 *
 * <p>要素が文書から外れたフレームで場面は終わり（{@link #isDisposed}）、足した物も消える。要素を戻したら {@link Scene3D#scene} で新しい場面を
 * 引く。論理の側だけから使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Scene extends SceneNode {

    /** 場面の要素。 */
    Element getElement();

    /** 場面が終わったか（要素が文書から外れた・文書を替えた・ビューを閉じた）。 */
    boolean isDisposed();

    // ---------------------------------------------------------------- 物を作る（足すまで描かれない）

    Group createGroup();

    Mesh createMesh(BufferGeometry geometry, Material material);

    /**
     * HTML の板を作る。中身を入れる要素 {@code <ui-panel-3d>} を場面の要素の子に足し、その板を返す（{@link Panel3D#getElement}）。要素の
     * {@code position} などの属性は読まない（位置と親子は返した物で決める）。{@link Object3D#dispose} は要素も外し、要素を外すと板も捨てる。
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

    // ---------------------------------------------------------------- 写し方

    /** この場面を写すカメラ（文書のカメラで写しているなら {@code null}）。 */
    @Nullable
    Camera getCamera();

    /** カメラを選ぶ（場面に付けていなくてもよい）。{@code null} なら文書のカメラへ戻す。 */
    void setCamera(@Nullable Camera camera);

    /** 背景の色（非事前乗算の ARGB。初めは透明）。 */
    void setBackground(int argb);

    /** 光のにじみ（ブルーム）。{@code threshold} より明るい所を {@code radius}（画素）にぼかし、{@code intensity} 倍で足す。 */
    void setBloom(double threshold, double intensity, double radius);

    /** 光のにじみをやめる。 */
    void clearBloom();

    /**
     * 霧。視点からの距離 {@code near} から {@code far} へ向けて、物の色を {@code rgb} へ寄せる（背景には掛からないので、同じ色の背景と合わせる）。
     */
    void setFog(int rgb, double near, double far);

    /** 霧をやめる。 */
    void clearFog();

    /** 明るさを画面の色へ収める方法（初めは {@link ToneMapping#NONE}。ブルームのある場面だけ {@link ToneMapping#ACES}）。 */
    void setToneMapping(ToneMapping toneMapping);

    /** 画面の色へ収める前に掛ける倍率（初めは 1。背景にも掛かる）。 */
    void setToneMappingExposure(double exposure);

    /** 頂点の {@code light} の 2 つ目（{@link BufferGeometry}）が 1 の所に届く光（松明など。初めは白・1）。 */
    void setBlockLight(int rgb, double intensity);

    /** ドラッグでカメラを回し、ホイールで寄せるか（文書の {@code data-orbit} と同じ）。回したドラッグの後の {@code click} は物へ届かない。 */
    void setOrbitControls(boolean enabled);

    // ---------------------------------------------------------------- 時刻と当たり

    /**
     * フレームごとに {@code callback} を呼び続ける（{@code null} でやめる）。時刻はビューの時計のミリ秒で、文書の
     * {@code requestAnimationFrame} と同じ拍で動く。場面が終わると止まる。
     */
    void setAnimationLoop(@Nullable FrameRequestCallback callback);

    /**
     * 文書の点（左上が原点の CSS px）にある、いちばん手前の物。2D の要素が上に重なっていれば {@code null}（イベントの当たりと同じ）。
     */
    @Nullable
    Intersection pick(double x, double y);

    Raycaster createRaycaster();
}
