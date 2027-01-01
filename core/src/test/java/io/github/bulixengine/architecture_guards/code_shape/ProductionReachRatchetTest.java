package io.github.bulixengine.architecture_guards.code_shape;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.architecture_guards.RatchetSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * 本番から呼ばれないコードの番人（計画書 §1.12 決定 BJ ⑥）。保守の単位はファイルとロジックで、層の行数の上限は置かない。代わりに、
 * {@code :core} 系の本番のメソッドのうち本番（{@code :core} 系）から呼ばれないものを数え、
 * <ul>
 *   <li>どこからも呼ばれない（テストからも）メソッドは無い（消す）。ただし、エンジンの外のホスト（MOD）だけが呼ぶ口は表に {@code HOST}
 *   で載せる（BX-339: :core の試験は MOD のソースを読まない。公開 API へ移すか消すかは BX-262。MOD の側は内部の型の台帳が見る）</li>
 *   <li>テストからだけ呼ばれるメソッドは、種類と理由を表 {@value #TABLE} に載せたものだけ（載せずに足さない）。本番から呼ばれる
 *       ようになった・消えたメソッドの古い行は失敗にせず知らせるだけ（BX-314・決定 CY: 本番の側を直すたびに表の掃除を強いない。
 *       {@code -Dratchet.update=true} で表を今の姿へ書き直すと消える）</li>
 * </ul>
 * を守る。公開 API（{@code api.*}）は外の利用者が呼ぶので数えない。
 *
 * <p>判定は名前で近似する: 本番のコード（注釈と文字列を除く）にメソッド名が宣言の数より多く現れれば呼ばれている。同じ名前の別の
 * メソッドが呼ばれていれば見逃す（多めに「呼ばれている」と言う側の近似で、誤って消させない）。{@code @Override} の付いたメソッドと
 * {@code main} は数えない。</p>
 */
class ProductionReachRatchetTest {
    /** 数える本番のコード（:core 系のモジュール）。 */
    static final List<String> TARGET_ROOTS = List.of("core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", "core-desktop/src/main/java", RatchetSupport.GENERATED_CSS_ROOT);
    /** 呼ぶ側に数える本番のコード（:core 系だけ。MOD は読まない〔BX-339〕。ホストだけが呼ぶ口は表の HOST の行に載せる）。 */
    static final List<String> CALLER_ROOTS = TARGET_ROOTS;
    /** テスト・計測・見本の置き場（ここからだけ呼ばれるなら表に載せる）。 */
    static final List<String> TEST_ROOTS = List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/benchmark/java", "core-desktop/src/benchmark/java",
            "core/src/apiSample/java", "core/src/coreOnlySmoke/java", "core/src/shaderCompiler/java", "core/demo/java",
            "core-vulkan/src/test/java", "core-desktop/src/test/java", // Java 25 のモジュールの試験は自分のモジュールに置く（BX-259 ⑤）
            "core-gl/src/test/java", "core-lwjgl/src/test/java"); // GL の描画器の試験も自分のモジュールに置く（BX-367D）
    static final String TABLE = "test-only-code.txt";
    /**
     * 種類: テストが観測する診断・数 / テストが比較の基準を作る切り替え / テストが状態を作る口 / 埋め込み側・道具が呼ぶ口 /
     * 本番に繋がっていない実装（自分の単体テストだけが確かめる。使う段か消す段で 0 にする）。
     */
    static final Set<String> KINDS = Set.of("PROBE", "BASELINE", "SETUP", "HOST", "UNWIRED");
    private static final String PREFIX = "io/github/bulixengine/";
    private static final Pattern DECL = Pattern.compile(
            "^[ \\t]+((?:@[\\w.]+(?:\\([^)]*\\))?\\s+)*)(?:(?:public|protected|private|static|final|synchronized|default|abstract|native|strictfp)\\s+)*"
                    + "(?:<[^>]*>\\s+)?([\\w.]+(?:<[^;{}()=]*>)?(?:\\[\\])*)\\s+([a-z]\\w*)\\s*\\(", Pattern.MULTILINE);
    private static final Set<String> NOT_TYPES = Set.of("new", "return", "throw", "else", "case", "yield", "assert", "await");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_$][\\w$]*");

    /** 宣言（鍵は {@code io/github/bulixengine/} からの相対パス#名前）。 */
    record Decl(String key, String name) {}

    @Test
    void productionCodeIsReachedFromProduction() throws IOException {
        Path root = repoRoot();
        List<Decl> decls = new ArrayList<>();
        Map<String, Integer> declCount = new HashMap<>();
        for (String r : TARGET_ROOTS) {
            Path dir = root.resolve(r);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                String rel = RatchetSupport.rel(dir, f);
                if (!rel.startsWith(PREFIX) || io.github.bulixengine.architecture_guards.public_surface.PublicFaces.isPublicPath(rel)) continue;
                String src = RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false);
                Matcher m = DECL.matcher(src);
                while (m.find()) {
                    if (m.group(1).contains("@Override") || NOT_TYPES.contains(m.group(2)) || m.group(3).equals("main")) continue;
                    decls.add(new Decl(rel.substring(PREFIX.length()) + "#" + m.group(3), m.group(3)));
                }
            }
        }
        // 呼ぶ側の宣言の数（本番の全ての宣言。MOD を含む）と、名前が現れる数
        Map<String, Integer> prodWords = words(root, CALLER_ROOTS);
        for (String r : CALLER_ROOTS) {
            Path dir = root.resolve(r);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                if (io.github.bulixengine.architecture_guards.public_surface.PublicFaces.isPublicPath(RatchetSupport.rel(dir, f))) continue; // 公開 API の宣言（全ての公開の面）は外への口: 実装を呼ばれているとみなす
                Matcher m = DECL.matcher(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
                while (m.find()) if (!NOT_TYPES.contains(m.group(2))) declCount.merge(m.group(3), 1, Integer::sum);
            }
        }
        Map<String, Integer> testWords = words(root, TEST_ROOTS);
        Map<String, String> testOnly = new TreeMap<>();
        List<String> dead = new ArrayList<>();
        for (Decl d : decls) {
            if (prodWords.getOrDefault(d.name(), 0) > declCount.getOrDefault(d.name(), 0)) continue;
            if (testWords.getOrDefault(d.name(), 0) > 0) testOnly.put(d.key(), d.name());
            else dead.add(d.key());
        }
        Path table = RatchetSupport.table(TABLE);
        Map<String, String[]> listed = RatchetSupport.read(table, 3);
        if (RatchetSupport.UPDATE) {
            Map<String, String> rows = new TreeMap<>();
            for (String k : testOnly.keySet()) {
                String[] v = listed.get(k);
                rows.put(k, k + " | " + (v == null ? "PENDING | " : v[0] + " | " + v[1]));
            }
            for (String k : dead) { // ホストだけが呼ぶ口（HOST の行）は残す
                String[] v = listed.get(k);
                if (v != null && v[0].equals("HOST")) rows.put(k, k + " | " + v[0] + " | " + v[1]);
            }
            RatchetSupport.write(table, "# 本番から呼ばれず、テストからだけ呼ばれるメソッド（ProductionReachRatchetTest が読む）", new ArrayList<>(rows.values()));
            listed = RatchetSupport.read(table, 3);
        }
        List<String> bad = new ArrayList<>();
        List<String> stale = new ArrayList<>();
        Set<String> hostOnly = new TreeSet<>(); // :core 系のどこからも呼ばれず、ホストだけが呼ぶ口として表に HOST で載るもの
        for (String k : dead) {
            String[] v = listed.get(k);
            if (v != null && v[0].equals("HOST")) hostOnly.add(k);
            else bad.add("どこからも呼ばれない（消す。ホストだけが呼ぶ口なら HOST で " + TABLE + " に載せる）: " + k);
        }
        for (String k : testOnly.keySet()) {
            if (!listed.containsKey(k)) bad.add("本番から呼ばれず表に無い（消すか、テストの口なら種類と理由を書いて " + TABLE + " に載せる）: " + k);
        }
        listed.forEach((k, v) -> {
            if (!testOnly.containsKey(k) && !hostOnly.contains(k)) stale.add(k);
            else if (!KINDS.contains(v[0]) || v[1].isBlank()) bad.add("種類か理由が無い（" + KINDS + "）: " + k + " | " + v[0]);
        });
        if (!stale.isEmpty()) {
            System.out.println("[ProductionReach] 表の行が古い（本番から呼ばれるようになったか消えた。-Dratchet.update=true で外れる）: " + stale);
        }
        assertTrue(bad.isEmpty(), "本番から呼ばれないコード（計画書 §1.12 決定 BJ ⑥）:\n  " + String.join("\n  ", bad));
    }

    /** 置き場の全てのコード（注釈と文字列を除く）に名前が現れる数。 */
    private static Map<String, Integer> words(Path root, List<String> roots) throws IOException {
        Map<String, Integer> out = new HashMap<>();
        for (String r : roots) {
            Path dir = root.resolve(r);
            if (!Files.isDirectory(dir)) continue;
            for (Path f : RatchetSupport.javaFiles(dir)) {
                Matcher m = WORD.matcher(RatchetSupport.stripCommentsAndStrings(Files.readString(f, StandardCharsets.UTF_8), false));
                while (m.find()) out.merge(m.group(), 1, Integer::sum);
            }
        }
        return out;
    }

    private static Path repoRoot() {
        return Files.isDirectory(Path.of("core/src/main/java")) ? Path.of(".") : Path.of("..");
    }
}
