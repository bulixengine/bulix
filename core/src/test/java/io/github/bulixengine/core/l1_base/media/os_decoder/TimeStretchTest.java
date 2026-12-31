package io.github.bulixengine.core.l1_base.media.os_decoder;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 時間伸縮（計画書 §3.8 BX-216 ⑤）: 長さが 1 / 速さになり、音の高さ（基本周波数）が変わらず、1 倍では標本をそのまま通す。 */
class TimeStretchTest {
    private static final int RATE = 48_000;

    /** 周波数 {@code hz} の正弦波（{@code channels} チャンネル・{@code seconds} 秒）。右は左の 0.5 倍。 */
    static short[] sine(double hz, int channels, double seconds) {
        int frames = (int) (RATE * seconds);
        short[] s = new short[frames * channels];
        for (int i = 0; i < frames; i++) {
            double v = 8000 * Math.sin(2 * Math.PI * hz * i / RATE);
            s[i * channels] = (short) Math.round(v);
            if (channels == 2) s[i * channels + 1] = (short) Math.round(v / 2);
        }
        return s;
    }

    /** 全てを伸ばした結果（入力は 4,096 バイトずつ渡し、出力は 4,096 バイトずつ取る）。 */
    static short[] stretch(short[] pcm, int channels, double speed) {
        TimeStretch ts = new TimeStretch(RATE, channels);
        ts.setSpeed(speed);
        ByteBuffer chunk = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer outBuf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        short[] out = new short[pcm.length * 5 + 1024];
        int n = 0;
        for (int at = 0; at < pcm.length; ) {
            int count = Math.min(2048, pcm.length - at) / channels * channels;
            for (int i = 0; i < count; i++) chunk.putShort(2 * i, pcm[at + i]);
            ts.put(chunk, count * 2);
            at += count;
            for (int b; (b = ts.take(outBuf, outBuf.capacity())) > 0; ) for (int i = 0; i < b / 2; i++) out[n++] = outBuf.getShort(2 * i);
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** 左のチャンネルの上向きの零交差から求めた周波数（真ん中の 60% だけ数える）。 */
    static double frequency(short[] pcm, int channels) {
        int frames = pcm.length / channels, from = frames / 5, to = frames - frames / 5;
        int first = -1, last = -1, crossings = 0;
        for (int i = from + 1; i < to; i++) {
            if (pcm[(i - 1) * channels] < 0 && pcm[i * channels] >= 0) {
                if (first < 0) first = i;
                else crossings++;
                last = i;
            }
        }
        return crossings * (double) RATE / (last - first);
    }

    @Test
    void lengthFollowsTheSpeedAndThePitchStays() {
        for (int channels : new int[]{1, 2}) {
            short[] src = sine(440, channels, 4);
            for (double speed : new double[]{0.5, 0.75, 1.5, 2.0, 4.0}) {
                short[] out = stretch(src, channels, speed);
                double expected = src.length / speed;
                assertEquals(expected, out.length, expected * 0.02 + 4 * RATE * 0.06,
                        "長さは 1 / 速さ（伸ばす前に溜まる 1 区間を除く）: " + speed + "x " + channels + "ch");
                assertEquals(440, frequency(out, channels), 440 * 0.01, "音の高さは変わらない: " + speed + "x " + channels + "ch");
            }
        }
    }

    @Test
    void oneTimesPassesTheSamplesThrough() {
        short[] src = sine(1000, 2, 0.5);
        assertArrayEquals(src, stretch(src, 2, 1.0));
    }

    @Test
    void returningToOneKeepsEveryInputSampleOnce() {
        short[] src = sine(440, 1, 1);
        TimeStretch ts = new TimeStretch(RATE, 1);
        ts.setSpeed(2);
        ByteBuffer buf = ByteBuffer.allocate(src.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < src.length; i++) buf.putShort(2 * i, src[i]);
        ts.put(buf, src.length * 2);
        int pendingBefore = ts.pendingInput();
        ts.setSpeed(1);
        assertEquals(0, ts.pendingInput(), "1 倍に戻すと溜まった入力は出力へ移る");
        assertTrue(ts.pendingOutput() >= pendingBefore, "残りの入力は伸ばさずに出る");
    }

    @Test
    void outOfRangeSpeedsAreClamped() {
        assertEquals(TimeStretch.MIN_SPEED, TimeStretch.clampSpeed(0.01));
        assertEquals(TimeStretch.MAX_SPEED, TimeStretch.clampSpeed(16));
        assertEquals(1.0, TimeStretch.clampSpeed(Double.NaN));
    }

    /** 速さの目安（計画書 §3.8 BX-216 ⑤ のスパイク。判定はしない）: 48 kHz の 2 チャンネルで 1 秒分を伸ばす時間。 */
    @Test
    void reportsTheCostPerSecondOfAudio() {
        short[] src = sine(440, 2, 10);
        for (int warm = 0; warm < 3; warm++) stretch(src, 2, 1.5);
        for (double speed : new double[]{0.5, 1.5, 2.0}) {
            long t0 = System.nanoTime();
            stretch(src, 2, speed);
            double msPerSecond = (System.nanoTime() - t0) / 1e6 / 10;
            System.out.printf("TIMESTRETCH %.2fx: %.2f ms / 1 秒分（48 kHz・2 ch）%n", speed, msPerSecond);
        }
    }
}
