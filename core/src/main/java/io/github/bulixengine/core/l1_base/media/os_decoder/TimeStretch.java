package io.github.bulixengine.core.l1_base.media.os_decoder;

import java.nio.ByteBuffer;

/**
 * 音の高さを保って長さを変える時間伸縮（WSOLA。計画書 §3.8 BX-216 ⑤）。入力の 16 ビットの PCM（1〜2 チャンネル）を、速さ {@code speed} 倍の
 * 再生で実時間に鳴る長さ（入力の 1 / {@code speed}）にする。
 *
 * <p>40 ms の区間を、入力を {@code speed} × 32 ms ずつ進めながら出力へ 32 ms ずつ並べる。継ぎ目は前の区間の終わりの 8 ms と最もよく
 * 重なる位置を 15 ms の範囲で探し（正規化した相互相関。左右を足した 1 本で比べる）、8 ms を直線で重ねる（SoundTouch の TDStretch と同じ形）。
 * 1 回の探索は 15 ms × 8 ms の積和なので、48 kHz で 1 秒分が約 900 万回の積和。
 *
 * <p>呼び手（{@link DemuxFeed}）は 1 倍のときはこれを通さない。書く・読むのは 1 つのスレッド（音を読むホスト）か、呼び手のロックの中。
 */
final class TimeStretch {
    static final double MIN_SPEED = 0.25, MAX_SPEED = 4.0;

    private final int channels, seq, seek, overlap;
    private final float[] mid, midWeighted, mono;
    private float[] in, out;
    private int inStart, inEnd, outStart, outEnd; // 標本（チャンネルを含まない数）の位置
    private boolean beginning = true;
    private double speed = 1, skipFract;

    TimeStretch(int sampleRate, int channels) {
        this.channels = Math.max(1, Math.min(2, channels));
        this.seq = Math.max(16, sampleRate * 40 / 1000);
        this.seek = Math.max(4, sampleRate * 15 / 1000);
        this.overlap = Math.max(4, sampleRate * 8 / 1000);
        this.mid = new float[overlap * this.channels];
        this.midWeighted = new float[overlap];
        this.mono = new float[seek + overlap];
        this.in = new float[(seq * 4 + seek) * 4 * this.channels];
        this.out = new float[seq * 8 * this.channels];
    }

    static double clampSpeed(double speed) {
        if (Double.isNaN(speed)) return 1;
        return Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
    }

    double speed() {
        return speed;
    }

    /** 速さを変える（範囲の外は端に）。1 倍に戻すときは、残った入力を伸ばさずに出力の後ろへ続ける。 */
    void setSpeed(double s) {
        s = clampSpeed(s);
        if (s == speed) return;
        speed = s;
        if (s == 1) flushRaw();
    }

    /** 伸ばす前の入力・出し切っていない出力が残っている。 */
    boolean busy() {
        return inEnd > inStart || outEnd > outStart || !beginning;
    }

    /** 伸ばす前に溜まっている入力の標本の数（呼び手はこの分だけ先へ入力を渡し、音と映像をそろえる）。 */
    int pendingInput() {
        return inEnd - inStart;
    }

    /** 出力に溜まっている標本の数。 */
    int pendingOutput() {
        return outEnd - outStart;
    }

    void clear() {
        inStart = inEnd = outStart = outEnd = 0;
        beginning = true;
        skipFract = 0;
    }

    /** 16 ビットの PCM（{@code channels} チャンネル）を {@code bytes} バイト足し、伸ばせるだけ伸ばす。 */
    void put(ByteBuffer pcm, int bytes) {
        int frames = bytes / (2 * channels);
        ensureIn(frames);
        int at = inEnd * channels;
        for (int i = 0; i < frames * channels; i++) in[at + i] = (short) (pcm.get(2 * i) & 0xFF | pcm.get(2 * i + 1) << 8);
        inEnd += frames;
        if (speed != 1) process();
        else flushRaw();
    }

    /** 伸ばした音を {@code dst} の位置 0 から最大 {@code maxBytes} バイト書く。書いたバイト数。 */
    int take(ByteBuffer dst, int maxBytes) {
        int frames = Math.min(outEnd - outStart, Math.min(maxBytes, dst.capacity()) / (2 * channels));
        int from = outStart * channels;
        for (int i = 0; i < frames * channels; i++) {
            int v = Math.round(out[from + i]);
            v = Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
            dst.put(2 * i, (byte) v);
            dst.put(2 * i + 1, (byte) (v >> 8));
        }
        outStart += frames;
        if (outStart == outEnd) outStart = outEnd = 0;
        return frames * 2 * channels;
    }

