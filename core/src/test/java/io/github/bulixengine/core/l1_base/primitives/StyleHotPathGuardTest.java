package io.github.bulixengine.core.l1_base.primitives;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** エンジン再設計 Milestone 2 の番人（機械的ゲート）。コメント行は数えない。 */
class StyleHotPathGuardTest {

    private static final Path MAIN = Path.of("core/src/main/java/io/github/bulixengine");

    private static int countCode(String relative, String needle) throws IOException {
        int n = 0;
        for (String line : Files.readString(MAIN.resolve(relative)).split("\n")) {
            String t = line.trim();
            if (t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")) continue;
            if (t.contains(needle)) n++;
        }
        return n;
    }

    @Test
    void noStringFormatInStyleResolverOrValueComputer() throws IOException {
        assertEquals(0, countCode("core/l2_document/css/StyleResolver.java", "String.format"));
        assertEquals(0, countCode("core/l2_document/css/computed_style/ValueComputer.java", "String.format"));
        assertEquals(0, countCode("core/l2_document/css/animation/ValueInterpolator.java", "String.format"));
        assertEquals(0, countCode("core/l2_document/css/animation/MotionValue.java", "String.format"));
        assertEquals(0, countCode("core/l2_document/css/property_values/color/ColorParser.java", "String.format"));
        assertEquals(0, countCode("core/l2_document/css/stylesheet/named_definitions/CustomPropertyRegistration.java", "String.format"));
    }

    @Test
    void computedStyleHasNoArraysCopyOf() throws IOException {
        assertEquals(0, countCode("core/l2_document/css/computed_style/ComputedStyle.java", "Arrays.copyOf"));
    }

    @Test
    void styleResolverDoesNotScanAllRulesForInteractivity() throws IOException {
        String resolver = Files.readString(RatchetSupport.source("StyleResolver"));
        int at = resolver.indexOf("public static boolean hasInteractiveRules");
        assertTrue(at > 0);
        String body = resolver.substring(at, resolver.indexOf("}", at));
        assertFalse(body.contains("sheet.rules"), "hasInteractiveRules が全規則を走査している");
        assertTrue(body.contains("StyleStateAutomaton"));
    }
}
