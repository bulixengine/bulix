package io.github.bulixengine.core.l1_base.media;

import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 復号の口だけを読む {@link VideoPlayer}（BX-261）の寿命: 開く・閉じるのは実行器で、開く前の {@code loop} を覚えて渡し、
 * 開いている間に閉じられた流れも返す。実行器は手で回す列にして、仕事の順を決める（実時間を待たない）。
 */
class VideoPlayerTest {

    /** 渡された仕事を溜め、{@link #runAll} で回す実行器。 */
    static final class ManualExecutor implements Executor {
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();

        @Override
        public void execute(Runnable command) {
            queue.add(command);
        }

        void runAll() {
            while (!queue.isEmpty()) queue.poll().run();
        }
    }

    /** 開く仕事（投げてよい）。 */
    interface Opener {
        VideoFeed open(String src) throws IOException;
    }

    static VideoSource source(Opener opener) {
        return new VideoSource() {
            @Override
            public VideoFeed open(String src) throws IOException {
                return opener.open(src);
            }

            @Override
            public boolean supported() {
                return true;
            }
        };
    }

    static final class Stream implements VideoFeed {
        final List<String> log = new ArrayList<>();
        int w = 4, h = 3;
        boolean audio;
        int audioLeft;

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public boolean hasAudio() { return audio; }
        @Override public int audioSampleRate() { return 48000; }
        @Override public int audioChannels() { return 2; }

        @Override
        public boolean readFrame(int[] argb) {
            log.add("frame");
            java.util.Arrays.fill(argb, 0xFF00FF00);
            return true;
        }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            return audioLeft-- > 0 ? 64 : 0;
        }

