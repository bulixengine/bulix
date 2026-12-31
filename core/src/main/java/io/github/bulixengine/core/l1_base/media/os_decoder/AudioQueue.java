package io.github.bulixengine.core.l1_base.media.os_decoder;

import java.nio.ByteBuffer;

/**
 * 復号した音（16 ビットの PCM）を 1 本の続いた流れとして溜める輪（計画書 §3.8 BX-216 ③）。標本の番号は表示の時間軸（時刻 0 が 0）で数える。
 *
 * <p>塊の時刻ではなく前の塊の続きに置き、塊の時刻と 2 ms 以上ずれたときだけ塊の時刻を信じる（WebM の時刻は 1 ms 刻みで、21.3 ms の
 * Vorbis の塊を時刻どおりに置くと ±0.3 ms ずつ揺れて音が濁る。Media Foundation の MP3 は最初の塊が次の塊と 14 ms 重なる）。
 * 重なりは新しい塊の頭を捨て、1 秒までの隙間は無音で埋める。時刻 0（位置の移動の後はその位置）より前（符号器の遅れ）は捨てる。
 * 書くのは復号のスレッド、読むのはホストのスレッドなので、全ての口を同期する。
 */
final class AudioQueue {
    private final int rate, channels, frameBytes;
    private final byte[] ring;
    private int head, size;
    /** 輪の先頭の標本の番号と、次に書く標本の番号（まだ何も書いていなければ {@link Long#MIN_VALUE}）。 */
    private long headSample, nextSample = Long.MIN_VALUE;
    /** これより前の標本は捨てる（時刻 0。位置の移動の後はその位置）。 */
    private long floorSample;

    AudioQueue(int rate, int channels, double seconds) {
        this.rate = rate;
        this.channels = channels;
        this.frameBytes = 2 * channels;
        this.ring = new byte[(int) Math.max(frameBytes, Math.round(rate * seconds) * frameBytes)];
    }

    int rate() {
        return rate;
    }

    int channels() {
        return channels;
    }

    /** 塊（{@code blockChannels} チャンネル・{@code blockRate} Hz・時刻 {@code timeMicros}）を足す。周波数が違う塊（流れの途中の変化）は捨てる。 */
    synchronized void append(byte[] pcm, int len, int blockChannels, int blockRate, long timeMicros) {
        if (blockRate != rate || blockChannels < 1) return;
        int frames = len / (2 * blockChannels);
        long stamped = Math.round(timeMicros * (double) rate / 1e6);
        long start = nextSample == Long.MIN_VALUE || Math.abs(stamped - nextSample) > rate / 500 ? stamped : nextSample;
        int skip = 0;
        if (nextSample != Long.MIN_VALUE && start < nextSample) skip = (int) Math.min(frames, nextSample - start); // 重なり
        if (nextSample != Long.MIN_VALUE && start > nextSample && start - nextSample <= rate) silence(start - nextSample); // 隙間
        else if (nextSample != Long.MIN_VALUE && start > nextSample) reset(); // 1 秒を越える飛び: 錨を打ち直す
        long first = start + skip;
        if (first < floorSample) skip += (int) Math.min(frames - skip, floorSample - first); // 時刻 0（移動した位置）より前
        if (size == 0) headSample = start + skip;
        for (int f = skip; f < frames; f++) {
            if (size + frameBytes > ring.length) dropOldest(1);
            int src = f * 2 * blockChannels;
            for (int ch = 0; ch < channels; ch++) {
                int from = src + 2 * Math.min(ch, blockChannels - 1);
                int v = blockChannels > 1 && channels == 1 ? (short) (pcm[src] & 0xFF | pcm[src + 1] << 8) + (short) (pcm[src + 2] & 0xFF | pcm[src + 3] << 8) >> 1
                        : (short) (pcm[from] & 0xFF | pcm[from + 1] << 8);
                put((byte) v);
                put((byte) (v >> 8));
            }
        }
        nextSample = start + frames;
    }

    private void silence(long frames) {
        if (size == 0) headSample = nextSample;
        for (long f = 0; f < frames; f++) {
            if (size + frameBytes > ring.length) dropOldest(1);
            for (int b = 0; b < frameBytes; b++) put((byte) 0);
        }
    }

    private void put(byte b) {
        ring[(head + size) % ring.length] = b;
        size++;
    }

    private void dropOldest(int frames) {
        int bytes = Math.min(size, frames * frameBytes);
        head = (head + bytes) % ring.length;
        size -= bytes;
        headSample += bytes / frameBytes;
    }

    /** 標本の番号が {@code untilSample} より前の音を {@code dst} の位置 0 から最大 {@code maxBytes} バイト書く。書いたバイト数。 */
    synchronized int read(ByteBuffer dst, int maxBytes, long untilSample) {
        if (size == 0) return 0;
        long ready = Math.max(0, Math.min(size / frameBytes, untilSample - headSample));
        int bytes = (int) Math.min(ready * frameBytes, (long) Math.min(maxBytes, dst.capacity()) / frameBytes * frameBytes);
        for (int i = 0; i < bytes; i++) dst.put(i, ring[(head + i) % ring.length]);
        dropOldest(bytes / frameBytes);
        return bytes;
    }

    /** {@code beforeSample} より古い音を捨てる（読まれないまま遅れた音を鳴らさない）。 */
    synchronized void dropBefore(long beforeSample) {
        if (size > 0 && headSample < beforeSample) dropOldest((int) Math.min(size / frameBytes, beforeSample - headSample));
    }

    /** 溜まった音の終わりの標本の番号（空で何も書いていなければ {@link Long#MIN_VALUE}）。 */
    synchronized long endSample() {
        return nextSample;
    }

    synchronized boolean full() {
        return size + rate / 10 * frameBytes > ring.length;
    }

    synchronized int bufferedFrames() {
        return size / frameBytes;
    }

    /** 中身を捨て、次の塊の時刻を錨にし直す（シーク・繰り返しの後）。 */
    synchronized void reset() {
        head = size = 0;
        nextSample = Long.MIN_VALUE;
    }

    /** 位置の移動: 中身を捨て、{@code sample} より前の音を捨てて次の塊から錨を打ち直す。 */
    synchronized void restartAt(long sample) {
        reset();
        floorSample = sample;
    }

    synchronized void clear() {
        head = size = 0;
    }
}
