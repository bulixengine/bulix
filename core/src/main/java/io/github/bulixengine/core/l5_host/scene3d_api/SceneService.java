package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l2_document.dom.element_definitions.Scene3DElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.Scene3D;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/** 1 つのビューの {@link Scene3D}: 世界を作り、文書の要素から窓を引く。状態は持たない（世界と窓の対応は {@code Scene3DWorlds}）。 */
public final class SceneService implements Scene3D {
    private final EngineView ui;
    /** 論理の側から呼ばれたかを確かめる（引数は断るときに言う操作の名前）。 */
    private final Consumer<String> logic;

    public SceneService(EngineView ui, Consumer<String> logic) {
        this.ui = ui;
        this.logic = logic;
    }

    private Document document(String what) {
        logic.accept(what);
        Document d = ui.domDocument();
        if (d == null) throw new IllegalStateException("文書を入れてから呼ぶ: " + what);
        return d;
    }

    @Override public Scene createScene() { return new SceneImpl(ui, document("Scene3D#createScene")); }

    @Override
    public Optional<Viewport3D> viewport(String elementId) {
        logic.accept("Scene3D#viewport");
        SceneViewport v = elementId == null ? null : ui.scene3d().viewport(ui.findNode(elementId));
        return v == null ? Optional.empty() : Optional.of(ViewportImpl.of(ui, v));
    }

    @Override
    public Viewport3D createViewport() {
        Element e = document("Scene3D#createViewport").createElement(Scene3DElement.NAME);
        return ViewportImpl.of(ui, ui.scene3d().viewport((HtmlNode) e));
    }

    @Override
    public Viewport3D mount(Element container) {
        Objects.requireNonNull(container, "container");
        Viewport3D v = createViewport();
        container.appendChild(v.getElement());
        return v;
    }
}
