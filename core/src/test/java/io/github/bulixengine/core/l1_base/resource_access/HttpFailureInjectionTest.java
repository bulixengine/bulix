package io.github.bulixengine.core.l1_base.resource_access;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.test_support.Faults;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

/** HTTP の接続の呼び出しを 1 つずつ失敗させる（BX-389）: 繋ぐ・送る・読む・移る・圧縮を解く間のどこで失敗しても、接続を 1 度だけ閉じる。 */
class HttpFailureInjectionTest {
    /** 決まった応答を返す接続（ネットワークへは出ない）。 */
    private static final class Connection extends Socket {
        private final Faults faults;
        private final int id;
        private final InputStream response;
        private boolean closed;

        Connection(Faults faults, byte[] response) {
            this.faults = faults;
            this.id = faults.make("接続");
            this.response = new ByteArrayInputStream(response) {
                @Override public synchronized int read(byte[] b, int off, int len) {
                    faults.step("読む");
                    return super.read(b, off, len);
                }

                @Override public void close() throws IOException {
                    Connection.this.close(); // 本物と同じく、本文を閉じると接続も閉じる
                }
            };
        }

        @Override public void connect(SocketAddress endpoint, int timeout) { faults.step("connect"); }

        @Override public void setSoTimeout(int timeout) { faults.step("setSoTimeout"); }

        @Override public void setTcpNoDelay(boolean on) { faults.step("setTcpNoDelay"); }

        @Override public InputStream getInputStream() {
            faults.step("getInputStream");
            return response;
        }

        @Override public OutputStream getOutputStream() {
            faults.step("getOutputStream");
            return new ByteArrayOutputStream() {
                @Override public void write(byte[] b, int off, int len) {
                    faults.step("書く");
                }
            };
        }

        @Override public synchronized void close() {
            if (closed) return; // java.net.Socket は何度閉じてもよい
            closed = true;
            faults.delete("接続", id);
        }
    }

    private static final NetworkPolicy OPEN = new NetworkPolicy() {
        @Override public boolean allowExternal() { return true; }

        @Override public boolean blockPrivate() { return false; }

        @Override public boolean isHostAllowed(String host) { return true; }
    };

    private static byte[] response(String head, byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes((head + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(body);
        return out.toByteArray();
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) {
            z.write(text.getBytes(StandardCharsets.US_ASCII));
        }
        return out.toByteArray();
    }

    @FunctionalInterface
    private interface Fetch {
        void run(SafeHttpClient client) throws IOException;
    }

    private static void failEveryCall(int atLeast, List<byte[]> responses, Fetch fetch) {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private final ArrayDeque<byte[]> next = new ArrayDeque<>(responses);

            @Override
            protected void live() throws IOException {
                fetch.run(new SafeHttpClient(OPEN, () -> new Connection(faults, next.isEmpty() ? new byte[0] : next.remove())));
            }
        }) >= atLeast);
    }

    @Test
    void everyCallOfARedirectedCompressedFetchMayFail() throws IOException {
        byte[] body = gzip("hello");
        failEveryCall(16, List.of(response("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1/b", new byte[0]),
                response("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: " + body.length, body)),
                client -> assertEquals("hello", new String(client.fetchBytes("http://127.0.0.1/a", 1000), StandardCharsets.US_ASCII)));
    }

    @Test
    void everyCallOfARangeStreamMayFail() {
        failEveryCall(8, List.of(response("HTTP/1.1 206 Partial Content\r\nContent-Range: bytes 0-3/8\r\nContent-Length: 4", new byte[]{1, 2, 3, 4})),
                client -> client.streamRange("http://127.0.0.1/v", 1000, "bytes=0-3", (head, content) -> assertEquals(4, content.readAllBytes().length)));
    }

    /** 不具合: 繋ぐ途中のエラー（メモリ不足など）で、開けかけの接続が残った。 */
    @Test
    void anErrorWhileConnectingClosesTheSocket() {
        Faults faults = new Faults();
        SafeHttpClient client = new SafeHttpClient(OPEN, () -> new Socket() {
            private final int id = faults.made("接続");

            @Override public void connect(SocketAddress endpoint, int timeout) { throw new OutOfMemoryError("試験"); }

            @Override public synchronized void close() { faults.gone("接続", id); }
        });
        assertThrows(OutOfMemoryError.class, () -> client.fetchBytes("http://127.0.0.1/a", 1000));
        faults.assertNothingLeft("繋ぐ途中のエラー");
    }
}
