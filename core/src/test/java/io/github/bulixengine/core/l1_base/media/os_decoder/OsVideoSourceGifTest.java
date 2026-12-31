package io.github.bulixengine.core.l1_base.media.os_decoder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.StreamByteSource;
import io.github.bulixengine.core.l1_base.raster.image_decoding.GifAnimationTest;
import io.github.bulixengine.platform.media.NativeCall;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 取得をホストに任せた面（MOD）では、遠くの GIF（{@code <img src="https://….gif">}）は復号の口へ動画として渡る。公式の OS のデコーダは
 * GIF を OS のデコーダに頼らず純 Java で流す（BX-368。MOD の頁で GIF が「再生できない」の画になっていた）。
 */
class OsVideoSourceGifTest {

    /** GIF は OS を呼ばない（呼んだら落とす）。 */
    private static final NativeCall NO_OS = (NativeCall) java.lang.reflect.Proxy.newProxyInstance(
            NativeCall.class.getClassLoader(), new Class<?>[] {NativeCall.class}, (proxy, method, args) -> {
                throw new AssertionError("GIF で OS のデコーダを呼んだ: " + method.getName());
            });

    @Test
    void aRemoteGifPlaysItsFramesByTheClockWithoutTheOsDecoder() throws Exception {
        byte[] gif = GifAnimationTest.gif(4, 3, 10); // 赤→緑→青、各 100 ms
        Clock.Manual clock = new Clock.Manual();
        try (VideoFeed feed = new OsVideoSource(NO_OS, OsVideoSourceContract.server(gif), clock).open("https://example.test/earth.gif")) {
            assertEquals(4, feed.width());
            assertEquals(3, feed.height());
            assertFalse(feed.hasAudio());
            assertEquals(300_000, feed.durationMicros());
            feed.setLoop(true);
            int[] argb = new int[12];
            assertTrue(feed.readFrame(argb), "最初のフレームが出ない");
            assertEquals(0xFFFF0000, argb[0], "最初は赤");
            assertFalse(feed.readFrame(argb), "時計が進まない間は同じフレーム");
            clock.advanceMillis(150);
            assertTrue(feed.readFrame(argb));
            assertEquals(0xFF00FF00, argb[0], "150 ms で緑");
            clock.advanceMillis(200);
            assertTrue(feed.readFrame(argb));
            assertEquals(0xFFFF0000, argb[0], "350 ms で繰り返して赤");
            assertFalse(feed.isEnded());
        }
    }

    /** 圧縮した JAR の中の GIF（ホストが流れを渡す。BX-404）は、同じ中身のファイルと、どの時刻でも同じ絵になる。上限を越えた先は無いものとして読む。 */
    @Test
    void aGifInACompressedJarPlaysFrameByFrameLikeTheSameFile(@TempDir Path dir) throws Exception {
        byte[] gif = GifAnimationTest.gif(16, 9, 7);
        Path file = Files.write(dir.resolve("a.gif"), gif);
        PackedMedia jar = new PackedMedia(dir.resolve("a.jar"), Map.of("a.gif", gif));
        Clock.Manual clock = new Clock.Manual();
        OsVideoSource source = new OsVideoSource(NO_OS, OsVideoSourceContract.server(gif), clock, () -> 1L << 20, (name, max) -> new StreamByteSource(() -> jar.open(name.substring("mod:".length())), max));
        int shown = 0;
        try (VideoFeed a = source.open(file.toUri().toString()); VideoFeed b = source.open("mod:a.gif")) {
            assertEquals(0, jar.open.get(), "全体を読んだら閉じる");
            assertEquals(a.durationMicros(), b.durationMicros());
            a.setLoop(true);
            b.setLoop(true);
            int[] fromFile = new int[16 * 9], fromJar = new int[16 * 9];
            for (int step = 0; step < 60; step++) {
                if (step == 40) {
                    a.seek(70_000);
                    b.seek(70_000);
                }
                boolean fresh = a.readFrame(fromFile);
                assertEquals(fresh, b.readFrame(fromJar), "絵が替わる時刻: " + step);
                assertArrayEquals(fromFile, fromJar, "絵: " + step);
                if (fresh) shown++;
                clock.advanceMillis(17);
            }
        }
        assertTrue(shown > 10, "絵が替わっていく: " + shown);
        OsVideoSource small = new OsVideoSource(NO_OS, OsVideoSourceContract.server(gif), clock, () -> 20, (name, max) -> new StreamByteSource(() -> jar.open("a.gif"), max));
        assertThrows(IOException.class, () -> small.open("mod:a.gif"));
        assertEquals(0, jar.open.get(), "読めなければ閉じる");
    }

    /** 単調な時計は負の値も返す。止めている間は進まず、続きから再開する（BX-373。以前は「止めた時刻が 0 以上」で止めたかを見分けた）。 */
    @Test
    void pausingWorksWhenTheMonotonicClockIsNegative() throws Exception {
        byte[] gif = GifAnimationTest.gif(4, 3, 10);
        Clock.Manual clock = new Clock.Manual(-5_000_000_000_000L);
        try (VideoFeed feed = new OsVideoSource(NO_OS, OsVideoSourceContract.server(gif), clock).open("https://example.test/earth.gif")) {
            int[] argb = new int[12];
            assertTrue(feed.readFrame(argb));
            clock.advanceMillis(50);
            feed.setPaused(true);
            clock.advanceMillis(100);
            assertFalse(feed.readFrame(argb), "止めている間は進まない");
            assertEquals(50_000, feed.positionMicros());
            feed.setPaused(false);
            clock.advanceMillis(60);
            assertTrue(feed.readFrame(argb));
            assertEquals(0xFF00FF00, argb[0], "110 ms の所の緑");
        }
    }
}