        @Override public void clearAudio() { log.add("clearAudio"); }
        @Override public void setLoop(boolean loop) { log.add("loop=" + loop); }
        @Override public void close() { log.add("close"); }
    }

    @Test
    @DisplayName("開くのは実行器で、開く前に受けた loop を開いたときに流れへ渡す")
    void opensOnTheExecutorAndAppliesThePendingLoop() {
        ManualExecutor ex = new ManualExecutor();
        Stream stream = new Stream();
        List<String> opened = new ArrayList<>();
        VideoPlayer p = new VideoPlayer(source(src -> {
            opened.add(src);
            return stream;
        }), "https://drive.google.com/file/d/ABC/view@2", false, ex);
        assertTrue(opened.isEmpty(), "呼び手のスレッドでは開かない");
        assertNull(p.update());
        p.applyAttributes(true);

        ex.runAll();
        assertEquals(List.of("https://drive.google.com/uc?export=download&id=ABC"), opened,
                "末尾の @… を外し、共有の URL を直接の取得の URL にして渡す");
        assertEquals(List.of("loop=true"), stream.log);
        assertTrue(p.isInitialized());
        assertTrue(p.isOpen());
        assertEquals(4, p.width());
        assertEquals(3, p.height());
        assertEquals(0xFF00FF00, p.update().get(3, 2));

        p.applyAttributes(true);
        assertEquals(1, stream.log.stream().filter(s -> s.startsWith("loop=")).count(), "loop は変わったときだけ伝える");
        p.applyAttributes(false);
        assertTrue(stream.log.contains("loop=false"));
    }

    @Test
    @DisplayName("閉じると流れを実行器で閉じ、それ以降は何も読まない")
    void closeReleasesTheStreamOnTheExecutor() {
        ManualExecutor ex = new ManualExecutor();
        Stream stream = new Stream();
        VideoPlayer p = new VideoPlayer(source(src -> stream), "https://e.test/a.mp4", false, ex);
        ex.runAll();
        p.close();
        assertFalse(stream.log.contains("close"), "閉じる仕事は実行器へ渡す（描画スレッドを止めない）");
        ex.runAll();
        assertTrue(stream.log.contains("close"));
        assertTrue(p.isClosed());
        assertFalse(p.isOpen());
        assertNull(p.update());
        assertEquals(0, p.readAudio(ByteBuffer.allocate(8), 8));
        p.close(); // 2 度目は何もしない
        assertEquals(0, ex.queue.size());
    }

    @Test
    @DisplayName("開いている間に閉じられたら、開いた流れをすぐ返す")
    void closingWhileOpeningReleasesTheLateStream() {
        ManualExecutor ex = new ManualExecutor();
        Stream stream = new Stream();
        VideoPlayer p = new VideoPlayer(source(src -> stream), "https://e.test/a.mp4", false, ex);
        p.close();
        ex.runAll();
        assertEquals(List.of("close"), stream.log, "閉じた後に届いた流れは持たずに閉じる");
        assertFalse(p.isOpen());
    }

    @Test
    @DisplayName("実行器が止まっていれば、閉じる仕事はその場で行う")
    void closeFallsBackWhenTheExecutorRejects() {
        ManualExecutor open = new ManualExecutor();
        Stream stream = new Stream();
        boolean[] rejecting = {false};
        Executor ex = r -> {
            if (rejecting[0]) throw new RejectedExecutionException("shut down");
            open.execute(r);
        };
        VideoPlayer p = new VideoPlayer(source(src -> stream), "https://e.test/a.mp4", false, ex);
        open.runAll();
        rejecting[0] = true;
        p.close();
        assertTrue(stream.log.contains("close"));
    }

    @Test
    @DisplayName("再生できない口は開かずに失敗にする")
    void unsupportedDecoderIsNeverOpened() {
        ManualExecutor ex = new ManualExecutor();
        VideoPlayer p = new VideoPlayer(VideoSource.NONE, "https://e.test/a.mp4", false, ex);
        assertTrue(p.isFailed());
        assertTrue(ex.queue.isEmpty(), "開く仕事を出さない");
        VideoPlayer none = new VideoPlayer(null, "https://e.test/a.mp4", false, ex);
        assertTrue(none.isFailed());
        assertTrue(ex.queue.isEmpty());
    }

    @Test
    @DisplayName("開けない・投げる・映像も音声も無い流れは失敗になり、流れは返す")
    void failuresMarkThePlayerFailed() {
        ManualExecutor ex = new ManualExecutor();
        VideoPlayer nothing = new VideoPlayer(source(src -> null), "https://e.test/a.mp4", false, ex);
        VideoPlayer io = new VideoPlayer(source(src -> {
            throw new IOException("404");
        }), "https://e.test/b.mp4", false, ex);
        VideoPlayer link = new VideoPlayer(source(src -> {
            throw new UnsatisfiedLinkError("no dll");
        }), "https://e.test/c.mp4", false, ex);
        Stream empty = new Stream();
        empty.w = 0;
        empty.h = 0;
        VideoPlayer blank = new VideoPlayer(source(src -> empty), "https://e.test/d.mp4", false, ex);
        ex.runAll();
        List<VideoPlayer> players = List.of(nothing, io, link, blank);
        for (int i = 0; i < players.size(); i++) {
            VideoPlayer p = players.get(i);
            assertTrue(p.isFailed(), "失敗の種類 " + i);
            assertFalse(p.isOpen(), "失敗の種類 " + i);
            assertNull(p.update(), "失敗の種類 " + i);
        }
        assertTrue(empty.log.contains("close"), "持たなかった流れは閉じる");
    }

    @Test
    @DisplayName("音声だけの流れは開いて音を読めるが、映像のフレームは返さない")
    void audioOnlyStreamsOpenWithoutFrames() {
        ManualExecutor ex = new ManualExecutor();
        Stream stream = new Stream();
        stream.w = 0;
        stream.h = 0;
        stream.audio = true;
        stream.audioLeft = 2;
        VideoPlayer p = new VideoPlayer(source(src -> stream), "https://e.test/a.mp3", false, ex);
        ex.runAll();
        assertTrue(p.isOpen());
        assertFalse(p.isInitialized());
        assertTrue(p.hasAudio());
        assertEquals(48000, p.audioSampleRate());
        assertEquals(2, p.audioChannels());
        ByteBuffer buf = ByteBuffer.allocate(128);
        assertEquals(64, p.readAudio(buf, 128));
        assertNull(p.update(), "鳴らすホストの取り込みは音声を読み捨てない");
        assertEquals(64, p.readAudio(buf, 128));
        assertEquals(0, p.readAudio(buf, 128));
        p.clearAudio();
        assertTrue(stream.log.contains("clearAudio"));
    }

    @Test
    @DisplayName("鳴らさないホストは取り込みのたびに溜まった音声を読み捨てる")
    void drainingPlayerReadsAudioAway() {
        ManualExecutor ex = new ManualExecutor();
        Stream stream = new Stream();
        stream.audio = true;
        stream.audioLeft = 5;
        VideoPlayer p = new VideoPlayer(source(src -> stream), "https://e.test/a.mp4", true, ex);
        ex.runAll();
        assertNotNull(p.update());
        assertTrue(stream.audioLeft <= 0);
    }
}
