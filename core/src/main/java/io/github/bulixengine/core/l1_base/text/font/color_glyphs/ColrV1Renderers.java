package io.github.bulixengine.core.l1_base.text.font.color_glyphs;

import java.util.ServiceLoader;

/** {@link ColrV1Renderer} の実装の置き場（{@code ServiceLoader} で見つけた最初のもの。無ければ null）。 */
public final class ColrV1Renderers {
    private ColrV1Renderers() {}

    private static final ColrV1Renderer RENDERER = load();

    private static ColrV1Renderer load() {
        for (ColrV1Renderer r : ServiceLoader.load(ColrV1Renderer.class, ColrV1Renderer.class.getClassLoader())) return r;
        return null;
    }

    /** 実装があれば描く（{@link ColrV1Renderer#render}）。実装が無いときは null。 */
    public static ColrV1Renderer.Result render(ColrV1Renderer.Face owner, int glyphIndex, float pixelSize, int foregroundArgb) {
        return RENDERER == null ? null : RENDERER.render(owner, glyphIndex, pixelSize, foregroundArgb);
    }
}
