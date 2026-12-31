package io.github.bulixengine.core.l1_base.media.demux;

/**
 * 分離器が書き込む 1 つの包み（圧縮された 1 フレーム）。呼び手が 1 つ持って {@link Demuxer#next} に渡し、使い回す
 * （包みごとにオブジェクトを作らない。計画書 §1.5 決定 O「量の多い出力は詰めて持つ」）。中身は {@code data()[0, size())}。
 * 書くのは分離器と書き直し（{@link AvcAnnexB}）だけで、外へは読み取りの口だけを出す。
 */
public final class MediaPacket {
    /** {@link MediaTrack#id}。 */
    int track;
    /** 表示の時刻・復号の時刻・長さ（トラックの {@link MediaTrack#timescale} の単位。長さが分からなければ 0）。 */
    long pts, dts, duration;
    /** ここから復号を始められる（キーフレーム）。 */
    boolean key;
    byte[] data = new byte[0];
    int size;

    public int track() {
        return track;
    }

    public long pts() {
        return pts;
    }

    public long dts() {
        return dts;
    }

    public long duration() {
        return duration;
    }

    public boolean key() {
        return key;
    }

    /** 中身の入れ物（{@code size()} バイトより後ろは前の包みの残り。次の {@link Demuxer#next} で書き換わる）。 */
    public byte[] data() {
        return data;
    }

    public int size() {
        return size;
    }

    /** 中身を {@code n} バイト入れる場所を用意する（足りなければ大きくする。前の中身は捨てる）。 */
    byte[] reserve(int n) {
        if (data.length < n) data = new byte[Math.max(n, data.length + (data.length >> 1))];
        size = n;
        return data;
    }
}
