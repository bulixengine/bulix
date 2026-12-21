package io.github.bulixengine.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * エンジンのモジュール（{@code :core} 系）の試験・道具・ビルドは MOD のファイルを読まない（計画書 M6a-2・決定 DL）。MOD の文書を直しても
 * :core のゴールデンと計測が動かず、MOD の構造の番人は MOD の側（{@code ModHealthRatchetTest}）にある。試験が使う実文書は
 * {@link TestDocuments}、WPT の manifest は testFixtures の資料。逆向き（MOD が :core のファイルを道で読まない）は MOD の側が見る。
 */
class ModIsolationTest {
    static final List<String> ENGINE_MODULES = List.of("core", "core-gl", "core-vulkan", "core-lwjgl", "core-desktop");
    /** 文字の資料と道具（画像・書体・WPT の写しは見ない）。 */
    private static final Set<String> TEXT_EXTENSIONS = Set.of(".java", ".gradle", ".js", ".md", ".txt", ".ps1", ".sh", ".py");
    /** MOD の木を指す道（{@code mod/src}・{@code mod/docs}・{@code mod/build.gradle}）か、MOD のディレクトリを名前で開く形。 */
    static final Pattern MOD_PATH = Pattern.compile("(?<![\\w.-])mod/(src|docs|build\\.gradle)\\b|\\.resolve\\(\"mod\"\\)|Path\\.of\\(\"mod\"");

    @Test
    void engineModulesReadNoModFiles() throws IOException {
        List<String> bad = new ArrayList<>();
        int scanned = 0;
        for (String module : ENGINE_MODULES) {
            Path dir = Path.of(module);
            if (!Files.isDirectory(dir)) continue;
            List<Path> files;
            try (Stream<Path> s = Files.walk(dir)) {
                files = s.filter(Files::isRegularFile).filter(ModIsolationTest::scanned).sorted().toList();
            }
            for (Path f : files) {
                scanned++;
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    Matcher m = MOD_PATH.matcher(lines.get(i));
                    if (m.find()) bad.add(f.toString().replace('\\', '/') + ":" + (i + 1) + ": " + m.group());
                }
            }
        }
        assertTrue(scanned > 1000, "走査したファイルが少なすぎる（作業ディレクトリはリポジトリ直下か）: " + scanned);
        assertEquals(List.of(), bad, "エンジンのモジュールが MOD のファイルを指している（実文書は TestDocuments、MOD の番人は MOD の試験へ。M6a-2）");
    }

    private static boolean scanned(Path f) {
        String p = f.toString().replace('\\', '/');
        if (p.contains("/build/") || p.contains("/.gradle/") || p.contains("/src/test/resources/wpt/") || p.contains("/src/testFixtures/resources/wpt/")) return false;
        if (p.endsWith("ModIsolationTest.java")) return false; // 番人自身の説明と道の形
        String name = f.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && TEXT_EXTENSIONS.contains(name.substring(dot));
    }

    /** MOD は単独のビルド（M6f-7H-5）: エンジンのビルドは MOD をプロジェクトにも合成ビルドにも含めない。 */
    @Test
    void theEngineBuildDoesNotIncludeTheMod() throws IOException {
        String settings = Files.readString(Path.of("settings.gradle"), StandardCharsets.UTF_8).replaceAll("//[^\n]*", "");
        assertFalse(Pattern.compile("include(Build)?\\s*\\(?\\s*['\"]:?mod['\"]").matcher(settings).find(), "settings.gradle が mod を含めている");
        assertTrue(Files.isRegularFile(Path.of("mod/settings.gradle")), "MOD は自分の settings.gradle を持つ単独のビルド");
    }

    @Test
    void guardCatchesEachForm() {
        for (String s : List.of("Path.of(\"mod/src/main/resources/x.html\")", "'mod/docs/a.md'", "ROOT.resolve(\"mod\")", "readString(Path.of(\"mod/build.gradle\"))")) {
            assertTrue(MOD_PATH.matcher(s).find(), "拾う: " + s);
        }
        for (String s : List.of("case \"mod\" -> MOD;", "css/css-values/mod/x", "promod/src", "a.mod/src")) {
            assertFalse(MOD_PATH.matcher(s).find(), "拾わない: " + s);
        }
    }
}
