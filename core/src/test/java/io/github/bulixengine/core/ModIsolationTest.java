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

    /** 分割までのつなぎ（M6a-5C で消す）。ここに無いエンジンの道具と CI は MOD を知らない。 */
    private static final Set<String> GLUE = Set.of(".github/workflows/mod.yml", "scripts/mod-standalone.sh", "scripts/ci-linux.d/mod.sh");
    /** 道具と CI が MOD の木か、つなぎの道具を使う形（説明の注釈は見ない）。 */
    private static final Pattern MOD_USE = Pattern.compile("(?<![\\w./-])mod/|mod-standalone|mod-manual|efl-mod|EFL_MOD");

    /** エンジンの道具と CI は、MOD のソースが隣に無くても動く（M6a-5B）。 */
    @Test
    void engineToolsAndCiDoNotNeedTheMod() throws IOException {
        List<String> bad = new ArrayList<>();
        int scanned = 0;
        for (String root : List.of("scripts", ".github", ".githooks")) {
            List<Path> files;
            try (Stream<Path> s = Files.walk(Path.of(root))) {
                files = s.filter(Files::isRegularFile).filter(f -> f.toString().matches(".*(\\.(ps1|sh|py|gradle|yml)|pre-push)")).sorted().toList();
            }
            for (Path f : files) {
                String p = f.toString().replace('\\', '/');
                if (GLUE.contains(p) || p.contains("/build/") || p.contains("/.gradle/")) continue;
                scanned++;
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    String t = line.strip();
                    if (!t.startsWith("#") && !t.startsWith("//") && MOD_USE.matcher(t).find()) bad.add(p + ": " + t);
                }
            }
        }
        assertTrue(scanned > 20, "走査したファイルが少なすぎる: " + scanned);
        assertEquals(List.of(), bad, "エンジンの道具・CI が MOD を前提にしている（MOD の検査は MOD の側に置く）");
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
    }

    @Test
    void guardCatchesEachForm() {
        for (String s : List.of("Path.of(\"mod/src/main/resources/x.html\")", "'mod/docs/a.md'", "ROOT.resolve(\"mod\")", "readString(Path.of(\"mod/build.gradle\"))")) {
            assertTrue(MOD_PATH.matcher(s).find(), "拾う: " + s);
        }
        for (String s : List.of("case \"mod\" -> MOD;", "css/css-values/mod/x", "promod/src", "a.mod/src")) {
            assertFalse(MOD_PATH.matcher(s).find(), "拾わない: " + s);
        }
        for (String s : List.of("run: bash scripts/mod-standalone.sh", "cp -R mod/docs out", "--exclude='/efl-mod/x'")) {
            assertTrue(MOD_USE.matcher(s).find(), "道具で拾う: " + s);
        }
        assertFalse(MOD_USE.matcher("css/css-values/mod/x").find(), "道の途中の mod は拾わない");
    }
}
