package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/** 形（{@link BufferGeometry}）と材質（{@link Material}）を持つ物。同じ形と材質は何個の物で使ってもよい（まとめて描く）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Mesh extends Object3D {

    BufferGeometry getGeometry();

    /** @throws IllegalStateException 文書の要素の物（形は属性が決める）・位置の無い形 */
    void setGeometry(BufferGeometry geometry);

    /** 材質。書き換えると、同じ材質を使う全ての物に効く。 */
    Material getMaterial();

    void setMaterial(Material material);
}
