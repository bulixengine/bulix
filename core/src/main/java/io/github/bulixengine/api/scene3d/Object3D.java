package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.animation.AnimationClip;
import io.github.bulixengine.api.scene3d.math.Box3;
import io.github.bulixengine.api.scene3d.math.Matrix4;
import io.github.bulixengine.api.scene3d.math.Quaternion;
import io.github.bulixengine.api.scene3d.math.Vector3;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 場面の物（位置・回転・拡大と親子を持つ）。{@link Scene} の {@code create…} で作り、{@link SceneNode#add} で場面に付けるまでは描かれない。
 * glTF の節も同じ物として見える。
 *
 * <p>角度はラジアン、座標は親から見た値（右手系。+Y が上）。読み口は値を渡した入れ物へ写して返す（入れ物を書き換えても物は変わらない）。
 * 捨てた物（{@link #dispose}・場面の終わり）を使うと {@link IllegalStateException}。論理の側だけから使う。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Object3D extends SceneNode {

    /** 属する場面（付いていなくても、作った場面）。 */
    Scene getScene();

    /** 親（場面に付いていなければ {@code null}）。 */
    @Nullable
    SceneNode getParent();

    /** 親から外す（{@link SceneNode#remove} と同じ）。付いていなければ何もしない。 */
    void removeFromParent();

    /**
     * この物と子孫を捨てる。
     */
    void dispose();

    /** 捨てたか。 */
    boolean isDisposed();

    /** 名前（glTF なら節の名前。無ければ空文字）。 */
    String getName();

    void setName(String name);

    /** 読み込んだモデルの動き（glTF の根の物だけが持つ。無ければ空）。{@link Scene#createAnimationMixer} で再生する。 */
    List<AnimationClip> getAnimations();

    /** 自分の可視の設定。親が隠れていれば、真でも描かれない。 */
    boolean isVisible();

    /** 隠すと、子孫も描かれず当たらない。 */
    void setVisible(boolean visible);

    Vector3 getPosition(Vector3 target);

    void setPosition(double x, double y, double z);

    void setPosition(Vector3 position);

    /** 自分の軸の向きへ動かす（拡大は掛けない）。 */
    void translate(double x, double y, double z);

    Quaternion getQuaternion(Quaternion target);

    void setQuaternion(Quaternion rotation);

    /** 親の X・Y・Z の軸のまわりに、この順で回した向きにする。 */
    void setRotation(double x, double y, double z);

    /** 今の向きから、自分の X 軸のまわりに回す。 */
    void rotateX(double angle);

    /** 今の向きから、自分の Y 軸のまわりに回す。 */
    void rotateY(double angle);

    /** 今の向きから、自分の Z 軸のまわりに回す。 */
    void rotateZ(double angle);

    Vector3 getScale(Vector3 target);

    void setScale(double x, double y, double z);

    void setScale(double scale);

    /** ワールドの点へ向ける（カメラとライトは -Z、ほかの物は +Z を向ける。上は +Y）。 */
    void lookAt(double x, double y, double z);

    void lookAt(Vector3 point);

    /** ワールドの位置（今の親子と姿勢から）。 */
    Vector3 getWorldPosition(Vector3 target);

    /** ワールドの行列（今の親子と姿勢から）。 */
    Matrix4 getWorldMatrix(Matrix4 target);

    /** 向いている方のワールドの向き（長さ 1。{@link #lookAt} が向ける軸: カメラとライトは -Z、ほかの物は +Z）。 */
    Vector3 getWorldDirection(Vector3 target);

    /** 自分の座標の点 {@code point} を、ワールドの座標に書き換えて返す。 */
    Vector3 localToWorld(Vector3 point);

    /**
     * ワールドの点 {@code point} を、自分の座標に書き換えて返す。
     *
     * @throws ArithmeticException 自分か祖先の拡大が 0 で、戻せない
     */
    Vector3 worldToLocal(Vector3 point);

    /** この物と子孫の形が入るワールドの箱（隠した物も含む。形が 1 つも無ければ空の箱）。回した物の箱は、形より少し大きいことがある。 */
    Box3 getBoundingBox(Box3 target);
}
