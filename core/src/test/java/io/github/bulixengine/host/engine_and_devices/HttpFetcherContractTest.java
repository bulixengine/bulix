package io.github.bulixengine.host.engine_and_devices;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.NetworkPolicy;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ホストの取得の口（計画書 §2.5 の BX-366D。公開 API だけ）: 規則 {@link NetworkPolicy} を取得のたびに読み、公開でないアドレス・許さない
 * ホスト・転送の先を 1 段ごとに断り、本文の上限で打ち切る。範囲取得は Range をそのまま送り、転送を解いた先を覚えても規則で確かめ直す。
 * MOD の画像・動画・yt-dlp の取得が使う口（以前は内部の {@code SafeHttpClient}・{@code HttpPolicy} を直に使った）。
 */
class HttpFetcherContractTest {

    private static final byte[] BODY = "hello bulix".getBytes(StandardCharsets.US_ASCII);

    private HttpServer server;
    private String base;
    private final List<String> ranges = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/body", ex -> respond(ex, 200, BODY));
        server.createContext("/big", ex -> respond(ex, 200, new byte[64 * 1024]));
        server.createContext("/to-localhost", ex -> redirect(ex, "http://localhost:" + port() + "/body"));
        server.createContext("/to-body", ex -> redirect(ex, "/body"));
        server.createContext("/range", ex -> {
            ranges.add(String.valueOf(ex.getRequestHeaders().getFirst("Range")));
            ex.getResponseHeaders().add("Content-Range", "bytes 0-4/" + BODY.length);
            respond(ex, 206, java.util.Arrays.copyOf(BODY, 5));
        });
        server.start();
        base = "http://127.0.0.1:" + port();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private int port() {
        return server.getAddress().getPort();
    }

    private static void respond(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    private static void redirect(HttpExchange ex, String location) throws IOException {
        ex.getResponseHeaders().add("Location", location);
        ex.sendResponseHeaders(302, -1);
        ex.close();
    }

    /** 外部の許可と、許すホストの一覧（空なら全て）を後から変えられる規則。 */
    private static final class Switchable implements NetworkPolicy {
        volatile boolean external = true;
        volatile Set<String> hosts = Set.of();

        @Override public boolean allowExternal() { return external; }
        @Override public boolean blockPrivate() { return false; }

        @Override
        public boolean isHostAllowed(String host) {
            if (hosts.isEmpty()) return true;
            for (String rule : hosts) if (NetworkPolicy.matchesDomain(rule, host)) return true;
            return false;
        }
    }

    @Test
    void thePublicOnlyPolicyRefusesLoopbackBeforeConnecting() {
        HttpFetcher http = HttpFetcher.create(NetworkPolicy.publicOnly());
        assertFalse(http.isUrlAllowed(base + "/body"), "ループバックは公開のアドレスでない");
        assertThrows(IOException.class, () -> http.fetchBytes(base + "/body", 1024));
        assertThrows(IOException.class, () -> http.streamRange(base + "/range", 1024, "bytes=0-", (h, b) -> { }));
        assertTrue(ranges.isEmpty(), "確かめに落ちた宛先へは繋がない");
    }

    @Test
    void thePolicyIsReadOnEveryCall() throws IOException {
        Switchable policy = new Switchable();
        HttpFetcher http = HttpFetcher.create(policy);
        assertArrayEquals(BODY, http.fetchBytes(base + "/body", 1024));
        policy.external = false;
        assertFalse(http.isUrlAllowed(base + "/body"));
        assertThrows(IOException.class, () -> http.fetchBytes(base + "/body", 1024), "外部を断った後の取得");
        policy.external = true;
        policy.hosts = Set.of("example.test");
        assertThrows(IOException.class, () -> http.fetchBytes(base + "/body", 1024), "許すホストの外");
        policy.hosts = Set.of("127.0.0.1");
        assertArrayEquals(BODY, http.fetchBytes(base + "/body", 1024));
    }

    @Test
    void everyRedirectHopIsCheckedAgainstThePolicy() throws IOException {
        Switchable policy = new Switchable();
        policy.hosts = Set.of("127.0.0.1");
        HttpFetcher http = HttpFetcher.create(policy);
        assertArrayEquals(BODY, http.fetchBytes(base + "/to-body", 1024), "同じホストへの転送は追う");
        assertThrows(IOException.class, () -> http.fetchBytes(base + "/to-localhost", 1024), "許さないホストへの転送は断る");
        assertThrows(IOException.class, () -> http.fetchBytesFromTrustedHosts(base + "/to-localhost", 1024, Set.of("127.0.0.1")),
                "信頼するホストの取得でも、転送の先は集合で確かめる");
    }

    @Test
    void bodiesStopAtTheLimit(@TempDir Path dir) throws IOException {
        HttpFetcher http = HttpFetcher.create(NetworkPolicy.permissive());
        assertThrows(IOException.class, () -> http.fetchBytes(base + "/big", 1024));
        Path file = dir.resolve("out.bin");
        assertThrows(IOException.class, () -> http.downloadFromTrustedHosts(base + "/big", 1024, Set.of("127.0.0.1"), file));
        http.downloadFromTrustedHosts(base + "/body", 1024, Set.of("127.0.0.1"), file);
        assertArrayEquals(BODY, Files.readAllBytes(file));
        assertThrows(IOException.class, () -> http.fetchBytesFromTrustedHosts(base + "/body", 1024, Set.of("cdn.example.test")),
                "集合に無いホストは規則が許しても断る");
    }

    @Test
    void rangeRequestsPassTheRangeAndReturnTheHead() throws IOException {
        HttpFetcher http = HttpFetcher.create(NetworkPolicy.permissive());
        byte[][] got = new byte[1][];
        HttpFetcher.StreamHead[] head = new HttpFetcher.StreamHead[1];
        http.streamRange(base + "/range", 1024, "bytes=0-4", (h, body) -> {
            head[0] = h;
            got[0] = body.readAllBytes();
        });
        assertEquals(List.of("bytes=0-4"), ranges);
        assertEquals(206, head[0].status());
        assertEquals("bytes 0-4/" + BODY.length, head[0].contentRange());
        assertArrayEquals(java.util.Arrays.copyOf(BODY, 5), got[0]);
    }

    @Test
    void domainRulesMatchSubdomainsButNotLookalikes() {
        assertTrue(NetworkPolicy.matchesDomain("example.com", "example.com"));
        assertTrue(NetworkPolicy.matchesDomain("*.Example.com.", "cdn.example.com"));
        assertTrue(NetworkPolicy.matchesDomain(".example.com", "a.b.example.com"));
        assertFalse(NetworkPolicy.matchesDomain("example.com", "badexample.com"));
        assertFalse(NetworkPolicy.matchesDomain("example.com", "example.com.evil.test"));
        assertFalse(NetworkPolicy.matchesDomain("  ", "example.com"));
        assertTrue(NetworkPolicy.matchesDomain("例え.テスト", java.net.IDN.toASCII("例え.テスト").toLowerCase(java.util.Locale.ROOT)));
    }
}
