package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.media.AudioOutput;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.nio.ByteOrder;

/**
 * 単体アプリの動画の音の出口（計画書 §3.8 BX-216）: JDK の {@code javax.sound.sampled} の {@code SourceDataLine} で鳴らす（依存もネイティブも
 * 足さない）。列の深さは {@link #BUFFER_MILLIS}（音は再生の時刻の 200 ms 先まで渡されるので、それより深くする）。出力の機器が無い環境
 * （窓の無い CI ほか）では開けず、呼び手は音を読み捨てる。
 */
public final class JavaSoundSink implements AudioOutput {
    static final int BUFFER_MILLIS = 500;

    /** JDK の音の線を取る口（試験は偽の線を渡す）。 */
    interface Lines {
        SourceDataLine line(AudioFormat format) throws LineUnavailableException;
    }

    private final Lines lines;
    private SourceDataLine line;
    /** 開いた線と、閉じる前に止める手順。 */
    private OwnedResources opened = new OwnedResources();
    private int frameBytes;

    public JavaSoundSink() {
        this(AudioSystem::getSourceDataLine);
    }

    JavaSoundSink(Lines lines) {
        this.lines = lines;
    }

    @Override
    public boolean open(int sampleRate, int channels) {
        if (line != null) throw new IllegalStateException("開いている");
        if (sampleRate <= 0 || channels < 1 || channels > 2) return false;
        AudioFormat format = format(sampleRate, channels);
        OwnedResources mine = new OwnedResources();
        try {
            SourceDataLine l = mine.own(lines.line(format));
            frameBytes = format.getFrameSize();
            int bytes = (int) ((long) sampleRate * BUFFER_MILLIS / 1000) * frameBytes;
            l.open(format, bytes);
            mine.own(l::stop);
            l.start();
            line = l;
            opened = mine;
            return true;
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            mine.closeAfter(e);
            return false; // 出力の機器が無い・形を受けない
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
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
        line = null;
        opened.close();
    }
}
