package io.github.bulixengine.core.l2_document.css;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Milestone 2: 添字定数（{@code CssPropertyIndex}）は {@code ComputedStyle} → {@code PropertyRegistry} の初期化に依存するので、
 * それらを経由して初期化される側の静的な添字表が、途中の 0 のまま固まらないこと（最初に触るクラスを変えた別 JVM で確かめる）。
 */
class IdInitOrderTest {
    private static final List<String> FIRST_TOUCH = List.of(
            "io.github.bulixengine.core.l2_document.css.syntax.CssPropertyIndex",
            "io.github.bulixengine.core.l2_document.css.style.ComputedStyle",
            "io.github.bulixengine.core.l2_document.css.property.PropertyRegistry",
            "io.github.bulixengine.core.l2_document.css.value.calc.LengthResolver",
            "io.github.bulixengine.core.l2_document.css.style.ValueComputer",
            "io.github.bulixengine.core.l2_document.css.style.StyleFacts",
            "io.github.bulixengine.core.l2_document.css.style.Shorthands",
            "io.github.bulixengine.core.l2_document.css.style.StyleTable",
            "io.github.bulixengine.core.l4_paint.item.BoxDecorationPainter",
            "io.github.bulixengine.core.l4_paint.walk.SceneTraversal");

    @Test
    void idTablesAreCorrectWhicheverClassIsTouchedFirst() throws Exception {
        String java = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
        for (String first : FIRST_TOUCH) {
            Process p = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                    "io.github.bulixengine.core.l2_document.css.property.IdInitOrderMain", first).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes());
            assertEquals(0, p.waitFor(), "最初に " + first + " を触ると添字表が壊れる:\n" + out);
        }
    }
}
