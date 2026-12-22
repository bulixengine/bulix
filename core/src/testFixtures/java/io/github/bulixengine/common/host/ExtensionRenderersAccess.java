package io.github.bulixengine.common.host;

import io.github.bulixengine.core.dom.element.CustomElementPainter;
import io.github.bulixengine.extension.ElementRenderer;
import io.github.bulixengine.extension.IntrinsicSizer;

/** 他のパッケージの試験（GL）が拡張の描き手を内部の口へ写すための入口。 */
public final class ExtensionRenderersAccess {
    private ExtensionRenderersAccess() {}

    public static CustomElementPainter painter(ExtensionRenderers renderers, IntrinsicSizer sizer, ElementRenderer renderer) {
        return renderers.painter("test", sizer, renderer);
    }
}
