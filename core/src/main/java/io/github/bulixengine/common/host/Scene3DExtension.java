package io.github.bulixengine.common.host;

import io.github.bulixengine.core.dom.element.Scene3DElement;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.ExtensionContext;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Scene3DController;
import java.util.Optional;
import java.util.function.Function;

/**
 * 公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}。M6f-5C）: ビューの語彙へ {@code <scene-3d>} の定義（{@link Scene3DElement}）を入れ、
 * サービス {@link Scene3D} を置く。3D の世界・描画・当たりの仕組みはエンジンの中にあり、定義を持つ要素（役割 {@code SCENE}）だけに働く。
 * 定義は公開の口（{@code ElementSpec}）で書けない役割（押下を自分で受け、描画器が 3D の世界を引く）なので、エンジンの登録の口から入れる。
 */
public final class Scene3DExtension implements Extension {
    private final Service service = new Service();

    @Override
    public void install(ExtensionContext ctx) {
        if (!(ctx instanceof ExtensionInstaller.BuiltIn builtIn)) throw new IllegalStateException("公式の 3D 拡張はエンジンの拡張の登録からだけ入れる");
        builtIn.defineBuiltIn(Scene3DElement.NAME, Scene3DElement.DEFINITION);
        ctx.services().provide(Scene3D.class, service);
    }

    /** 入れた結果に公式の 3D 拡張のサービスがあれば、ビューの引き口 {@code controllers} へ結ぶ（ビューを作るときに 1 度）。 */
    static void bind(ExtensionInstaller.Installed installed, Function<String, Optional<Scene3DController>> controllers) {
        if (installed.services().get(Scene3D.class) instanceof Service s) s.controllers = controllers;
    }

    /** サービスの実体（ビューを作り終えたら結ぶ）。 */
    private static final class Service implements Scene3D {
        volatile Function<String, Optional<Scene3DController>> controllers;

        @Override
        public Optional<Scene3DController> controller(String elementId) {
            Function<String, Optional<Scene3DController>> c = controllers;
            if (c == null) throw new IllegalStateException("Scene3D はビューを作り終えてから使う");
            return c.apply(elementId);
        }
    }
}
