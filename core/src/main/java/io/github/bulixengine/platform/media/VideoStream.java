package io.github.bulixengine.platform.media;

import org.jetbrains.annotations.ApiStatus;

import java.nio.ByteBuffer;

/**
 * {@link VideoDecoder#open} が開いた 1 本の動画。エンジンは呼び出しを 1 つのロックで直列にするので、実装は同時の呼び出しに備えなくてよい。
 * {@link #close} の後は呼ばない。
 *
 * <p>映像だけの実装は {@link #width}・{@link #height}・{@link #readFrame}・{@link #close} だけを書けばよい（音と {@code loop} は既定で何もしない）。
 * 一時停止・速さ・位置の操作はまだ無い（{@code HTMLMediaElement} の操作を足すときに足す）。
 */
@ApiStatus.AvailableSince("2.0")
public interface VideoStream extends AutoCloseable {

    /** 映像の幅（画素）。映像の無い音声だけの流れなら 0。 */
    int width();

    /** 映像の高さ（画素）。映像の無い音声だけの流れなら 0。 */
    int height();

    /**
     * 前に読んだ後に新しいフレームが届いていれば、{@code argb}（{@code width() × height()} 個。行の順）へ不透明の ARGB で書いて true。
     * 届いていなければ何も書かずに false。
     */
    boolean readFrame(int[] argb);

    /** 音声を持つか。 */
    default boolean hasAudio() {
        return false;
    }

    /** 音声の標本化の周波数（Hz）。音声が無ければ 0。 */
    default int audioSampleRate() {
        return 0;
    }

    /** 音声のチャンネルの数（1 か 2）。音声が無ければ 0。 */
    default int audioChannels() {
        return 0;
    }

    /**
     * 溜まった音声を {@code dst} の位置 0 から最大 {@code maxBytes} バイト書く（符号つき 16 bit の PCM、チャンネルを交互に、
     * ネイティブのバイト順）。音声を読まないと止まる実装があるので、鳴らさないホストもエンジンが読み捨てる。
     *
     * @return 書いたバイト数。無ければ 0 以下
     */
    default int readAudio(ByteBuffer dst, int maxBytes) {
        return 0;
    }

    /** 溜まった音声を捨てる（長く読まなかった後に、古い音を鳴らさないため）。 */
    default void clearAudio() {}

    /** HTML の {@code loop}（終わりで始めに戻るか）。開いた直後と、属性が変わったときに呼ぶ。 */
    default void setLoop(boolean loop) {}

    /**
     * 一時停止（{@code HTMLMediaElement#pause}・{@code play}）。止めている間はフレームも音も進めない。エンジンは渡した音の再生も止める。
     * 既定は何もしない（止められない流れ）。
     */
    default void setPaused(boolean paused) {}

    /**
     * 位置の移動（{@code currentTime} への代入。流れの頭からの µs）。移動が終わるまでフレームも音も渡さず、終わったら目当ての時刻の
     * フレームとその時刻からの音を渡す。エンジンは前に渡された音を捨てる。既定は何もしない。
     */
    default void seek(long micros) {}

    /**
     * 再生の速さ（{@code playbackRate}。1 が等速）。範囲の外は実装が端にそろえる。音は高さを保って長さを変える。既定は何もしない。
     */
    default void setSpeed(double speed) {}

    /**
     * 今の再生の位置（流れの頭からの µs）。分からなければ −1。
     */
    default long positionMicros() {
        return -1;
    }

    /**
     * 流れの長さ（µs）。分からなければ −1。
     */
    default long durationMicros() {
        return -1;
    }

    /**
     * 繰り返さずに終わりまで再生した。
     */
    default boolean isEnded() {
        return false;
    }

    /** 復号を止めて資源を返す。 */
    @Override
    void close();
}
