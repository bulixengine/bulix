package io.github.bulixengine.architecture_guards.public_surface;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.architecture_guards.code_shape.EngineNameRatchetTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * :core の公開 API（{@code api/} と BX-359 で決めた面のパッケージ、宣言の表から生成する型付き API）が実装（core ほか）に
 * 依存しないことを守る番人（ソースの字句。署名の型は {@link PublicApiLeakTest} が反射で、本体の参照はクラスファイルで見る）。
 * 以前は MOD の {@code ApiBoundaryTest} が MOD と :core の api を 1 つにして見ていた（BX-339 で :core の側をここへ移した。MOD の api は
 * MOD の {@code ApiBoundaryTest} が見る）。下流は api だけを見てビルドするので、ここが漏れると内部の変更が全て破壊的変更になる。
 */
class CoreApiBoundaryTest {
    /** 手書きと宣言の表からの生成物のソースの根。その下の公開のパッケージ（{@link PublicFaces#PACKAGES}。BX-359）を全て見る。 */
    private static final List<Path> SOURCE_ROOTS = List.of(ApiSignatureTest.SOURCE_ROOT, ApiSignatureTest.GENERATED_ROOT);

    /** api/ から参照してはいけないパッケージ（import でも完全修飾名でも禁止）。 */
    private static final String[] FORBIDDEN = {
            EngineNameRatchetTest.MOD_NAMESPACE, // MOD
            "io.github.bulixengine.common.",
            "io.github.bulixengine.core.",
            "io.github.bulixengine.api_bridge.", // BX-359 で決めた外へ出さない面（起動用の橋。呼ぶ側と型の組だけ許す）
    };

    @Test
    void apiDoesNotDependOnImplementation() throws IOException {
        List<String> violations = new ArrayList<>();
        int files = 0;
        for (Path source : SOURCE_ROOTS) {
            List<Path> dirs = PublicFaces.existingPackageDirs(source);
            assertFalse(dirs.isEmpty(), "公開のパッケージの木が無い（作業ディレクトリはリポジトリ直下か。生成物は compileJava の前に作る）: " + source);
            List<Path> all = new ArrayList<>();
            for (Path root : dirs) {
                try (Stream<Path> w = Files.walk(root)) {
                    w.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".java")).forEach(all::add);
                }
            }
            for (Path path : all) {
                files++;
                // Javadoc は実装クラスに言及して良い（下流に「ここが基底クラス」と伝える必要がある）
                String content = stripComments(Files.readString(path));
                String rel = source.relativize(path).toString().replace('\\', '/').substring(PublicFaces.ROOT.length());
                for (String forbidden : FORBIDDEN) {
                    if (forbidden.equals(BRIDGE)) violations.addAll(bridgeViolations(rel, content));
                    else if (content.contains(forbidden)) violations.add(path.getFileName() + " → " + forbidden);
                }
            }
        }
        assertTrue(files > 50, "走査した api のファイルが少なすぎる: " + files);
        if (!violations.isEmpty()) {
            fail("【API 境界違反】 api/ が実装パッケージに依存しています:\n  " + String.join("\n  ", violations)
                    + "\napi 側にインターフェースを定義し、実装から注入してください。");
        }
    }

    private static final String BRIDGE = "io.github.bulixengine.api_bridge.";

    /**
     * 起動用の橋のパッケージ {@code api_bridge} の名指し: 呼ぶ側 {@code rel}（{@code api/View.java}）に {@link PublicApiLeakTest#BRIDGE_REFERENCES}
     * が許した最上位の型だけを通す（BX-367D。パッケージ全体の import {@code api_bridge.*} は許さない）。
     */
    static List<String> bridgeViolations(String rel, String content) {
        List<String> out = new ArrayList<>();
        java.util.Set<String> allowed = PublicApiLeakTest.BRIDGE_REFERENCES.getOrDefault(rel, java.util.Set.of());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(BRIDGE) + "(\\*|\\w+)").matcher(content);
        while (m.find()) {
            String type = "api_bridge." + m.group(1);
            if (!allowed.contains(type)) out.add(rel + " → " + BRIDGE + m.group(1));
        }
        return out;
    }

    @org.junit.jupiter.api.Test
    void bridgeImportsArePerCallerAndPerType() {
        assertTrue(bridgeViolations("api/View.java", "import io.github.bulixengine.api_bridge.EnginePlatform;").isEmpty());
        assertFalse(bridgeViolations("api/View.java", "import io.github.bulixengine.api_bridge.*;").isEmpty(), "パッケージ全体");
        assertFalse(bridgeViolations("api/View.java", "import io.github.bulixengine.api_bridge.InspectableView;").isEmpty(), "許していない型");
        assertFalse(bridgeViolations("api/dom/Element.java", "import io.github.bulixengine.api_bridge.EnginePlatform;").isEmpty(), "許していない呼ぶ側");
    }

    /** ブロックコメントと行コメントを落とす（文字列リテラル中の "//" は対象外でも実害が無い）。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }
}
