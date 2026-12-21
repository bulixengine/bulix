package example.inspect;

import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 配布候補の検査（M6f-7H-6）: Maven の置き場所 {@code repo} にある 5 成果物の版 {@code version} を、公開物（JAR・POM・Gradle Module
 * Metadata）だけを読んで調べ、SHA-256 の記録を書く。エンジンのソース・ビルドの出力は読まない。
 *
 * <ul>
 *   <li>揃い: 各成果物に JAR・sources・javadoc・POM・{@code .module} があり、POM と {@code .module} の版が {@code version}。</li>
 *   <li>JAR の中身: 根に {@code module-info.class}（名前 {@code io.github.bulixengine.<成果物>}、版 {@code version}。7H-7C）、重複する項目 0、改名前の名前（{@code com/nishiyu}・{@code enderframe}。古いシェーダーの
 *       出力を含む）・試験の資料（JUnit を参照するクラス・{@code golden/}・{@code wpt/}）・GraalJS・fastutil の項目 0。</li>
 *   <li>依存のメタデータ: POM と {@code .module} に fastutil・GraalJS・JUnit が無い。</li>
 *   <li>クラスの参照: {@code jdeps} で fastutil（{@code it.unimi.dsi.fastutil}）と GraalJS の参照 0（7L）。</li>
 * </ul>
 * 問題の一覧を返し、{@link #main} は記録（{@code manifest.tsv}）を書いて、問題があれば終了コード 1 で止まる。
 */
public final class CandidateInspector {

    /** 成果物の名前（{@code bulix-} の後ろ）。 */
    public static final List<String> ARTIFACTS = List.of("core", "gl", "lwjgl", "vulkan", "desktop");
    static final String GROUP_PATH = "io/github/bulixengine";
    /** JPMS の名前の前半（後ろに成果物の名前が付く）。 */
    static final String MODULE_PREFIX = "io.github.bulixengine.";

    /** JAR に入ってはならない項目の名前。 */
    static final Map<String, Pattern> FORBIDDEN_ENTRIES = new LinkedHashMap<>();

    static {
        FORBIDDEN_ENTRIES.put("改名前の名前", Pattern.compile("(^|/)com/nishiyu(/|$)|(?i:enderframelib)|(^|/)(?i:enderframe)"));
        FORBIDDEN_ENTRIES.put("試験の資料", Pattern.compile("^(golden|wpt|wpt-js|test-fixtures)/|^org/junit/|^junit/|^org/opentest4j/"));
        FORBIDDEN_ENTRIES.put("GraalJS", Pattern.compile("^(org/graalvm|com/oracle/truffle)/"));
        FORBIDDEN_ENTRIES.put("fastutil", Pattern.compile("^it/unimi/"));
    }

    /** 依存のメタデータに出てはならない座標の一部。 */
    static final List<String> FORBIDDEN_DEPENDENCIES = List.of("fastutil", "it.unimi.dsi", "org.graalvm", "junit", "truffle");

    /** jdeps の出力に出てはならないパッケージ。 */
    static final List<String> FORBIDDEN_PACKAGES = List.of("it.unimi.dsi.fastutil", "org.graalvm", "com.oracle.truffle");

    private CandidateInspector() {
    }

    /** 1 つの成果物のファイル。 */
    record Files5(Path jar, Path sources, Path javadoc, Path pom, Path module) {
        List<Path> all() {
            return List.of(jar, sources, javadoc, pom, module);
        }
    }

    static Files5 files(Path repo, String artifact, String version) {
        Path dir = repo.resolve(GROUP_PATH).resolve("bulix-" + artifact).resolve(version);
        String base = "bulix-" + artifact + "-" + version;
        return new Files5(dir.resolve(base + ".jar"), dir.resolve(base + "-sources.jar"), dir.resolve(base + "-javadoc.jar"),
                dir.resolve(base + ".pom"), dir.resolve(base + ".module"));
    }

    /** 置き場所の候補を調べ、問題の一覧（無ければ空）を返す。{@code jdeps} が null なら参照の検査を省く。 */
    public static List<String> inspect(Path repo, String version, Path jdeps) throws IOException {
        return inspect(repo, version, jdeps, List.of());
    }

    /** {@code dependencies} は jdeps のモジュールパスに足す依存の JAR（slf4j・gson・LWJGL など。POM から解決したもの）。 */
    public static List<String> inspect(Path repo, String version, Path jdeps, List<Path> dependencies) throws IOException {
        List<String> problems = new ArrayList<>();
        List<Path> engineJars = new ArrayList<>();
        for (String a : ARTIFACTS) {
            Files5 f = files(repo, a, version);
            boolean complete = true;
            for (Path p : f.all()) {
                if (!Files.isRegularFile(p)) {
                    problems.add("bulix-" + a + ": " + p.getFileName() + " が無い");
                    complete = false;
                }
            }
            if (!complete) continue;
            engineJars.add(f.jar());
            problems.addAll(jarProblems("bulix-" + a, f.jar(), MODULE_PREFIX + a, version));
            for (Path meta : List.of(f.pom(), f.module())) {
                String text = Files.readString(meta, StandardCharsets.UTF_8);
                if (!text.contains(version)) problems.add(meta.getFileName() + ": 版 " + version + " が無い");
                for (String bad : FORBIDDEN_DEPENDENCIES) {
                    if (text.contains(bad)) problems.add(meta.getFileName() + ": 依存のメタデータに " + bad + " がある");
                }
            }
        }
        if (jdeps != null && engineJars.size() == ARTIFACTS.size()) problems.addAll(referenceProblems(jdeps, engineJars, dependencies));
        return problems;
    }

    /** 1 つの JAR の中身の問題。記述子は名前 {@code module} と版 {@code version} を持つ（MOD の版の照合が読む。7H-7B）。 */
    static List<String> jarProblems(String name, Path jar, String module, String version) throws IOException {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        boolean descriptor = false;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(jar))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String entry = e.getName();
                if (!seen.add(entry)) problems.add(name + ": 重複する項目 " + entry);
                // 試験のクラス: 名前（SceneHitTest のような本番の型がある）でなく、JUnit の型を参照するかで見る
                byte[] bytes = entry.endsWith(".class") ? in.readAllBytes() : null;
                if (bytes != null && mentionsTestFramework(bytes)) problems.add(name + ": 試験のクラス " + entry);
                if (entry.equals("module-info.class")) {
                    descriptor = true;
                    problems.addAll(descriptorProblems(name, bytes, module, version));
                }
                for (var f : FORBIDDEN_ENTRIES.entrySet()) {
                    if (f.getValue().matcher(entry).find()) problems.add(name + ": " + f.getKey() + " " + entry);
                }
            }
        }
        if (!descriptor) problems.add(name + ": 根に module-info.class が無い");
        return problems;
    }

    /** 根の記述子の名前と版。 */
    static List<String> descriptorProblems(String name, byte[] moduleInfo, String module, String version) {
        ModuleDescriptor d;
        try {
            d = ModuleDescriptor.read(ByteBuffer.wrap(moduleInfo));
        } catch (RuntimeException e) {
            return List.of(name + ": 記述子を読めない: " + e.getMessage());
        }
        List<String> problems = new ArrayList<>();
        if (!d.name().equals(module)) problems.add(name + ": 記述子のモジュール名 " + d.name() + " が " + module + " と違う");
        String raw = d.rawVersion().orElse(null);
        if (raw == null) problems.add(name + ": 記述子に版が無い");
        else if (!raw.equals(version)) problems.add(name + ": 記述子の版 " + raw + " が候補の版 " + version + " と違う");
        return problems;
    }

    private static final byte[][] TEST_FRAMEWORKS = {"org/junit/".getBytes(StandardCharsets.US_ASCII),
            "org/opentest4j/".getBytes(StandardCharsets.US_ASCII)};

    /** クラスファイルの定数が JUnit・opentest4j の型を名指すか。 */
    static boolean mentionsTestFramework(byte[] classFile) {
        for (byte[] needle : TEST_FRAMEWORKS) {
            outer:
            for (int i = 0; i + needle.length <= classFile.length; i++) {
                for (int k = 0; k < needle.length; k++) if (classFile[i + k] != needle[k]) continue outer;
                return true;
            }
        }
        return false;
    }

    /** jdeps で読んだクラスの参照の問題（fastutil・GraalJS）。 */
    static List<String> referenceProblems(Path jdeps, List<Path> jars, List<Path> dependencies) throws IOException {
        List<String> problems = new ArrayList<>();
        StringBuilder mp = new StringBuilder();
        for (Path j : jars) mp.append(mp.isEmpty() ? "" : java.io.File.pathSeparator).append(j);
        for (Path j : dependencies) mp.append(java.io.File.pathSeparator).append(j);
        for (Path jar : jars) {
            // 別のプロセスで動かす（同じ JVM の jdeps は JAR を開いたままにし、Windows では消せなくなる）
            Process p = new ProcessBuilder(jdeps.toString(), "-J-Dstdout.encoding=UTF-8", "-J-Dstderr.encoding=UTF-8", "--multi-release", String.valueOf(Runtime.version().feature()),
                    "--ignore-missing-deps", "-verbose:package", "--module-path", mp.toString(), jar.toString()).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int code;
            try {
                code = p.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
            if (code != 0) {
                problems.add(jar.getFileName() + ": jdeps が失敗した（" + code + "）: " + out);
                continue;
            }
            for (String line : out.split("\\R")) {
                for (String bad : FORBIDDEN_PACKAGES) {
                    if (line.contains("-> " + bad) || line.matches(".*->\\s+" + Pattern.quote(bad) + ".*")) {
                        problems.add(jar.getFileName() + ": " + bad + " を参照する: " + line.strip());
                    }
                }
            }
        }
        return problems;
    }

    /** 動いている JDK の jdeps。 */
    public static Path jdeps() {
        boolean windows = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "jdeps.exe" : "jdeps");
    }

    /** ファイルの SHA-256（16 進の小文字）。 */
    public static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 記録: 座標・ファイル・大きさ・SHA-256 の表（{@code # } の行は見出し）。 */
    public static String manifest(Path repo, String version, String commit) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# Bulix の配布候補 ").append(version).append("（M6f-7H-6。CandidateInspector が公開物から書く）\n");
        sb.append("# commit ").append(commit).append('\n');
        sb.append("# 座標\tファイル\tバイト\tSHA-256\n");
        long jarBytes = 0;
        for (String a : ARTIFACTS) {
            Files5 f = files(repo, a, version);
            for (Path p : f.all()) {
                if (!Files.isRegularFile(p)) continue;
                long size = Files.size(p);
                if (p.equals(f.jar())) jarBytes += size;
                sb.append("io.github.bulixengine:bulix-").append(a).append(':').append(version).append('\t').append(p.getFileName())
                        .append('\t').append(size).append('\t').append(sha256(p)).append('\n');
            }
        }
        sb.append("# 5 つの JAR（sources・javadoc を除く）の合計 ").append(jarBytes).append(" バイト\n");
        return sb.toString();
    }

    /**
     * 引数: 置き場所・版・記録の出力先・元のコミット。問題を表示し、記録を書く。問題があれば終了コード 1。
     */
    public static void main(String[] args) throws IOException {
        if (args.length < 4 || args.length > 5) throw new IllegalArgumentException("引数: <repo> <version> <out> <commit> [<依存の JAR を区切り文字でつないだもの>]");
        Path repo = Path.of(args[0]);
        String version = args[1];
        Path out = Path.of(args[2]);
        List<Path> deps = args.length == 5 && !args[4].isEmpty()
                ? java.util.Arrays.stream(args[4].split(java.io.File.pathSeparator)).map(Path::of).toList() : List.of();
        List<String> problems = inspect(repo, version, jdeps(), deps);
        Files.createDirectories(out);
        Files.writeString(out.resolve("manifest.tsv"), manifest(repo, version, args[3]), StandardCharsets.UTF_8);
        Files.writeString(out.resolve("problems.txt"), String.join("\n", problems) + (problems.isEmpty() ? "" : "\n"), StandardCharsets.UTF_8);
        for (String p : problems) System.out.println("PROBLEM " + p);
        System.out.println("CANDIDATE " + version + " " + (problems.isEmpty() ? "OK" : problems.size() + " 件の問題") + "（記録 " + out.resolve("manifest.tsv") + "）");
        if (!problems.isEmpty()) System.exit(1);
    }
}
