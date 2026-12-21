package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.host.OfficialDecoders;
import io.github.bulixengine.platform.media.NativeCall;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import io.github.bulixengine.platform.media.VideoDecoder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 公式の OS のデコーダの公開の作り手（PUBLIC_API_DESIGN の M6f-7G-4。公開 API だけ）: ホストは OS の関数を呼ぶ口と取得の口だけを渡す。
 * 形式が分からない入れ物は OS を呼ぶ前に公開の {@link UnsupportedVideoException}（取得の失敗と分けた「再生できない」）で断り、
 * {@code http(s)} はホストが渡した取得の口で読み、読む位置の上限は開くたびに読む。MOD の {@code OsVideoDecoder} が使う口（以前は内部の
 * {@code OsVideoSource}・{@code VideoFeed}・{@code Clock}）。
 */
class OfficialDecodersContractTest {

    /** OS を呼ぶと落ちる口（分離の段で断る入力では呼ばれない）。 */
    private static final NativeCall NO_OS = new NativeCall() {
        @Override public long open(String library) { throw new AssertionError("OS を呼んだ: " + library); }
        @Override public long find(long library, String name) { throw new AssertionError(); }
        @Override public long call(long function, String signature, long... args) { throw new AssertionError(); }
        @Override public long malloc(long bytes) { throw new AssertionError(); }
        @Override public void free(long address) { throw new AssertionError(); }
        @Override public int getInt(long address) { throw new AssertionError(); }
        @Override public long getLong(long address) { throw new AssertionError(); }
        @Override public void putInt(long address, int value) { throw new AssertionError(); }
        @Override public void putLong(long address, long value) { throw new AssertionError(); }
        @Override public void read(long address, byte[] dst, int off, int len) { throw new AssertionError(); }
        @Override public void write(long address, byte[] src, int off, int len) { throw new AssertionError(); }
    };

    /** 範囲取得の呼び出しを書き留め、本文として入れ物でない文字を返す取得の口。 */
    private static final class FakeHttp implements HttpFetcher {
        final List<String> calls = new ArrayList<>();
        final byte[] body = "this is not a video container, just text".getBytes(StandardCharsets.US_ASCII);

        @Override public boolean isUrlAllowed(String url) { return true; }
        @Override public byte[] fetchBytes(String url, long maxBytes) { throw new AssertionError("範囲取得だけを使う"); }
        @Override public byte[] fetchBytesFromTrustedHosts(String url, long maxBytes, Set<String> hosts) { throw new AssertionError(); }
        @Override public void downloadFromTrustedHosts(String url, long maxBytes, Set<String> hosts, Path target) { throw new AssertionError(); }

        @Override
        public void streamRange(String url, long maxBytes, String rangeHeader, StreamConsumer consumer) throws IOException {
            calls.add(url + " " + rangeHeader + " max=" + maxBytes);
            consumer.accept(new StreamHead(200, body.length, null, "video/mp4", "bytes"), new java.io.ByteArrayInputStream(body));
        }
    }

    @Test
    void anUnknownLocalContainerIsUnsupportedWithoutCallingTheOs(@TempDir Path dir) throws IOException {
        Path notAVideo = dir.resolve("note.mp4");
        Files.writeString(notAVideo, "this is not a video container", StandardCharsets.US_ASCII);
        VideoDecoder decoder = OfficialDecoders.osVideo(NO_OS, new FakeHttp(), () -> OfficialDecoders.DEFAULT_MAX_VIDEO_BYTES);
        assertThrows(UnsupportedVideoException.class, () -> decoder.open(notAVideo.toUri().toString()));
    }

    @Test
    void remoteVideosAreReadThroughTheHostFetcherWithTheCurrentLimit() {
        FakeHttp http = new FakeHttp();
        AtomicLong limit = new AtomicLong(1_000_000);
        VideoDecoder decoder = OfficialDecoders.osVideo(NO_OS, http, limit::get);
        assertThrows(UnsupportedVideoException.class, () -> decoder.open("https://media.example.test/a.mp4"));
        limit.set(16);
        assertThrows(UnsupportedVideoException.class, () -> decoder.open("https://media.example.test/b.mp4"));
        assertEquals("https://media.example.test/a.mp4 bytes=0-999999 max=1000000", http.calls.get(0), "ホストが渡した取得の口で、上限までの範囲を読む");
        assertEquals(true, http.calls.contains("https://media.example.test/b.mp4 bytes=0-15 max=16"), "上限は開くたびに読む: " + http.calls);
    }

    @Test
    void aFetchFailureIsAPlainIoErrorNotUnsupported() {
        VideoDecoder decoder = OfficialDecoders.osVideo(NO_OS, HttpFetcher.create(new NetworkPolicy() {
            @Override public boolean allowExternal() { return false; }
            @Override public boolean blockPrivate() { return true; }
            @Override public boolean isHostAllowed(String host) { return true; }
        }), () -> OfficialDecoders.DEFAULT_MAX_VIDEO_BYTES);
        IOException e = assertThrows(IOException.class, () -> decoder.open("https://media.example.test/c.mp4"));
        assertFalse(e instanceof UnsupportedVideoException, "取得の失敗は「再生できない」と分ける: " + e);
        assertInstanceOf(IOException.class, e);
    }
}
