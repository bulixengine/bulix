package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.core.l1_base.media.video_frames.YuvToArgb;

import java.io.IOException;

/**
 * 1 本のトラックの OS のデコーダ（計画書 §3.8 BX-216 ③）。圧縮された包みを入れ、復号した 1 枚の絵か音の塊を取り出す。
 * 開く・呼ぶ・閉じるのは全て同じ 1 つのスレッド（Media Foundation は COM をスレッドごとに始めるため）。
 */
interface TrackDecoder extends AutoCloseable {

    /** 包みを入れる。デコーダが詰まって受けなければ false（{@link #receive} で出力を取り出してから同じ包みを入れ直す）。 */
    boolean send(byte[] data, int size, long ptsMicros, long durationMicros) throws IOException;

    /** 流れの終わりを告げる（残りの出力を出し切らせる）。 */
    void drain() throws IOException;

    /** 出力を 1 つ取り出す。無ければ false。 */
    boolean receive(Decoded out) throws IOException;

    /** シーク・繰り返しの前に、中に溜まった包みと出力を捨てる。 */
    void flush() throws IOException;

    @Override
    void close();

    /**
     * 復号した 1 つの出力（使い回す）。映像は YUV 4:2:0 の面（{@link #planes}・{@link #matrix}・{@link #fullRange}。表示は
     * {@link #width} × {@link #height}）、音声は符号つき 16 ビットの PCM（チャンネルを交互に・リトルエンディアン。{@link #channels} は 1 か 2）。
     */
    final class Decoded {
        byte[] data = new byte[0];
        int size;
        long ptsMicros;
        // 映像
        YuvToArgb.Planes planes;
        int width, height;
        YuvToArgb.Matrix matrix = YuvToArgb.Matrix.BT709;
        boolean fullRange;
        // 音声
        int channels, sampleRate;

        byte[] reserve(int n) {
            if (data.length < n) data = new byte[Math.max(n, data.length + (data.length >> 1))];
            size = n;
            return data;
        }

        /** 表示の高さから色の行列を決める（ストリームが書いていないとき。SD は BT.601、HD は BT.709）。 */
        static YuvToArgb.Matrix defaultMatrix(int height) {
            return height >= 720 ? YuvToArgb.Matrix.BT709 : YuvToArgb.Matrix.BT601;
        }
    }
}
