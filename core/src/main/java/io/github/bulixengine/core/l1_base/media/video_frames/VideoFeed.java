package io.github.bulixengine.core.l1_base.media.video_frames;

import java.nio.ByteBuffer;

/**
 * {@link VideoSource#open} が開いた 1 本の動画（内側の形。公開の形は {@code platform.media.VideoStream}）。呼び出しは
 * {@code VideoPlayer} が 1 つのロックで直列にし、{@link #close} の後は呼ばない。
 */
public interface VideoFeed extends AutoCloseable {

    /** 映像の幅。音声だけなら 0。 */
    int width();

    /** 映像の高さ。音声だけなら 0。 */
    int height();

    /** 新しいフレームが届いていれば {@code argb} へ不透明の ARGB で書いて true。 */
    boolean readFrame(int[] argb);

    boolean hasAudio();

    int audioSampleRate();

    int audioChannels();

    /** 溜まった音声（符号つき 16 bit の PCM）を {@code dst} へ書く。書いたバイト数を返す。 */
    int readAudio(ByteBuffer dst, int maxBytes);

    void clearAudio();

    /** HTML の {@code loop}。 */
    void setLoop(boolean loop);

    /**
     * 一時停止（計画書 §3.8 BX-216 ⑤）。止めている間は時刻・フレーム・音が進まない。ホストは渡された音の再生も止める。
     * 既定は何もしない（止められない流れ）。
     */
    default void setPaused(boolean paused) {}

    /**
     * 位置の移動（流れの頭からの µs）。移動が終わるまでフレームも音も渡さず、終わると目当ての時刻のフレームと、その時刻からの音を渡す。
     * ホストは前に渡された音を捨てる。既定は何もしない。
     */
    default void seek(long micros) {}

    /** 再生の速さ（1 が等速。範囲の外は流れが端にそろえる）。音は高さを保って長さを変える。既定は何もしない。 */
    default void setSpeed(double speed) {}

    /** 今の再生の位置（流れの頭からの µs）。分からなければ −1。 */
    default long positionMicros() {
        return -1;
    }

    /** 流れの長さ（µs）。分からなければ −1。 */
    default long durationMicros() {
        return -1;
    }

    /** 繰り返さずに終わりまで再生した。 */
    default boolean isEnded() {
        return false;
    }

    @Override
    void close();
}
