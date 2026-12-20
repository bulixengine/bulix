package io.github.bulixengine.extension.scene3d;

import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}）のサービス（M6f-5C）。拡張を入れたビューで
 * {@code view.extensions().require(Scene3D.class)} から引く。拡張を入れないビューの {@code <scene-3d>} は名前の知られていない要素で、
 * 3D の世界を作らない。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Scene3D {

    /**
     * 文書の {@code <scene-3d id="…">} を Java から操作する取っ手（論理の側だけ。{@code view.post} の中）。その id の 3D ビューポートが無ければ空。
     * 文書に書いた子要素と、ここから足したノードは同じ世界に同居する。
     *
     * @throws IllegalStateException 論理の側の外から呼んだ・拡張を入れたビューを作り終える前
     */
    Optional<Scene3DController> controller(String elementId);
}
