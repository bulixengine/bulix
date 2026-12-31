package io.github.bulixengine.core.l1_base.resource_access;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import io.github.bulixengine.host.NetworkPolicy;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** core 単体の {@link SafeHttpClient}：注入した {@link NetworkPolicy} が画像・メディア共通の検査になり、リダイレクト・chunked・信頼するホストを 1 ホップずつ検査する。 */
class SafeHttpClientTest {

    @Test
    void publicOnlyRefusesLoopback() throws Exception {
        HttpServer server = serve("hi");
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a";
            SafeHttpClient client = new SafeHttpClient(NetworkPolicy.publicOnly());
            assertFalse(client.isUrlAllowed(url));
            assertThrows(IOException.class, () -> client.fetchBytes(url, 1024));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void permissiveFetchesAndLimitsBodySize() throws Exception {
        HttpServer server = serve("hello");
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a";
            SafeHttpClient client = new SafeHttpClient(NetworkPolicy.permissive());
            assertArrayEquals("hello".getBytes(), client.fetchBytes(url, 1024));
            assertThrows(IOException.class, () -> client.fetchBytes(url, 2));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void policyIsReadOnEveryCall() throws Exception {
        HttpServer server = serve("x");
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/a";
            AtomicBoolean external = new AtomicBoolean(true);
            SafeHttpClient client = new SafeHttpClient(new NetworkPolicy() {
                @Override public boolean allowExternal() { return external.get(); }
                @Override public boolean blockPrivate() { return false; }
                @Override public boolean isHostAllowed(String host) { return true; }
            });
            assertEquals(1, client.fetchBytes(url, 16).length);
            external.set(false);
            assertThrows(IOException.class, () -> client.fetchBytes(url, 16));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void domainRulesAndAddressClassification() throws Exception {
        assertTrue(io.github.bulixengine.host.NetworkPolicy.matchesDomain("example.com", "example.com"));
        assertFalse(io.github.bulixengine.host.NetworkPolicy.matchesDomain("example.com", "evil.org"));
        assertFalse(SafeHttpClient.isPublicAddress(InetAddress.getByName("127.0.0.1")));
        assertFalse(SafeHttpClient.isPublicAddress(InetAddress.getByName("192.168.1.1")));
        assertTrue(SafeHttpClient.isPublicAddress(InetAddress.getByName("8.8.8.8")));
    }

    // ---- 転送の振る舞い（実際の HTTP サーバーに対して。以前は MOD の包み越しの client.renderer.SafeHttpClientTest が見ていた） ----

    /** 外部を許し、私設網の遮断とホストの許可を指定した方針。 */
    private static NetworkPolicy policy(boolean blockPrivate, Set<String> allowedHosts) {
        return new NetworkPolicy() {
            @Override public boolean allowExternal() { return true; }
            @Override public boolean blockPrivate() { return blockPrivate; }
            @Override public boolean isHostAllowed(String host) { return allowedHosts == null || allowedHosts.contains(host); }
        };
    }

    /** リダイレクト・chunked の口を持つサーバーで {@code body} を回す（{@code base} は {@code http://127.0.0.1:port}）。 */
    private static void withRedirectServer(ServerBody body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/redirect", ex -> redirect(ex, "/final"));
        server.createContext("/redirect-to-file", ex -> redirect(ex, "file:///etc/passwd"));
        server.createContext("/redirect-loop", ex -> redirect(ex, "/redirect-loop"));
        server.createContext("/redirect-to-localhost", ex -> redirect(ex, "http://localhost:" + server.getAddress().getPort() + "/final"));
        server.createContext("/final", ex -> {
            byte[] b = "hello".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.createContext("/chunked", ex -> {
            ex.sendResponseHeaders(200, 0); // 0 = Transfer-Encoding: chunked
            ex.getResponseBody().write("chunked-body".getBytes(StandardCharsets.UTF_8));
            ex.close();
        });
        server.start();
        try {
            body.run("http://127.0.0.1:" + server.getAddress().getPort());
        } finally {
            server.stop(0);
        }
    }

    private interface ServerBody {
        void run(String base) throws Exception;
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    @Test
    void followsRelativeRedirectsAndDecodesChunkedResponses() throws Exception {
        withRedirectServer(base -> {
            SafeHttpClient client = new SafeHttpClient(policy(false, null));
            assertEquals("hello", new String(client.fetchBytes(base + "/redirect", 1024), StandardCharsets.UTF_8), "相対 Location を 1 ホップずつ検証して追う");
            assertEquals("chunked-body", new String(client.fetchBytes(base + "/chunked", 1024), StandardCharsets.UTF_8), "chunked を上限内で読み切る");
        });
    }

    @Test
    void refusesNonHttpRedirectTargetsAndRedirectLoops() throws Exception {
        withRedirectServer(base -> {
            SafeHttpClient client = new SafeHttpClient(policy(false, null));
            assertThrows(IOException.class, () -> client.fetchBytes(base + "/redirect-to-file", 1024), "file: へのリダイレクトは拒む");
            assertThrows(IOException.class, () -> client.fetchBytes(base + "/redirect-loop", 1024), "ホップ数の上限で止まる");
        });
    }

    @Test
    void trustedHostFetchUsesItsOwnExactHostListAndRevalidatesRedirects() throws Exception {
        withRedirectServer(base -> {
            // 方針のホストの許可（メディアの許可ドメイン）は迂回するが、渡した完全一致のホストだけを許す
            SafeHttpClient client = new SafeHttpClient(policy(false, Set.of("example.com")));
            assertEquals("hello", new String(client.fetchBytesFromTrustedHosts(base + "/final", 1024, Set.of("127.0.0.1")), StandardCharsets.UTF_8));
            assertThrows(IOException.class, () -> client.fetchBytesFromTrustedHosts(base + "/final", 1024, Set.of("github.com")));
            assertThrows(IOException.class, () -> client.fetchBytesFromTrustedHosts(base + "/redirect-to-localhost", 1024, Set.of("127.0.0.1")),
                    "リダイレクト先も信頼するホストで検査し直す");
        });
    }

    @Test
    void trustedHostFetchStillBlocksPrivateAddresses() throws Exception {
        withRedirectServer(base -> {
            SafeHttpClient client = new SafeHttpClient(policy(true, null));
            assertThrows(IOException.class, () -> client.fetchBytesFromTrustedHosts(base + "/final", 1024, Set.of("127.0.0.1")));
        });
    }

    @Test
    void privateIpv4EmbeddedInIpv6IsNotPublic() throws Exception {
        for (String a : new String[]{"::ffff:127.0.0.1", "::ffff:169.254.169.254", "2002:7f00:1::", "64:ff9b::7f00:1", "2001:1::1", "2001:20::1"}) {
            assertFalse(SafeHttpClient.isPublicAddress(InetAddress.getByName(a)), a + "（IPv4-mapped・6to4・NAT64 に埋めた私設 IPv4）");
        }
        for (String a : new String[]{"::ffff:8.8.8.8", "2001:4860:4860::8888"}) {
            assertTrue(SafeHttpClient.isPublicAddress(InetAddress.getByName(a)), a);
        }
    }

    private static HttpServer serve(String body) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", ex -> {
            byte[] b = body.getBytes();
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        s.start();
        return s;
    }
}
