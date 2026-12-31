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
import java.util.HashMap;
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
 * 配布候補の検査（BX-367F）: Maven の置き場所 {@code repo} にある 5 成果物の版 {@code version} を、公開物（JAR・POM・Gradle Module
 * Metadata）だけを読んで調べ、SHA-256 の記録を書く。エンジンのソース・ビルドの出力は読まない。
 *
 * <ul>
 *   <li>揃い: 各成果物に JAR・sources・javadoc・POM・{@code .module} があり、POM と {@code .module} の版が {@code version}。</li>
 *   <li>JAR の中身: 根に {@code module-info.class}（名前 {@code io.github.bulixengine.<成果物>}、版 {@code version}。BX-368 の候補の確定）、重複する項目 0、改名前の名前（{@code com/nishiyu}・{@code enderframe}。古いシェーダーの
 *       出力を含む）・試験の資料（JUnit を参照するクラス・{@code golden/}・{@code wpt/}）・GraalJS・fastutil の項目 0。</li>
 *   <li>改行: 本体・sources・javadoc の JAR のテキストの項目（NUL を含まない UTF-8。{@code MANIFEST.MF} と画像などのバイナリを除く）に
 *       CR が無い（BX-367G。作業木の改行や javadoc を動かした OS に依らず、同じコミットから同じバイト列になる）。</li>
 *   <li>javadoc の {@code legal/} の告知が本文を持つ（JDK の中を指す 1 行でない。BX-367G）。</li>
 *   <li>告知: 本体の JAR が {@code LICENSE}・{@code NOTICE}・{@code THIRD_PARTY_LICENSES.txt} を持ち、NOTICE は Bulix のもので、同梱する
 *       第三者のデータと生成物（{@link #BUNDLED}）の許諾が一覧にある（BX-251）。</li>
 *   <li>依存のメタデータ: POM と {@code .module} に fastutil・GraalJS・JUnit が無く、改行に CR が無い。</li>
 *   <li>クラスの参照: {@code jdeps} で fastutil（{@code it.unimi.dsi.fastutil}）と GraalJS の参照 0（BX-365G）。</li>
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

    static final String THIRD_PARTY = "META-INF/THIRD_PARTY_LICENSES.txt";
    /** NOTICE に出てはならない、エンジンが持たず使わないもの（利用者の MOD のもの）。 */
    static final Pattern NOT_OURS = Pattern.compile("(?i)enderframelib|yt-dlp|minecraft|neoforge|\\bJNA\\b");
    /** 第三者のデータと、第三者の定義から作った生成物: JAR の項目の名前の末尾 → 許諾の一覧に要る語。 */
    static final Map<String, String> BUNDLED = new LinkedHashMap<>();

    static {
        BUNDLED.put("/brotli-dictionary.bin", "the Brotli Authors");
        BUNDLED.put("/line-break.txt", "UNICODE LICENSE V3");
        BUNDLED.put("/entities.txt", "Copyright © WHATWG");
        BUNDLED.put("/desktop/gl/GlFunctions.class", "KhronosGroup/OpenGL-Registry");
        BUNDLED.put("/desktop/wayland/wire_protocol/WlProtocol.class", "wayland-protocols");
        BUNDLED.put("/vulkan/native_calls/VkFunctions.class", "KhronosGroup/Vulkan-Headers");
    }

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
            problems.addAll(lineEndingProblems(f.sources().getFileName().toString(), f.sources()));
            problems.addAll(lineEndingProblems(f.javadoc().getFileName().toString(), f.javadoc()));
            problems.addAll(legalNoticeProblems(f.javadoc().getFileName().toString(), f.javadoc()));
            for (Path meta : List.of(f.pom(), f.module())) {
                String text = Files.readString(meta, StandardCharsets.UTF_8);
                if (!text.contains(version)) problems.add(meta.getFileName() + ": 版 " + version + " が無い");
                if (text.indexOf('\r') >= 0) problems.add(meta.getFileName() + ": 改行に CR がある");
                for (String bad : FORBIDDEN_DEPENDENCIES) {
                    if (text.contains(bad)) problems.add(meta.getFileName() + ": 依存のメタデータに " + bad + " がある");
                }
            }
        }
        if (jdeps != null && engineJars.size() == ARTIFACTS.size()) problems.addAll(referenceProblems(jdeps, engineJars, dependencies));
        return problems;
    }

    /** 1 つの JAR の中身の問題。記述子は名前 {@code module} と版 {@code version} を持つ（MOD の版の照合が読む。BX-368A）。 */
    static List<String> jarProblems(String name, Path jar, String module, String version) throws IOException {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, String> notices = new HashMap<>();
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
                if (entry.equals("META-INF/LICENSE") || entry.equals("META-INF/NOTICE") || entry.equals(THIRD_PARTY)) {
                    notices.put(entry, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
                for (var f : FORBIDDEN_ENTRIES.entrySet()) {
                    if (f.getValue().matcher(entry).find()) problems.add(name + ": " + f.getKey() + " " + entry);
                }
            }
        }
        if (!descriptor) problems.add(name + ": 根に module-info.class が無い");
        problems.addAll(noticeProblems(name, notices, seen));
        problems.addAll(lineEndingProblems(name, jar));
        return problems;
    }

    /** 告知のファイル {@code notices}（項目 → 本文）が揃い、同梱物 {@code entries} の許諾を含むか。 */
    static List<String> noticeProblems(String name, Map<String, String> notices, Set<String> entries) {
        List<String> problems = new ArrayList<>();
        for (String required : List.of("META-INF/LICENSE", "META-INF/NOTICE", THIRD_PARTY)) {
            if (!notices.containsKey(required)) problems.add(name + ": " + required + " が無い");
        }
        String notice = notices.get("META-INF/NOTICE");
        if (notice != null) {
            String first = notice.lines().findFirst().orElse("");
            if (!first.equals("Bulix")) problems.add(name + ": META-INF/NOTICE の先頭が Bulix でない（" + first + "）");
            var m = NOT_OURS.matcher(notice);
            if (m.find()) problems.add(name + ": META-INF/NOTICE にエンジンに無いものがある（" + m.group() + "）");
        }
        String licenses = notices.get(THIRD_PARTY);
        if (licenses == null) return problems;
        for (var b : BUNDLED.entrySet()) {
            if (entries.stream().anyMatch(e -> e.endsWith(b.getKey())) && !licenses.contains(b.getValue())) {
                problems.add(name + ": " + b.getKey().substring(b.getKey().lastIndexOf('/') + 1) + " の許諾（" + b.getValue() + "）が " + THIRD_PARTY + " に無い");
            }
        }
        return problems;
    }

    /** 改行を見ないバイナリの拡張子（中身の判定より先に除く。SPIR-V・Brotli の辞書は偶然 UTF-8 に読めることがある）。 */
    static final Set<String> BINARY_EXTENSIONS = Set.of("class", "bin", "spv", "png", "jpg", "jpeg", "gif", "webp", "ico", "ttf", "otf",
            "woff", "woff2", "jar", "zip", "br", "mp4", "webm", "ogg", "nbt");

    /** テキストの項目のうち CR を含むもの（1 件の問題にまとめ、名前は先頭の 5 件まで）。 */
    static List<String> lineEndingProblems(String name, Path jar) throws IOException {
        List<String> withCr = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(jar))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                String entry = e.getName();
                if (e.isDirectory() || entry.equals("META-INF/MANIFEST.MF")) continue;
                int dot = entry.lastIndexOf('.');
                if (dot > entry.lastIndexOf('/') && BINARY_EXTENSIONS.contains(entry.substring(dot + 1).toLowerCase(java.util.Locale.ROOT))) continue;
                byte[] bytes = in.readAllBytes();
                if (isText(bytes) && indexOf(bytes, (byte) '\r') >= 0) withCr.add(entry);
            }
        }
        if (withCr.isEmpty()) return List.of();
        return List.of(name + ": CR を含むテキストの項目 " + withCr.size() + " 件（" + String.join(", ", withCr.subList(0, Math.min(5, withCr.size())))
                + (withCr.size() > 5 ? " ほか" : "") + "）");
    }

    /** javadoc の legal/ の告知が本文を持つか（Windows の JDK 21 は java.base の告知を指す 1 行だけを写す。JAR の中では指す先が無い）。 */
    static List<String> legalNoticeProblems(String name, Path javadoc) throws IOException {
        List<String> problems = new ArrayList<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(javadoc))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (e.isDirectory() || !e.getName().startsWith("legal/")) continue;
                if (new String(in.readAllBytes(), StandardCharsets.UTF_8).strip().matches("Please see \\S+")) {
                    problems.add(name + ": 告知が本文でなく JDK の中を指す " + e.getName());
                }
            }
        }
        return problems;
    }

    /** NUL を含まず、UTF-8 として正しく読めるか。 */
    static boolean isText(byte[] bytes) {
        if (indexOf(bytes, (byte) 0) >= 0) return false;
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            return true;
        } catch (java.nio.charset.CharacterCodingException e) {
            return false;
        }
    }

    private static int indexOf(byte[] bytes, byte b) {
        for (int i = 0; i < bytes.length; i++) if (bytes[i] == b) return i;
        return -1;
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

    /** JAR の根の記述子が requires する java.base の版（無い・読めなければ {@code (なし)}）。 */
    static String javaBaseVersion(Path jar) throws IOException {
        if (!Files.isRegularFile(jar)) return "(なし)";
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(jar))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (!e.getName().equals("module-info.class")) continue;
                ModuleDescriptor d = ModuleDescriptor.read(ByteBuffer.wrap(in.readAllBytes()));
                return d.requires().stream().filter(r -> r.name().equals("java.base")).findFirst()
                        .flatMap(ModuleDescriptor.Requires::rawCompiledVersion).orElse("(なし)");
            }
        } catch (RuntimeException e) {
            return "(なし)";
        }
        return "(なし)";
    }

    /** 記録: 座標・ファイル・大きさ・SHA-256 の表（{@code # } の行は見出し）。 */
    public static String manifest(Path repo, String version, String commit) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("# Bulix の配布候補 ").append(version).append("（BX-367F。CandidateInspector が公開物から書く）\n");
        sb.append("# commit ").append(commit).append('\n');
        // 再現の手がかり（BX-367G）: javac は記述子に java.base の版（組んだ JDK の版）を書くので、同じバイト列を組み直すには同じ JDK が要る
        sb.append("# 記述子の java.base の版");
        for (String a : ARTIFACTS) sb.append('\t').append(a).append(' ').append(javaBaseVersion(files(repo, a, version).jar()));
        sb.append('\n');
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
