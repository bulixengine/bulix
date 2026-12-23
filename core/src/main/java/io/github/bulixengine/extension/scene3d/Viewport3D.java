package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.web.Element;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 3D の場面を映す窓: 文書の {@code <viewport-3d>} 1 つ（{@link Scene3D#viewport}・{@link Scene3D#createViewport}）。どこに・どの大きさで映すかは
 * HTML と CSS が決め（{@code width}・{@code height} が無ければ 300 × 150 CSS px）、何をどのカメラで映すかはここで決める。
 *
 * <p>同じ場面を何枚の窓で映してもよく、カメラ・操作・仕上げ（ブルームほか）は窓ごとに持つ。要素が文書から外れている間は描かれず入力も届かないが、
 * 設定は残り、要素を戻すとそのまま続く。場面は窓を外しても終わらない。文書につながっていない窓にも設定できる。論理の側だけから使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Viewport3D {

    /** 窓の要素（{@code <viewport-3d>}）。 */
    Element getElement();

    // ---------------------------------------------------------------- 映すもの

    /** 映している場面（無い・場面が終わったなら {@code null}）。 */
    @Nullable
    Scene getScene();

    /**
     * 映す場面を選ぶ（{@code null} なら何も映さない）。別の場面に替えると、カメラは窓のカメラへ戻る。
     *
     * @throws IllegalArgumentException 別のビューの場面
     * @throws IllegalStateException    終わった場面
     */
    void setScene(@Nullable Scene scene);

    /** 写しているカメラ（選んでいない・捨てたカメラなら {@code null}）。 */
    @Nullable
    Camera getCamera();

    /**
     * カメラを選ぶ（場面に付けていなくてもよい）。{@code null} なら窓が自分で持つカメラ（(0, 0, 5) から原点を見る、縦の画角 45 度の透視投影）へ戻す。
     *
     * @throws IllegalArgumentException 映している場面のカメラでない
     */
    void setCamera(@Nullable Camera camera);

    // ---------------------------------------------------------------- 仕上げ

    /** 1 画素の標本の数（縁を滑らかにする。初めは 1。GPU で描くときだけで、装置の上限に収める）。 */
    void setSampleCount(int samples);

    /** 光のにじみ（ブルーム）。{@code threshold} より明るい所を {@code radius}（画素）にぼかし、{@code intensity} 倍で足す。 */
    void setBloom(double threshold, double intensity, double radius);

    /** 光のにじみをやめる。 */
    void clearBloom();

    /** 明るさを画面の色へ収める方法（初めは {@link ToneMapping#NONE}。ブルームのある窓だけ {@link ToneMapping#ACES}）。 */
    void setToneMapping(ToneMapping toneMapping);

    /** 画面の色へ収める前に掛ける倍率（初めは 1。背景にも掛かる）。 */
    void setToneMappingExposure(double exposure);

    // ---------------------------------------------------------------- 入力

    /** ドラッグでカメラを回し、ホイールで寄せるか。回したドラッグの後の {@code click} は物へ届かない。 */
    void setOrbitControls(boolean enabled);

    /**
     * 文書の点（左上が原点の CSS px）にある、この窓でいちばん手前の物。点が窓の外・2D の要素や板が上に重なっていれば {@code null}（イベントの当たりと同じ）。
     */
    @Nullable
    Intersection pick(double x, double y);
}
