package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

import java.io.IOException;
import java.util.List;

/**
 * 入れ物を分けて、圧縮された包みを時刻の順に返す（計画書 §3.8 BX-216 ②。MP4・WebM・MP3）。開くのは {@code Demuxers#open}。
 * 外から来る入力を解くので、投げるのは {@code IOException}（{@code MediaFormatException} を含む）だけで、資源は
 * {@link DemuxLimits} を越えない。1 本のスレッドから使う。
 */
public interface Demuxer extends AutoCloseable {

    /** トラックの一覧（{@link MediaTrack#id} の順）。 */
    List<MediaTrack> tracks();

    /** 全体の長さ（µs）。分からなければ -1。 */
    long durationMicros();

    /** 次の包みを {@code into} へ書いて true。終わりなら false（途中で切れたファイルも、切れた所で終わる）。 */
    boolean next(MediaPacket into) throws IOException;

    /**
     * {@code micros} の位置へ移る。映像があれば、その時刻以前で最後のキーフレームから、全てのトラックをその時刻から読み直す。
     * 範囲の外は端に寄せる。
     */
    void seek(long micros) throws IOException;

    @Override
    void close() throws IOException;
}
