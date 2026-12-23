package io.github.bulixengine.extension.scene3d;

import io.github.bulixengine.web.Element;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}）のサービス。拡張を入れたビューで
 * {@code view.extensions().require(Scene3D.class)} から引く。世界は Java で作り（{@link Scene}）、HTML はそれを映す窓 {@code <viewport-3d>} の置き場所
 * だけを決める（{@link Viewport3D}）。拡張を入れないビューの {@code <viewport-3d>} は名前の知られていない要素で、3D の世界を作らない。
 *
 * <pre>{@code
 * Scene3D scene3d = view.extensions().require(Scene3D.class);
 * Scene scene = scene3d.createScene();
 * Mesh cube = scene.createMesh(scene.createBoxGeometry(1, 1, 1), scene.createMaterial().setColor(0x2299ff));
 * scene.add(cube);
 * scene3d.viewport("view").orElseThrow().setScene(scene);   // <viewport-3d id="view"></viewport-3d>
 * scene.setAnimationLoop(time -> cube.setRotation(0, time / 1000, 0));
 * cube.addEventListener("click", e -> cube.getMaterial().setColor(0xff8800));
 * }</pre>
 *
 * <p>どのメソッドも論理の側だけから（{@code view.post} の中で）使う。外から呼ぶ・拡張を入れたビューを作り終える前に呼ぶと
 * {@link IllegalStateException}。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Scene3D {

    /**
     * 空の場面を作る。窓に映す（{@link Viewport3D#setScene}）まで描かれない。
     */
    Scene createScene();

    /** 文書の {@code <viewport-3d id="…">} の窓。その id の窓の要素が無ければ空。同じ要素にはいつも同じ窓を返す（文書から外して戻しても）。 */
    Optional<Viewport3D> viewport(String elementId);

    /**
     * まだ文書に入っていない {@code <viewport-3d>} を作り、その窓を返す（{@link Viewport3D#getElement} を好きな所へ足す）。
     */
    Viewport3D createViewport();

    /** {@link #createViewport} の要素を {@code container} の最後の子に足す。 */
    Viewport3D mount(Element container);
}