    private void process() {
        while (true) {
            int nominal = (int) (speed * (seq - overlap) + 0.5);
            int need = Math.max(nominal + overlap, seq) + seek;
            if (inEnd - inStart < need) return;
            int base = inStart;
            if (beginning) {
                beginning = false;
                append(base, seq - overlap);
            } else {
                int best = bestOffset(base);
                crossfade(base + best);
                base += best;
                append(base + overlap, seq - 2 * overlap);
            }
            System.arraycopy(in, (base + seq - overlap) * channels, mid, 0, overlap * channels);
            prepareMid();
            skipFract += speed * (seq - overlap);
            int skip = (int) skipFract;
            skipFract -= skip;
            inStart += skip;
        }
    }

    /** 前の区間の終わり（{@link #mid}）と最もよく重なる、{@code base} からの位置（0〜{@link #seek}−1）。 */
    private int bestOffset(int base) {
        int n = seek + overlap;
        for (int i = 0; i < n; i++) {
            int at = (base + i) * channels;
            mono[i] = channels == 2 ? in[at] + in[at + 1] : in[at];
        }
        double norm = 0;
        for (int i = 0; i < overlap; i++) norm += mono[i] * mono[i];
        int best = 0;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int pos = 0; pos < seek; pos++) {
            double corr = 0;
            for (int i = 0; i < overlap; i++) corr += midWeighted[i] * mono[pos + i];
            double score = corr / Math.sqrt(norm + 1e-3);
            if (score > bestScore) {
                bestScore = score;
                best = pos;
            }
            norm += mono[pos + overlap] * mono[pos + overlap] - mono[pos] * mono[pos];
        }
        return best;
    }

    /** 比べる側の重み（中ほどを重く見る。SoundTouch と同じ i × (L − i)）を掛けた、前の区間の終わりの 1 本。 */
    private void prepareMid() {
        for (int i = 0; i < overlap; i++) {
            float v = channels == 2 ? mid[2 * i] + mid[2 * i + 1] : mid[i];
            midWeighted[i] = v * i * (overlap - i);
        }
    }

    private void crossfade(int from) {
        ensureOut(overlap);
        int o = outEnd * channels, src = from * channels;
        for (int i = 0; i < overlap; i++) {
            float t = (float) i / overlap;
            for (int c = 0; c < channels; c++) {
                int k = i * channels + c;
                out[o + k] = mid[k] * (1 - t) + in[src + k] * t;
            }
        }
        outEnd += overlap;
    }

    private void append(int from, int frames) {
        ensureOut(frames);
        System.arraycopy(in, from * channels, out, outEnd * channels, frames * channels);
        outEnd += frames;
    }

    /** 1 倍へ戻す: 前の区間の終わりと、残った入力をそのまま出力へ続ける。 */
    private void flushRaw() {
        if (!beginning) {
            ensureOut(overlap);
            System.arraycopy(mid, 0, out, outEnd * channels, overlap * channels);
            outEnd += overlap;
            beginning = true;
        }
        if (inEnd > inStart) append(inStart, inEnd - inStart);
        inStart = inEnd = 0;
        skipFract = 0;
    }

    private void ensureIn(int frames) {
        if (inStart > 0 && (inEnd + frames) * channels > in.length) {
            System.arraycopy(in, inStart * channels, in, 0, (inEnd - inStart) * channels);
            inEnd -= inStart;
            inStart = 0;
        }
        if ((inEnd + frames) * channels > in.length) in = java.util.Arrays.copyOf(in, Math.max(in.length * 2, (inEnd + frames) * channels));
    }

    private void ensureOut(int frames) {
        if (outStart > 0 && (outEnd + frames) * channels > out.length) {
            System.arraycopy(out, outStart * channels, out, 0, (outEnd - outStart) * channels);
            outEnd -= outStart;
            outStart = 0;
        }
        if ((outEnd + frames) * channels > out.length) out = java.util.Arrays.copyOf(out, Math.max(out.length * 2, (outEnd + frames) * channels));
    }
}
