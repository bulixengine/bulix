package io.github.bulixengine.core.l1_base.media.video_frames;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.VideoAudio;
import io.github.bulixengine.core.l1_base.media.VideoPlayer;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.media.AudioOutput;
import java.nio.ByteBuffer;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

/**
 * {@link VideoPlayer} と {@link VideoAudio} の寿命（BX-389）: 復号の口・音の出口・実行器の呼び出しが 1 つ失敗しても、開いた流れと出口を 1 度ずつ
 * 閉じ、閉じた後の呼び出しは何も開き直さない。
 */
class MediaPlaybackFailureTest {
    /** 音と映像を持つ流れ。 */
    private static final class Feed implements VideoFeed {
        private final Faults faults;
        private final int id;
        private int audio = 64;

        Feed(Faults faults) {
            this.faults = faults;
            this.id = faults.make("流れ");
        }

        private <T> T call(String name, T value) {
            if (!faults.alive("流れ", id)) faults.misuse("閉じた流れの " + name);
            faults.step(name);
            return value;
        }

        @Override public int width() { return call("width", 4); }
        @Override public int height() { return call("height", 2); }
        @Override public boolean readFrame(int[] argb) { return call("readFrame", true); }
        @Override public boolean hasAudio() { return call("hasAudio", true); }
        @Override public int audioSampleRate() { return call("audioSampleRate", 48000); }
        @Override public int audioChannels() { return call("audioChannels", 2); }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            int n = Math.min(audio, maxBytes);
            audio -= n;
            return call("readAudio", n);
        }

        @Override public void clearAudio() { call("clearAudio", 0); }
        @Override public void setLoop(boolean loop) { call("setLoop", 0); }
        @Override public void seek(long micros) { call("seek", 0); }
        @Override public void setPaused(boolean paused) { call("setPaused", 0); }
        @Override public void close() { faults.delete("流れ", id); }
    }

    private static VideoSource source(Faults faults) {
        return new VideoSource() {
            @Override public VideoFeed open(String src) { return new Feed(faults); }

            @Override public boolean supported() { return true; }
        };
    }

    /** 断ることのある実行器（その場で走らせる）。 */
    private static Executor executor(Faults faults) {
        return task -> {
            if (faults.fails("実行器")) throw new RejectedExecutionException("実行器");
            task.run();
        };
    }

    @Test
    void everyCallOfTheStreamMayFail() {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private VideoPlayer player;

            @Override
            protected void live() {
                try {
                    player = new VideoPlayer(source(faults), "http://example.test/a.mp4", true, executor(faults));
                } catch (RejectedExecutionException e) {
                    throw faults.caused(e);
                }
                player.applyAttributes(true);
                player.update();
                player.seek(10);
                player.setPaused(true);
                player.close();
            }

            @Override
            protected void after(String when) {
                if (player == null) return;
                player.close();
                player.close();
                assertFalse(player.isActive(), "閉じた再生は描き直しを起こさない");
                assertEquals(null, player.update());
            }
        }) > 12);
    }

    /** 開く途中のエラー（メモリ不足など）でも「開いている途中」のままにしない（描き直しを起こし続けない）。 */
    @Test
    void anErrorWhileOpeningEndsAsAFailure() {
        VideoPlayer[] player = new VideoPlayer[1];
        assertThrows(OutOfMemoryError.class, () -> {
            Runnable[] opening = new Runnable[1];
            player[0] = new VideoPlayer(new VideoSource() {
                @Override public VideoFeed open(String src) { throw new OutOfMemoryError("試験"); }

                @Override public boolean supported() { return true; }
            }, "http://example.test/a.mp4", true, task -> opening[0] = task);
            opening[0].run();
        });
        assertTrue(player[0].isFailed());
        assertFalse(player[0].isActive());
    }

    /** 音の出口。 */
    private static final class Output implements AudioOutput {
        private final Faults faults;
        private final int id;
        private int room = 1 << 16;

        Output(Faults faults) {
            this.faults = faults;
            this.id = faults.make("出口");
        }

        @Override public boolean open(int sampleRate, int channels) {
            faults.step("open");
            return true;
        }

        @Override public int available() {
            faults.step("available");
            return room;
        }

        @Override public int write(byte[] pcm, int off, int len) {
            faults.step("write");
            room -= len;
            return len;
        }

        @Override public void pause(boolean paused) { faults.step("pause"); }

        @Override public void flush() { faults.step("flush"); }

        @Override public void close() { faults.delete("出口", id); }
    }

    @Test
    void everyCallOfTheAudioOutputMayFail() {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private final VideoPlayer player = new VideoPlayer(source(new Faults()), "http://example.test/a.mp4", false, Runnable::run);
            private final VideoAudio audio = new VideoAudio(() -> new Output(faults));

            @Override
            protected void live() {
                audio.pump(player, false, 0);
                audio.pump(player, true, 16);
                player.setPaused(true);
                audio.pump(player, false, 32);
                audio.close();
            }

            @Override
            protected void after(String when) {
                if (faults.failed != null) audio.pump(player, false, 48); // 失敗した後の拍も、出口を作り直さない
                audio.close();
                audio.pump(player, false, 64);
                audio.close();
            }
        }) > 8);
    }
}
