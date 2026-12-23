package io.github.bulixengine.extension.scene3d;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** 骨組み（{@link SkinnedMesh} を動かす骨の列）。骨はふつうの物で、動かすと形の頂点が付いてくる。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Skeleton {

    /** 骨（頂点の {@code skinIndex} の番号の順。捨てた骨は {@code null}）。 */
    List<Object3D> getBones();
}
