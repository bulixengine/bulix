package io.github.bulixengine.host.engine_and_devices;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.MediaResource;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.host.OfficialDecoders;
import io.github.bulixengine.platform.media.NativeCall;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.platform.media.VideoStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 公式の OS のデコーダの公開の作り手（計画書 §2.5 の BX-366D。公開 API だけ）: ホストは OS の関数を呼ぶ口と取得の口だけを渡す。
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

    /** ホストの資源の名前（BX-404）: 取得も {@code file:} も通らず、名前のまま聞く。無ければ開かない。 */
    @Test
    void hostNamesAreReadFromTheResourcesOfTheHost(@TempDir Path dir) throws IOException {
        List<String> asked = new ArrayList<>();
        FakeHttp http = new FakeHttp();
        Path text = Files.writeString(dir.resolve("note.mp4"), "this is not a video container", StandardCharsets.US_ASCII);
        Path gif = Files.write(dir.resolve("a.gif"), GIF);
        AtomicInteger open = new AtomicInteger();
        VideoDecoder decoder = OfficialDecoders.osVideo(NO_OS, http, () -> OfficialDecoders.DEFAULT_MAX_VIDEO_BYTES, name -> {
            asked.add(name);
            return switch (name) {
                case "mymod:media/note.mp4" -> () -> counted(text, open);
                case "mymod:media/a.gif" -> () -> counted(gif, open);
                case "mymod:media/file.gif" -> MediaResource.file(gif);
                default -> null;
            };
        });
        assertNull(decoder.open("mymod:media/none.mp4"));
        assertThrows(UnsupportedVideoException.class, () -> decoder.open("mymod:media/note.mp4"));
        for (String name : List.of("mymod:media/a.gif", "mymod:media/file.gif")) {
            try (VideoStream s = decoder.open(name)) {
                assertEquals(1, s.width());
                int[] argb = new int[1];
                assertEquals(true, s.readFrame(argb));
                assertEquals(0xFFFF0000, argb[0], name);
            }
        }
        assertEquals(0, open.get(), "開いた流れを全て閉じる");
        assertEquals(List.of("mymod:media/none.mp4", "mymod:media/note.mp4", "mymod:media/a.gif", "mymod:media/file.gif"), asked);
        assertEquals(List.of(), http.calls, "ホストの名前を取得しない");
        asked.clear();
        assertThrows(UnsupportedVideoException.class, () -> decoder.open("https://media.example.test/a.mp4"));
        assertThrows(UnsupportedVideoException.class, () -> decoder.open(text.toUri().toString()));
        assertNull(decoder.open("https:///broken"));
        assertEquals(List.of(), asked, "取得する URL とファイルを、ホストの資源として聞かない");
    }

    /** 上限はホストの資源にも、開くたびに読んだ値で効く。 */
    @Test
    void theLimitAppliesToHostResources(@TempDir Path dir) throws IOException {
        Path gif = Files.write(dir.resolve("a.gif"), GIF);
        AtomicLong limit = new AtomicLong(20);
        AtomicInteger open = new AtomicInteger();
        for (MediaResource resource : List.<MediaResource>of(() -> counted(gif, open), MediaResource.file(gif))) {
            limit.set(20);
            VideoDecoder decoder = OfficialDecoders.osVideo(NO_OS, new FakeHttp(), limit::get, name -> resource);
            assertThrows(UnsupportedVideoException.class, () -> decoder.open("mymod:a.gif"), "20 バイトで切れた GIF");
            limit.set(1000);
            decoder.open("mymod:a.gif").close();
            assertEquals(0, open.get());
        }
    }

    private static InputStream counted(Path file, AtomicInteger open) throws IOException {
        open.incrementAndGet();
        return new FilterInputStream(Files.newInputStream(file)) {
            @Override
            public void close() throws IOException {
                open.decrementAndGet();
                super.close();
            }
        };
    }

    /** 1 × 1 の赤い GIF。 */
    private static final byte[] GIF = java.util.HexFormat.of().parseHex(
            "47494638396101000100800000ff0000ffffff2c00000000010001000002024401003b");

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
