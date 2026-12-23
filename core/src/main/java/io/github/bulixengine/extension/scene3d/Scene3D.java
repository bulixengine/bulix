package io.github.bulixengine.extension.scene3d;

import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}）のサービス。拡張を入れたビューで
 * {@code view.extensions().require(Scene3D.class)} から引く。拡張を入れないビューの {@code <scene-3d>} は名前の知られていない要素で、
 * 3D の世界を作らない。
 *
 * <pre>{@code
 * Scene scene = view.extensions().require(Scene3D.class).scene("view").orElseThrow();
 * Mesh cube = scene.createMesh(scene.createBoxGeometry(1, 1, 1), scene.createMaterial().setColor(0x2299ff));
 * scene.add(cube);
 * scene.setAnimationLoop(time -> cube.setRotation(0, time / 1000, 0));
 * cube.addEventListener("click", e -> cube.getMaterial().setColor(0xff8800));
 * }</pre>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Scene3D {

    /**
     * 文書の {@code <scene-3d id="…">} の場面（論理の側だけ。{@code view.post} の中）。その id の 3D ビューポートが無ければ空。同じ要素には
     * いつも同じ場面を返す。文書に書いた子要素（{@code <mesh-3d>} など）と、ここから足した物は同じ場面に同居する。
     *
     * @throws IllegalStateException 論理の側の外から呼んだ・拡張を入れたビューを作り終える前
     */
    Optional<Scene> scene(String elementId);
}
