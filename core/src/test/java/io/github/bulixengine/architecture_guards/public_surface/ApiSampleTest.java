package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.sample.SampleExtension;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * BX-103・BX-363A: 公開の面だけをコンパイル依存にした外部の利用者のサンプル（{@code core/src/apiSample}）。ソースが内部のパッケージを参照しないこと・
 * そのまま SOFTWARE で描けること・拡張は明示して入れたビューにだけ効くことを固定する。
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
                        boolean ok = name.startsWith("java.") || PublicFaces.isPublic(name); // 公開の面（api と BX-360 からの host・web ほか）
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
        int[] px = SampleExtension.renderBadge("#ff0000", w, 40);
        assertEquals(0xFFFF0000, px[10 * w + 10], "展開された箱が描かれる");
        assertEquals(0xFFFFFFFF, px[35 * w + 50], "箱の外は背景");
        int[] blue = SampleExtension.renderBadge("#0000ff", w, 40);
        assertEquals(0xFF0000FF, blue[10 * w + 10]);
    }

    @Test
    void sampleExtensionIsExplicitAndOwnsItsServiceAndBehaviour() {
        String html = "<x-avatar user='bob' data-sample-count='1'></x-avatar><p data-sample-count='1'></p>";
        try (View plain = BulixEngine.html(html).size(40, 40).build()) {
            plain.frame(0, true);
            assertTrue(plain.extensions().find(SampleExtension.Counter.class).isEmpty(), "クラスパスにあるだけでは入らない");
        }
        try (View v = BulixEngine.html(html).size(40, 40).extension(new SampleExtension()).build()) {
            v.frame(0, true);
            assertEquals(2, v.extensions().require(SampleExtension.Counter.class).connected(), "data-sample-count の要素ごとに振る舞いがつながる");
        }
    }

    @Test
    void sampleSchemeResolvesTheAvatarElementAndPlainImages() {
        String html = "<html><body style='margin:0'><x-avatar user='bob' style='display:block'></x-avatar>"
                + "<img src='avatar:al' style='display:block'></body></html>";
        try (View v = BulixEngine.html(html).size(40, 40).clearColor(0xFFFFFFFF).extension(new SampleExtension()).build()) {
            v.frame(0, true);
            assertEquals(0xFF1565C0, v.pixels()[8 * 40 + 8], "x-avatar の参照先 avatar:bob を拡張のスキームが解く");
            assertEquals(0xFF2E7D32, v.pixels()[24 * 40 + 8], "<img src=avatar:al> も同じ口");
        }
        try (View plain = BulixEngine.html(html).size(40, 40).clearColor(0xFFFFFFFF).build()) {
            plain.frame(0, true);
            assertEquals(0xFFFFFFFF, plain.pixels()[24 * 40 + 8], "拡張の無いビューでは avatar: は何も引かない");
        }
    }
}
