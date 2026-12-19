package io.github.bulixengine.core.media;

import io.github.bulixengine.web.HTMLMediaElement;
import io.github.bulixengine.web.HTMLVideoElement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.web.Element;
import io.github.bulixengine.common.StandaloneHost;
import io.github.bulixengine.core.text.model.FontResolver;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 要素の再生の Java の口（HTMLMediaElement の {@code play}・{@code pause}・{@code currentTime}・{@code playbackRate}・{@code duration}・
 * {@code ended}。計画書 §3.8 M6i ⑤）: ページが書いた操作はビューの {@link MediaControls} に {@code src} を鍵に溜まり、ホストが描く拍に
 * {@link MediaControls#sync} で再生へ写し、再生の様子を書き戻す。偽の流れで写した操作を記録して確かめる。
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
            MediaControls controls = host.ui().interactionState().media();
            Element v = host.document().getElementById("v");
            Element w = host.document().getElementById("w");
            Recorder r = new Recorder();
            VideoPlayer p = player(r);

            assertFalse(((HTMLMediaElement) v).isPaused(), "動画は止めるまで自ずと再生する");
            assertEquals(1.0, ((HTMLMediaElement) v).getPlaybackRate());
            assertTrue(Double.isNaN(((HTMLMediaElement) v).getDuration()), "再生へ繋がる前の長さは分からない");
            controls.sync(SRC, p);
            assertEquals(10.0, ((HTMLMediaElement) v).getDuration(), "ホストが書き戻した長さ");

            ((HTMLMediaElement) v).pause();
            assertTrue(((HTMLMediaElement) v).isPaused());
            assertTrue(((HTMLMediaElement) w).isPaused(), "同じ src の要素は 1 本の再生を共有する");
            ((HTMLMediaElement) v).setPlaybackRate(2);
            ((HTMLMediaElement) v).setCurrentTime(3.5);
            assertEquals(3.5, ((HTMLMediaElement) v).getCurrentTime(), "代入した位置をすぐに返す");
            assertTrue(controls.sync(SRC, p), "位置を動かしたことをホストへ知らせる");
            assertTrue(r.log.containsAll(List.of("paused=true", "speed=2.0", "seek=3500000")), r.log.toString());
            assertFalse(controls.sync(SRC, p), "同じ移動を 2 度は写さない");

            r.position = 9_000_000;
            r.ended = true;
            controls.sync(SRC, p);
            assertEquals(9.0, ((HTMLMediaElement) v).getCurrentTime());
            assertTrue(((HTMLMediaElement) v).isEnded());
            ((HTMLMediaElement) v).play();
            assertFalse(((HTMLMediaElement) v).isPaused());
            assertEquals(0.0, ((HTMLMediaElement) v).getCurrentTime(), "終わった再生は頭から");
            controls.sync(SRC, p);
            assertTrue(r.log.contains("seek=0"), r.log.toString());
            assertTrue(r.log.contains("paused=false"), r.log.toString());

            ((HTMLMediaElement) v).setPlaybackRate(-1);
            ((HTMLMediaElement) v).setPlaybackRate(Double.NaN);
            assertEquals(2.0, ((HTMLMediaElement) v).getPlaybackRate(), "正でない・数でない速さは無視する");

            Element d = host.document().getElementById("d");
            assertFalse(d instanceof HTMLMediaElement, "動画でない要素は再生の操作を持たない（M6f-3A: HTMLMediaElement の型だけにある）");
            assertTrue(v instanceof HTMLVideoElement);
            p.close();
        }
    }

    @Test
    void seekBeforeThePlayerOpensIsAppliedWhenItOpens() {
        Recorder r = new Recorder();
        VideoPlayerTest.ManualExecutor ex = new VideoPlayerTest.ManualExecutor();
        VideoPlayer p = new VideoPlayer(VideoPlayerTest.source(src -> r), SRC, true, ex);
        MediaControls controls = new MediaControls();
        MediaControls.Entry e = controls.entry(SRC);
        e.setPaused(true);
        e.seek(2_000_000);
        controls.sync(SRC, p);
        assertEquals(2_000_000, e.positionMicros(), "開く前は頼んだ位置を答える");
        ex.runAll();
        assertTrue(r.log.containsAll(List.of("paused=true", "seek=2000000")), "開いたら溜めた操作を写す: " + r.log);
        p.close();
    }

    @Test
    void forgetsOldSourcesPastTheLimit() {
        MediaControls controls = new MediaControls();
        controls.entry("first").setPaused(true);
        for (int i = 0; i < MediaControls.MAX_ENTRIES; i++) controls.entry("s" + i);
        assertEquals(null, controls.find("first"), "上限を越えたら覚えた欄を捨てる");
    }
}
