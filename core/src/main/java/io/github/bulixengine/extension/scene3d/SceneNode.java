package io.github.bulixengine.extension.scene3d;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 物を子に持てるもの: 場面（{@link Scene}）と、場面の物（{@link Object3D}）。子の並びとイベントの受け手の口を持つ。
 *
 * <p>イベントは、ポインタの下でいちばん手前の物から親へ、場面へと泡立ち、その後で文書の {@code <scene-3d>} 要素の受け手（と、その祖先）へ
 * 続く。種類は {@code click}・{@code dblclick}・{@code auxclick}・{@code contextmenu}・{@code pointerdown}・{@code pointerup}・
 * {@code pointermove}・{@code wheel} と、泡立たない {@code pointerenter}・{@code pointerleave}（ポインタが動かず物の方が動いたときも、次の
 * フレームで届く）。上に重なった 2D の要素の上では届かない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface SceneNode {

    /**
     * {@code child} を最後の子にする（ほかの所に付いていれば移す）。姿勢は親から見た値なので、見える所は親に合わせて変わる。
     *
     * @throws IllegalArgumentException 別の場面の物・自分か自分の祖先
     * @throws IllegalStateException    文書の要素の物（並びは文書が決める）
     */
    void add(Object3D child);

    /** 子 {@code child} を場面から外す（物は生きたままで、また足せる。もう使わないなら {@link Object3D#dispose}）。子でなければ何もしない。 */
    void remove(Object3D child);

    /** 今の子（足した順。呼んだときの写し）。 */
    List<Object3D> getChildren();

    /** 名前（{@link Object3D#getName}）が {@code name} の子孫（深さ優先で最初のもの。無ければ {@code null}）。 */
    @Nullable
    Object3D getObjectByName(String name);

    /**
     * イベント {@code type} の受け手を足す（同じ受け手を同じ種類へ 2 度は足さない）。
     *
     * @throws IllegalArgumentException 3D の物へは届かない種類（場面では泡立たない {@code pointerenter}・{@code pointerleave} も）
     */
    void addEventListener(String type, Object3DListener listener);

    void removeEventListener(String type, Object3DListener listener);
}
