package io.github.bulixengine.core.media.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.media.VideoFeed;
import io.github.bulixengine.core.raster.GifAnimationTest;
import io.github.bulixengine.platform.media.NativeCall;
import org.junit.jupiter.api.Test;

/**
 * 取得をホストに任せた面（MOD）では、遠くの GIF（{@code <img src="https://….gif">}）は復号の口へ動画として渡る。公式の OS のデコーダは
 * GIF を OS のデコーダに頼らず純 Java で流す（M6f-7H-7。MOD の頁で GIF が「再生できない」の画になっていた）。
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

    /** 単調な時計は負の値も返す。止めている間は進まず、続きから再開する（M6f-9。以前は「止めた時刻が 0 以上」で止めたかを見分けた）。 */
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
