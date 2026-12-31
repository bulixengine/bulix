package io.github.bulixengine.core.l5_host.view_surface.extension_install;

import io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.ExtensionContext;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.web.Element;
import java.util.Optional;

/**
 * 公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}。BX-363C）: ビューの語彙へ {@code <viewport-3d>} の定義（{@link Scene3DElement}）を入れ、
 * サービス {@link Scene3D} を置く。3D の世界・描画・当たりの仕組みはエンジンの中にあり、定義を持つ要素（役割 {@code SCENE}）だけに働く。
 * 定義は公開の口（{@code ElementSpec}）で書けない役割（押下を自分で受け、描画器が 3D の世界を引く）なので、エンジンの登録の口から入れる。
 */
public final class Scene3DExtension implements Extension {
    @Override
    public void install(ExtensionContext ctx) {
        if (!(ctx instanceof ExtensionInstaller.BuiltIn builtIn)) throw new IllegalStateException("公式の 3D 拡張はエンジンの拡張の登録からだけ入れる");
        builtIn.defineBuiltIn(Scene3DElement.NAME, Scene3DElement.DEFINITION);
        builtIn.defineBuiltIn(Scene3DElement.PANEL_NAME, Scene3DElement.PANEL);
        ctx.services().provide(Scene3D.class, new Service()); // 1 つの拡張を何枚のビューへ入れても、サービスはビューごと
    }

    /** 入れた結果に公式の 3D 拡張のサービスがあれば、ビューの実体 {@code view} へ結ぶ（ビューを作るときに 1 度）。 */
    public static void bind(io.github.bulixengine.host.ViewExtensions installed, Scene3D view) {
        if (installed.find(Scene3D.class).orElse(null) instanceof Service s) s.view = view;
    }

    /** サービスの実体（ビューを作り終えたら結ぶ）。 */
    private static final class Service implements Scene3D {
        volatile Scene3D view;

        private Scene3D view() {
            Scene3D v = view;
            if (v == null) throw new IllegalStateException("Scene3D はビューを作り終えてから使う");
            return v;
        }

        @Override public Scene createScene() { return view().createScene(); }

        @Override public Optional<Viewport3D> viewport(String elementId) { return view().viewport(elementId); }

        @Override public Viewport3D createViewport() { return view().createViewport(); }

        @Override public Viewport3D mount(Element container) { return view().mount(container); }
    }
}
