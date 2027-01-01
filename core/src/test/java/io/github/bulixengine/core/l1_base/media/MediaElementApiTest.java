package io.github.bulixengine.core.l1_base.media;

import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.api.html.HTMLMediaElement;
import io.github.bulixengine.api.html.HTMLVideoElement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 要素の再生の Java の口（HTMLMediaElement の {@code play}・{@code pause}・{@code currentTime}・{@code playbackRate}・{@code duration}・
 * {@code ended}。計画書 §3.8 BX-216 ⑤）: ページが書いた操作は要素が今の {@code src} ごとに持つ {@link MediaPlayback} に溜まり（BX-367B）、
 * ホストが描く拍に {@link MediaPlayback#sync} で再生へ写し、再生の様子を書き戻す。偽の流れで写した操作を記録して確かめる。
 */
class MediaElementApiTest {
    private static final String SRC = "https://e.test/a.mp4";

    /** 操作を記録する偽の流れ（位置は頼んだ位置、長さは 10 秒）。 */
    static final class Recorder implements VideoFeed {
        final List<String> log = new ArrayList<>();
        long position;
        boolean ended;

        @Override public int width() { return 4; }
        @Override public int height() { return 3; }
        @Override public boolean hasAudio() { return false; }
        @Override public int audioSampleRate() { return 0; }
        @Override public int audioChannels() { return 0; }
        @Override public boolean readFrame(int[] argb) { return false; }
        @Override public int readAudio(ByteBuffer dst, int maxBytes) { return 0; }
        @Override public void clearAudio() {}
        @Override public void setLoop(boolean loop) {}
        @Override public void close() {}
        @Override public void setPaused(boolean paused) { log.add("paused=" + paused); }
        @Override public void setSpeed(double speed) { log.add("speed=" + speed); }

        @Override
        public void seek(long micros) {
            log.add("seek=" + micros);
            position = micros;
            ended = false;
        }

        @Override public long positionMicros() { return position; }
        @Override public long durationMicros() { return 10_000_000; }
        @Override public boolean isEnded() { return ended; }
    }

    private static VideoPlayer player(Recorder r) {
        VideoPlayerTest.ManualExecutor ex = new VideoPlayerTest.ManualExecutor();
        VideoPlayer p = new VideoPlayer(VideoPlayerTest.source(src -> r), SRC, true, ex);
        ex.runAll();
        return p;
    }

    @Test
    void elementControlsReachThePlayerAndReportItsState() throws Exception {
        String html = "<video id=v src='" + SRC + "'></video><video id=w src='" + SRC + "'></video><div id=d></div>";
        try (StandaloneHost host = new StandaloneHost(html, 200, 100, FontResolver.FALLBACK)) {
            Element v = host.document().getElementById("v");
            Element w = host.document().getElementById("w");
            MediaPlayback controls = ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) v).mediaPlayback();
            Recorder r = new Recorder();
            VideoPlayer p = player(r);

            assertFalse(((HTMLMediaElement) v).isPaused(), "動画は止めるまで自ずと再生する");
            assertEquals(1.0, ((HTMLMediaElement) v).getPlaybackRate());
            assertTrue(Double.isNaN(((HTMLMediaElement) v).getDuration()), "再生へ繋がる前の長さは分からない");
            controls.sync(p);
            assertEquals(10.0, ((HTMLMediaElement) v).getDuration(), "ホストが書き戻した長さ");
            assertTrue(Double.isNaN(((HTMLMediaElement) w).getDuration()), "同じ src の別の要素には書き戻さない");

            ((HTMLMediaElement) v).pause();
            assertTrue(((HTMLMediaElement) v).isPaused());
            assertFalse(((HTMLMediaElement) w).isPaused(), "同じ src の要素は再生を分け合わない（BX-367B）");
            ((HTMLMediaElement) v).setPlaybackRate(2);
            ((HTMLMediaElement) v).setCurrentTime(3.5);
            assertEquals(3.5, ((HTMLMediaElement) v).getCurrentTime(), "代入した位置をすぐに返す");
            assertTrue(controls.sync(p), "位置を動かしたことをホストへ知らせる");
            assertTrue(r.log.containsAll(List.of("paused=true", "speed=2.0", "seek=3500000")), r.log.toString());
            assertFalse(controls.sync(p), "同じ移動を 2 度は写さない");
            assertEquals(0.0, ((HTMLMediaElement) w).getCurrentTime(), "別の要素の位置は動かない");

            r.position = 9_000_000;
            r.ended = true;
            controls.sync(p);
            assertEquals(9.0, ((HTMLMediaElement) v).getCurrentTime());
            assertTrue(((HTMLMediaElement) v).isEnded());
            ((HTMLMediaElement) v).play();
            assertFalse(((HTMLMediaElement) v).isPaused());
            assertEquals(0.0, ((HTMLMediaElement) v).getCurrentTime(), "終わった再生は頭から");
            controls.sync(p);
            assertTrue(r.log.contains("seek=0"), r.log.toString());
            assertTrue(r.log.contains("paused=false"), r.log.toString());

            ((HTMLMediaElement) v).setPlaybackRate(-1);
            ((HTMLMediaElement) v).setPlaybackRate(Double.NaN);
            assertEquals(2.0, ((HTMLMediaElement) v).getPlaybackRate(), "正でない・数でない速さは無視する");

            Element d = host.document().getElementById("d");
            assertFalse(d instanceof HTMLMediaElement, "動画でない要素は再生の操作を持たない（BX-361A: HTMLMediaElement の型だけにある）");
            assertTrue(v instanceof HTMLVideoElement);
            p.close();
        }
    }

    @Test
    void seekBeforeThePlayerOpensIsAppliedWhenItOpens() {
        Recorder r = new Recorder();
        VideoPlayerTest.ManualExecutor ex = new VideoPlayerTest.ManualExecutor();
        VideoPlayer p = new VideoPlayer(VideoPlayerTest.source(src -> r), SRC, true, ex);
        MediaPlayback e = new MediaPlayback(SRC);
        e.setPaused(true);
        e.seek(2_000_000);
        e.sync(p);
        assertEquals(2_000_000, e.positionMicros(), "開く前は頼んだ位置を答える");
        ex.runAll();
        assertTrue(r.log.containsAll(List.of("paused=true", "seek=2000000")), "開いたら溜めた操作を写す: " + r.log);
        p.close();
    }

    /**
     * 要素は今の {@code src} ごとに 1 つの再生の状態を持つ（BX-367B）: 同じ {@code src} の間は同じ実体、{@code src} を替えると止めていない・
     * 先頭・等速の新しい実体で、戻しても前の状態は使わない。{@code src} の無い要素は持たない。
     */
    @Test
    void anElementHasOnePlaybackPerSrcAndANewSrcStartsFresh() {
        try (StandaloneHost host = new StandaloneHost("<video id=v src='" + SRC + "'></video><video id=n></video>", 200, 100, FontResolver.FALLBACK)) {
            var v = (io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) host.document().getElementById("v");
            MediaPlayback first = v.mediaPlayback();
            assertTrue(first == v.mediaPlayback(), "同じ src の間は同じ実体");
            ((HTMLMediaElement) v).pause();
            ((HTMLMediaElement) v).setCurrentTime(4);
            ((HTMLMediaElement) v).setPlaybackRate(2);
            v.setAttribute("src", "https://e.test/b.mp4");
            assertFalse(((HTMLMediaElement) v).isPaused(), "新しい src は止めていない");
            assertEquals(0.0, ((HTMLMediaElement) v).getCurrentTime(), "新しい src は先頭");
            assertEquals(1.0, ((HTMLMediaElement) v).getPlaybackRate(), "新しい src は等速");
            MediaPlayback second = v.mediaPlayback();
            assertTrue(second != first && "https://e.test/b.mp4".equals(second.src()));
            v.setAttribute("src", SRC);
            assertTrue(v.mediaPlayback() != first, "前の src に戻しても前の状態は使わない");
            assertEquals(null, ((io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement) host.document().getElementById("n")).mediaPlayback(),
                    "src の無い要素は持たない");
        }
    }

    /** ホストが開き直した再生（要素を外して戻した・上限で閉じた後）は、今の位置から続ける（BX-367B）。 */
    @Test
    void aReopenedPlayerContinuesFromThePosition() {
        Recorder r = new Recorder();
        MediaPlayback e = new MediaPlayback(SRC);
        VideoPlayer first = player(r);
        r.position = 6_000_000;
        e.sync(first);
        first.close();
        Recorder r2 = new Recorder();
        VideoPlayer again = player(r2);
        e.reopened();
        assertTrue(e.sync(again), "今の位置への移動として写す");
        assertTrue(r2.log.contains("seek=6000000"), r2.log.toString());
        assertEquals(6.0, e.positionMicros() / 1e6);
        again.close();
    }
}
