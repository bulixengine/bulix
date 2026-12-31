package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** BX-107 第 3 段: {@code ch} / {@code ex} の測定に使う書体の解決は面ごとの文脈にあり、差し込んだ面だけが測る。 */
class GlyphUnitsContextTest {
    @Test
    void onlyTheContextWithAResolverMeasuresGlyphUnits() {
        FontResolver fonts = family -> null;
        EngineContext with = new EngineContext();
        with.updateHost(h -> h.base(b -> b.withGlyphFontResolver(fonts)));
        EngineContext without = new EngineContext();
        EngineContext.runWith(with, () -> assertNotNull(GlyphUnits.of(Map.of(), Map.of(), 16)));
        EngineContext.runWith(without, () -> assertNull(GlyphUnits.of(Map.of(), Map.of(), 16)));
        assertNull(GlyphUnits.of(Map.of(), Map.of(), 16), "global は差し込まれていない");
    }
}
