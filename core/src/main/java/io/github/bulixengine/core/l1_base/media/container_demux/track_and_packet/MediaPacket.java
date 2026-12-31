package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

/**
 * 分離器が書き込む 1 つの包み（圧縮された 1 フレーム）。呼び手が 1 つ持って {@link Demuxer#next} に渡し、使い回す
 * （包みごとにオブジェクトを作らない。計画書 §1.5 決定 O「量の多い出力は詰めて持つ」）。中身は {@code data()[0, size())}。
 * 書くのは分離器と書き直し（{@code AvcAnnexB}）だけで、外へは読み取りの口だけを出す。
 */
public final class MediaPacket {
    /** {@link MediaTrack#id}。 */
    int track;

    public void track(int v) { track = v; }
    /** 表示の時刻・復号の時刻・長さ（トラックの {@link MediaTrack#timescale} の単位。長さが分からなければ 0）。 */
    long pts, dts, duration;

    public void pts(long v) { pts = v; }

    public void dts(long v) { dts = v; }

    public void duration(long v) { duration = v; }
    /** ここから復号を始められる（キーフレーム）。 */
    boolean key;

    public void key(boolean v) { key = v; }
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
    public byte[] reserve(int n) {
        if (data.length < n) data = new byte[Math.max(n, data.length + (data.length >> 1))];
        size = n;
        return data;
    }

    /** 表示の時刻と復号の時刻を同じ {@code t} にする（並べ替えの無いコーデックの箱）。 */
    public void sameTime(long t) {
        pts = t;
        dts = t;
    }
}
