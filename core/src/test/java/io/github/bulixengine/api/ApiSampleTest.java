package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.dom.node.ElementRegistry;
import io.github.bulixengine.core.dom.element.ReplacedContent;
import io.github.bulixengine.sample.SampleElements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A9: {@code api} だけをコンパイル依存にした外部の利用者のサンプル（{@code core/src/apiSample}）。
 * ソースが内部のパッケージを参照しないこと・そのまま SOFTWARE で描けること・利用者の宣言が台帳に載ることを固定する。
 */
class ApiSampleTest {

    @Test
    void sampleSourcesReferenceOnlyTheJdkAndThePublicApi() throws IOException {
        Path root = Path.of("core/src/apiSample/java");
        if (!Files.isDirectory(root)) root = Path.of("src/apiSample/java");
        List<String> offenders = new ArrayList<>();
        int files = 0;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".java"))::iterator) {
                files++;
                for (String line : Files.readAllLines(p)) {
                    String t = line.trim();
                    if (t.startsWith("import ")) {
                        String name = t.substring("import ".length()).replace("static ", "");
                        boolean ok = name.startsWith("java.") || PublicFaces.isPublic(name); // 公開の面（api と M6f-2 からの host・web ほか）
                        if (!ok) offenders.add(p.getFileName() + ": " + t);
                    }
                    if (!t.startsWith("*") && !t.startsWith("//") && !t.startsWith("import ")
                            && (t.contains("bulixengine.core.") || t.contains("bulixengine.common."))) {
                        offenders.add(p.getFileName() + ": " + t);
                    }
                }
            }
        }
        assertTrue(files > 0, "サンプルのソースが無い");
        assertEquals(List.of(), offenders, "サンプルは公開の面と JDK だけを参照する");
    }

    @Test
    void sampleTagRendersWithTheCustomColorOnTheSoftwareBackend() {
        int w = 60;
        int[] px = SampleElements.renderBadge("#ff0000", w, 40);
        assertEquals(0xFFFF0000, px[10 * w + 10], "展開された箱が描かれる");
        assertEquals(0xFFFFFFFF, px[35 * w + 50], "箱の外は背景");
        int[] blue = SampleElements.renderBadge("#0000ff", w, 40);
        assertEquals(0xFF0000FF, blue[10 * w + 10]);
    }

    @Test
    void sampleReplacedElementIsRegisteredFromTheServiceFile() {
        assertTrue((ElementRegistry.of("x-avatar", null).replaced() == ReplacedContent.HOST_IMAGE));
        assertEquals("avatar:bob", ElementRegistry.of("x-avatar", null).host().resolveSrc(java.util.Map.of("user", "bob"), ""));
        assertFalse((ElementRegistry.of("x-avatar", null).replaced() == ReplacedContent.HOST_SCENE));
    }
}
