package com.nishiyu.enderframelib.api;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * :core の公開 API（{@code api/} と、宣言の表から生成する型付き API）が実装（core・common ほか）に依存しないことを守る番人。
 * 以前は MOD の {@code ApiBoundaryTest} が MOD と :core の api を 1 つにして見ていた（M6a-2 で :core の側をここへ移した。MOD の api は
 * MOD の {@code ApiBoundaryTest} が見る）。下流は api だけを見てビルドするので、ここが漏れると内部の変更が全て破壊的変更になる。
 */
class CoreApiBoundaryTest {
    private static final List<Path> API_ROOTS = List.of(Path.of("core/src/main/java/com/nishiyu/enderframelib/api"),
            Path.of("core/build/generated/sources/css/java/main/com/nishiyu/enderframelib/api"));

    /** api/ から参照してはいけないパッケージ（import でも完全修飾名でも禁止）。 */
    private static final String[] FORBIDDEN = {
            "com.nishiyu.enderframelib.server.",
            "com.nishiyu.enderframelib.client.",
            "com.nishiyu.enderframelib.common.",
            "com.nishiyu.enderframelib.network.",
            "com.nishiyu.enderframelib.core.",
    };

    @Test
    void apiDoesNotDependOnImplementation() throws IOException {
        List<String> violations = new ArrayList<>();
        int files = 0;
        for (Path root : API_ROOTS) {
            assertTrue(Files.isDirectory(root), "api の木が無い（作業ディレクトリはリポジトリ直下か。生成物は compileJava の前に作る）: " + root);
            List<Path> all;
            try (Stream<Path> w = Files.walk(root)) {
                all = w.filter(Files::isRegularFile).filter(p -> p.toString().endsWith(".java")).toList();
            }
            for (Path path : all) {
                files++;
                // Javadoc は実装クラスに言及して良い（下流に「ここが基底クラス」と伝える必要がある）
                String content = stripComments(Files.readString(path));
                for (String forbidden : FORBIDDEN) if (content.contains(forbidden)) violations.add(path.getFileName() + " → " + forbidden);
            }
        }
        assertTrue(files > 50, "走査した api のファイルが少なすぎる: " + files);
        if (!violations.isEmpty()) {
            fail("【API 境界違反】 api/ が実装パッケージに依存しています:\n  " + String.join("\n  ", violations)
                    + "\napi 側にインターフェースを定義し、実装から注入してください。");
        }
    }

    /** ブロックコメントと行コメントを落とす（文字列リテラル中の "//" は対象外でも実害が無い）。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }
}
