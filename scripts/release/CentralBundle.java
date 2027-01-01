import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Maven Central（Central Portal）へ送る bundle を作り、送る（BX-251。旧 OSSRH の設定を置き換えた）。JDK だけで動く。
 *
 * <pre>
 *   java scripts/release/CentralBundle.java bundle &lt;Maven の置き場所&gt; &lt;版&gt; &lt;bundle.zip&gt;
 *   java scripts/release/CentralBundle.java upload &lt;bundle.zip&gt; &lt;名前&gt;     CENTRAL_USERNAME・CENTRAL_PASSWORD（Portal の User Token）を読む
 * </pre>
 *
 * {@code bundle} は 5 成果物の {@code .jar}・{@code -sources.jar}・{@code -javadoc.jar}・{@code .pom}・{@code .module} と、それぞれの署名
 * {@code .asc}・{@code .md5}・{@code .sha1} が揃い、和が中身と合うときだけ ZIP を書く。Portal は不足を送った後で断るので、送る前に止める。
 * {@code upload} は公開しない（{@code USER_MANAGED}）: Portal が検証した後、人が Deployments の画面で Publish を押す。出した版は消せない。
 */
public final class CentralBundle {
    static final List<String> ARTIFACTS = List.of("core", "gl", "lwjgl", "vulkan", "desktop");
    static final String GROUP_PATH = "io/github/bulixengine";
    static final List<String> FILES = List.of(".jar", "-sources.jar", "-javadoc.jar", ".pom", ".module");
    static final String PORTAL = "https://central.sonatype.com";
    private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+(-(alpha|beta|rc)\\.\\d+)?");

    private CentralBundle() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        if (args.length == 4 && args[0].equals("bundle")) {
            List<String> problems = bundle(Path.of(args[1]), args[2], Path.of(args[3]));
            problems.forEach(p -> System.out.println("PROBLEM " + p));
            if (!problems.isEmpty()) System.exit(1);
            System.out.println("bundle " + args[3] + "（" + Files.size(Path.of(args[3])) + " バイト）");
        } else if (args.length == 3 && args[0].equals("upload")) {
            // 送り先を変えられるのは試験だけ（手元の受け口）。平文の http はこの機械の中だけに限る
            URI portal = URI.create(System.getProperty("central.portal", PORTAL));
            if (!"https".equals(portal.getScheme()) && !"127.0.0.1".equals(portal.getHost())) fail("送り先が https でない: " + portal);
            System.out.println("deployment " + upload(portal, Path.of(args[1]), args[2], secret("CENTRAL_USERNAME"), secret("CENTRAL_PASSWORD"))
                    + " を送った。Central Portal の Deployments で検証の結果を確かめ、Publish を押す");
        } else {
            fail("使い方: CentralBundle bundle <置き場所> <版> <bundle.zip> | upload <bundle.zip> <名前>");
        }
    }

    private static void fail(String message) {
        System.out.println("止めた: " + message);
        System.exit(1);
    }

    private static String secret(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) fail("環境変数 " + name + " が無い");
        return v;
    }

    /** 揃っていれば bundle を書き、空の一覧を返す。問題があれば何も書かずに問題を返す。 */
    static List<String> bundle(Path repo, String version, Path out) throws IOException {
        if (!VERSION.matcher(version).matches()) return List.of("公開する版は 2.0.0 か 2.0.0-alpha.1 の形: " + version);
        List<String> problems = new ArrayList<>();
        List<String> entries = new ArrayList<>();
        for (String a : ARTIFACTS) {
            String dir = GROUP_PATH + "/bulix-" + a + "/" + version + "/";
            Set<String> expected = new TreeSet<>();
            for (String suffix : FILES) {
                String file = dir + "bulix-" + a + "-" + version + suffix;
                for (String part : List.of("", ".asc", ".md5", ".sha1")) {
                    expected.add(file + part);
                    if (!Files.isRegularFile(repo.resolve(file + part))) problems.add("無い: " + file + part);
                }
                if (!Files.isRegularFile(repo.resolve(file))) continue;
                byte[] bytes = Files.readAllBytes(repo.resolve(file));
                for (String[] sum : new String[][]{{".md5", "MD5"}, {".sha1", "SHA-1"}}) {
                    Path f = repo.resolve(file + sum[0]);
                    if (Files.isRegularFile(f) && !Files.readString(f).strip().equals(hash(sum[1], bytes))) problems.add("和が合わない: " + file + sum[0]);
                }
                Path asc = repo.resolve(file + ".asc");
                if (Files.isRegularFile(asc) && !Files.readString(asc).startsWith("-----BEGIN PGP SIGNATURE-----")) problems.add("署名の形でない: " + file + ".asc");
            }
            entries.addAll(expected);
            // 一覧に無いファイル（別の版の残り・知らない成果物）を黙って捨てない。.sha256・.sha512 と署名の和は Portal が求めないので入れない
            if (Files.isDirectory(repo.resolve(dir))) {
                try (Stream<Path> s = Files.list(repo.resolve(dir))) {
                    for (Path f : s.sorted().toList()) {
                        String name = f.getFileName().toString();
                        if (!expected.contains(dir + name) && !name.matches(".*\\.(sha256|sha512)|.*\\.asc\\.(md5|sha1)")) problems.add("知らないファイル: " + dir + name);
                    }
                }
            }
        }
        if (!problems.isEmpty()) return problems;
        if (out.toAbsolutePath().getParent() != null) Files.createDirectories(out.toAbsolutePath().getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(out))) {
            for (String e : entries) {
                ZipEntry z = new ZipEntry(e);
                z.setTimeLocal(java.time.LocalDateTime.of(1980, 2, 1, 0, 0)); // 同じ中身から同じ ZIP
                zip.putNextEntry(z);
                Files.copy(repo.resolve(e), zip);
                zip.closeEntry();
            }
        }
        return List.of();
    }

    private static String hash(String algorithm, byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** bundle を送り、Portal が返した deployment の番号を返す。 */
    static String upload(URI portal, Path bundle, String name, String user, String password) throws IOException, InterruptedException {
        String boundary = "bulix-" + hash("SHA-1", (name + Files.size(bundle)).getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        write(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"bundle\"; filename=\"bundle.zip\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n");
        Files.copy(bundle, body);
        write(body, "\r\n--" + boundary + "--\r\n");
        String token = Base64.getEncoder().encodeToString((user + ":" + password).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(portal.resolve("/api/v1/publisher/upload?publishingType=USER_MANAGED&name="
                        + URLEncoder.encode(name, StandardCharsets.UTF_8)))
                .timeout(Duration.ofMinutes(10)).header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build()) {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 201 && response.statusCode() != 200) {
                throw new IOException("Central Portal が断った（" + response.statusCode() + "）: " + response.body());
            }
            return response.body().strip();
        }
    }

    private static void write(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }
}
