package io.github.bulixengine.common.host;

import io.github.bulixengine.platform.media.AudioOutput;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.nio.ByteOrder;

/**
 * 単体アプリの動画の音の出口（計画書 §3.8 M6i）: JDK の {@code javax.sound.sampled} の {@link SourceDataLine} で鳴らす（依存もネイティブも
 * 足さない）。列の深さは {@link #BUFFER_MILLIS}（音は再生の時刻の 200 ms 先まで渡されるので、それより深くする）。出力の機器が無い環境
 * （窓の無い CI ほか）では開けず、呼び手は音を読み捨てる。
 */
public final class JavaSoundSink implements AudioOutput {
    static final int BUFFER_MILLIS = 500;

    private SourceDataLine line;
    private int frameBytes;

    @Override
    public boolean open(int sampleRate, int channels) {
        if (line != null) throw new IllegalStateException("開いている");
        if (sampleRate <= 0 || channels < 1 || channels > 2) return false;
        AudioFormat format = format(sampleRate, channels);
        try {
            SourceDataLine l = AudioSystem.getSourceDataLine(format);
            frameBytes = format.getFrameSize();
            int bytes = (int) ((long) sampleRate * BUFFER_MILLIS / 1000) * frameBytes;
            l.open(format, bytes);
            l.start();
            line = l;
            return true;
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            return false; // 出力の機器が無い・形を受けない
        }
    }

    /** 符号つき 16 bit・チャンネルを交互に・ネイティブのバイト順（{@code VideoFeed#readAudio} の形）。 */
    static AudioFormat format(int sampleRate, int channels) {
        return new AudioFormat(sampleRate, 16, channels, true, ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN);
    }

    @Override
    public int available() {
        return line == null ? 0 : line.available();
    }

    @Override
    public int write(byte[] pcm, int off, int len) {
        if (line == null) return 0;
        int n = Math.min(len, line.available());
        n -= n % frameBytes;
        return n <= 0 ? 0 : line.write(pcm, off, n);
    }

    @Override
    public void pause(boolean paused) {
        if (line == null) return;
        if (paused) line.stop();
        else line.start();
    }

    @Override
    public void flush() {
        if (line != null) line.flush();
    }

    @Override
    public void close() {
        SourceDataLine l = line;
        line = null;
        if (l != null) {
            l.stop();
            l.close();
        }
    }
}
