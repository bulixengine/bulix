package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.math.Ray;
import io.github.bulixengine.api.scene3d.math.Vector3;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** ワールドのレイで物を選ぶ道具（{@link Scene#createRaycaster}。使い回せる）。三角形の表裏は問わない。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Raycaster {

    /** レイを始点と向きで決める（向きの長さは問わない）。 */
    Raycaster set(Vector3 origin, Vector3 direction);

    /**
     * 窓 {@code viewport} のカメラから、窓の中の点を通るレイにする。{@code (x, y)} は左下が (-1, -1)・右上が (1, 1)。
     *
     * @throws IllegalArgumentException この場面を映していない窓
     * @throws IllegalStateException    窓の要素がまだ配置されていない
     */
    Raycaster setFromCamera(Viewport3D viewport, double x, double y);

    /** 今のレイを写す（{@link #setFromCamera} の後に、窓の点の下の地面の位置を {@link Ray#intersectPlane} で求める、など）。 */
    Ray getRay(Ray target);

    /** この距離より近い所には当てない（初めは 0）。 */
    Raycaster setNear(double near);

    /** この距離より遠い物には当てない（初めは限りなし）。 */
    Raycaster setFar(double far);

    /** {@code root} とその子孫に当たった所（物ごとに最も近い 1 点。近い順）。場面を渡せば全ての物。 */
    List<Intersection> intersect(SceneNode root);

    /** {@code root} とその子孫への最も近い当たり（無ければ {@code null}）。{@link #intersect} の最初と同じ所を、残りを調べずに返す。 */
    @Nullable
    Intersection intersectFirst(SceneNode root);

    /** {@code root} とその子孫のどれかに当たるか（1 つ見つけたら打ち切る。見通しを毎フレーム確かめるときに）。 */
    boolean intersectsAny(SceneNode root);
}
