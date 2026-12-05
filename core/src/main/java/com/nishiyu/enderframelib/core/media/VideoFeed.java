package com.nishiyu.enderframelib.core.media;

import java.nio.ByteBuffer;

/**
 * {@link VideoSource#open} が開いた 1 本の動画（内側の形。公開の形は {@code api.spi.VideoStream}）。呼び出しは
 * {@link VideoPlayer} が 1 つのロックで直列にし、{@link #close} の後は呼ばない。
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

    @Override
    void close();
}
