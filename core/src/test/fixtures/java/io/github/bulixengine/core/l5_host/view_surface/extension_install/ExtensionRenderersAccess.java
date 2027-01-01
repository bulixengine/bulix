package io.github.bulixengine.core.l5_host.view_surface.extension_install;

import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.spi.element.ElementRenderer;
import io.github.bulixengine.spi.element.IntrinsicSizer;

/** 他のパッケージの試験（GL）が拡張の描き手を内部の口へ写すための入口。 */
public final class ExtensionRenderersAccess {
    private ExtensionRenderersAccess() {}

    public static CustomElementPainter painter(ExtensionRenderers renderers, IntrinsicSizer sizer, ElementRenderer renderer) {
        return renderers.painter("test", sizer, renderer);
    }
}
