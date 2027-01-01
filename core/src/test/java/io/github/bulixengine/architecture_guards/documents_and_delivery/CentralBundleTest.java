package io.github.bulixengine.architecture_guards.documents_and_delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Maven Central へ送る bundle の道具（{@code scripts/release/CentralBundle.java}。BX-251）: 欠けや壊れがあれば送る前に止まり、送るときは人が
 * 公開を押す形（{@code USER_MANAGED}）であること。送り先はこの機械の中の受け口で、外へは何も送らない。
 */
class CentralBundleTest {
    private static final String V = "2.0.0-alpha.1";
    @TempDir
    Path tmp;

    record Run(int code, String out) {
    }

    private static Run tool(String portal, String... args) throws Exception {
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString()));
        if (portal != null) cmd.add("-Dcentral.portal=" + portal);
        cmd.add("scripts/release/CentralBundle.java");
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().remove("CENTRAL_USERNAME");
        pb.environment().remove("CENTRAL_PASSWORD");
        if (portal != null) {
            pb.environment().put("CENTRAL_USERNAME", "user");
            pb.environment().put("CENTRAL_PASSWORD", "pass");
        }
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Run(p.waitFor(), out);
    }

    private static String hex(String algorithm, byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(b));
    }

    /** Gradle の maven-publish と signing が書く形の置き場所。 */
    private Path repo() throws Exception {
        Path root = tmp.resolve("repo");
        for (String a : List.of("core", "gl", "lwjgl", "vulkan", "desktop")) {
            Path dir = Files.createDirectories(root.resolve("io/github/bulixengine/bulix-" + a + "/" + V));
            Files.writeString(dir.getParent().resolve("maven-metadata.xml"), "<metadata/>");
            for (String suffix : List.of(".jar", "-sources.jar", "-javadoc.jar", ".pom", ".module")) {
                String name = "bulix-" + a + "-" + V + suffix;
                for (String file : List.of(name, name + ".asc")) {
                    byte[] b = (file.endsWith(".asc") ? "-----BEGIN PGP SIGNATURE-----\nx\n" : file).getBytes(StandardCharsets.UTF_8);
                    Files.write(dir.resolve(file), b);
                    for (String[] s : new String[][]{{"md5", "MD5"}, {"sha1", "SHA-1"}, {"sha256", "SHA-256"}, {"sha512", "SHA-512"}}) {
                        Files.writeString(dir.resolve(file + "." + s[0]), hex(s[1], b));
                    }
                }
            }
        }
        return root;
    }

    @Test
    void aCompleteRepositoryBecomesOneBundle() throws Exception {
        Path root = repo();
        Path zip = tmp.resolve("out/bundle.zip");
        Run r = tool(null, "bundle", root.toString(), V, zip.toString());
        assertEquals(0, r.code(), r.out());
        try (ZipFile z = new ZipFile(zip.toFile())) {
            List<String> names = z.stream().map(e -> e.getName()).toList();
            assertEquals(5 * 5 * 4, names.size(), names.toString());
            assertTrue(names.contains("io/github/bulixengine/bulix-gl/" + V + "/bulix-gl-" + V + "-javadoc.jar.asc"), names.toString());
            assertTrue(names.stream().noneMatch(n -> n.contains("maven-metadata") || n.endsWith(".sha512") || n.endsWith(".asc.md5")), names.toString());
        }
    }

    @Test
    void anIncompleteOrDamagedRepositoryIsNotBundled() throws Exception {
        Path root = repo();
        Path core = root.resolve("io/github/bulixengine/bulix-core/" + V);
        Path gl = root.resolve("io/github/bulixengine/bulix-gl/" + V);
        Files.delete(core.resolve("bulix-core-" + V + ".jar.asc"));
        Files.writeString(core.resolve("bulix-core-" + V + ".pom"), "changed after the checksum");
        Files.writeString(gl.resolve("bulix-gl-" + V + ".jar.asc"), "not a signature");
        Files.writeString(gl.resolve("bulix-gl-2.0.0-alpha.0.jar"), "left over");
        Path zip = tmp.resolve("bundle.zip");
        Run r = tool(null, "bundle", root.toString(), V, zip.toString());
        assertEquals(1, r.code(), r.out());
        String dir = "io/github/bulixengine/bulix-";
        for (String p : List.of("無い: " + dir + "core/" + V + "/bulix-core-" + V + ".jar.asc", "和が合わない: " + dir + "core/" + V + "/bulix-core-" + V + ".pom.md5",
                "署名の形でない: " + dir + "gl/" + V + "/bulix-gl-" + V + ".jar.asc", "知らないファイル: " + dir + "gl/" + V + "/bulix-gl-2.0.0-alpha.0.jar")) {
            assertTrue(r.out().contains("PROBLEM " + p), p + "\n" + r.out());
        }
        assertFalse(Files.exists(zip), "問題があれば書かない");
        assertEquals(1, tool(null, "bundle", root.toString(), "2.0.0-SNAPSHOT", zip.toString()).code());
    }

    @Test
    void theUploadWaitsForAPersonToPublish() throws Exception {
        Path zip = Files.write(tmp.resolve("bundle.zip"), new byte[]{'P', 'K', 0, 13, 10, (byte) 0xff});
        AtomicReference<String> seen = new AtomicReference<>();
        AtomicReference<Integer> status = new AtomicReference<>(201);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", x -> {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            seen.set(x.getRequestMethod() + " " + x.getRequestURI() + "\n" + x.getRequestHeaders().getFirst("Authorization") + "\n" + body);
            byte[] answer = "id-1".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status.get(), answer.length);
            x.getResponseBody().write(answer);
            x.close();
        });
        server.start();
        try {
            String portal = "http://127.0.0.1:" + server.getAddress().getPort();
            Run r = tool(portal, "upload", zip.toString(), "bulix-" + V);
            assertEquals(0, r.code(), r.out());
            assertTrue(r.out().contains("deployment id-1"), r.out());
            String request = seen.get();
            assertTrue(request.startsWith("POST /api/v1/publisher/upload?publishingType=USER_MANAGED&name=bulix-" + V + "\nBearer "
                    + Base64.getEncoder().encodeToString("user:pass".getBytes(StandardCharsets.UTF_8)) + "\n"), request);
            assertTrue(request.contains("name=\"bundle\"; filename=\"bundle.zip\"") && request.contains("PK\0\r\n\u00ff\r\n--"), request);
            assertFalse(r.out().contains("pass"), "秘密を表示しない");
            status.set(401);
            assertTrue(tool(portal, "upload", zip.toString(), "x").code() != 0, "断られたら失敗で終わる");
            seen.set(null);
            assertEquals(1, tool("http://localhost:" + server.getAddress().getPort(), "upload", zip.toString(), "x").code(), "平文の別の宛先へ秘密を送らない");
            assertEquals(1, tool(null, "upload", zip.toString(), "x").code(), "秘密が無ければ送らない");
            assertEquals(null, seen.get());
        } finally {
            server.stop(0);
        }
    }
}
