package io.github.bulixengine.api.scene3d;

import io.github.bulixengine.api.scene3d.material.BufferGeometry;
import io.github.bulixengine.api.scene3d.material.Material;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 形（{@link BufferGeometry}）と材質（{@link Material}）を持つ物。同じ形と材質は何個の物で使ってもよい（まとめて描く）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Mesh extends Object3D {

    /** 形（捨てた形なら {@code null}）。 */
    @Nullable
    BufferGeometry getGeometry();

    /** @throws IllegalStateException 位置の無い形 */
    void setGeometry(BufferGeometry geometry);

    /** 材質（捨てた材質なら {@code null}）。書き換えると、同じ材質を使う全ての物に効く。 */
    @Nullable
    Material getMaterial();

    void setMaterial(Material material);

    /** 影を落とすか（初めは真。{@link io.github.bulixengine.api.scene3d.light.DirectionalLight#setCastShadow DirectionalLight#setCastShadow} したライトがあるときだけ効く。透ける材質の物は落とさない）。 */
    boolean isCastShadow();

    void setCastShadow(boolean cast);

    /** 影を受けるか（初めは真）。 */
    boolean isReceiveShadow();

    void setReceiveShadow(boolean receive);
}
