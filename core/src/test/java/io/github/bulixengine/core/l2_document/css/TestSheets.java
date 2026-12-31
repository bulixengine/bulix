package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.CssParser.MediaEnvironment;
import io.github.bulixengine.core.l2_document.css.StyleSheet.CascadeOrigin;
import java.util.function.Function;

/** 試験のシート: CSS を 1 枚ずつ解析して重ねる（文書のシートと同じ {@link SheetAssembly}）。 */
final class TestSheets {

    private TestSheets() {}

    /** オリジン {@code lower} の CSS の上に、作者の CSS を重ねたシート。 */
    static StyleSheet over(CascadeOrigin lower, String lowerCss, String authorCss) {
        return new SheetAssembly(MediaEnvironment.of(800, 0), null)
                .add(CssParser.sheet(lowerCss, null, lower), null, -1)
                .add(CssParser.sheet(authorCss, null, CascadeOrigin.AUTHOR), null, 0).build();
    }

    /** 作者の CSS 1 枚。{@code @import} の CSS は {@code files} から読む。 */
    static StyleSheet importing(String css, MediaEnvironment env, Function<String, String> files) {
        return assembly(env, files).add(CssParser.sheet(css, null, CascadeOrigin.AUTHOR), null, 0).build();
    }

    /** {@code @import} の CSS を {@code files} から読む、空の組み立て。 */
    static SheetAssembly assembly(MediaEnvironment env, Function<String, String> files) {
        return new SheetAssembly(env, files);
    }
}
