package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

/**
 * 分離器が見つけた 1 本のトラック（計画書 §3.8 BX-216 ②）。時刻は {@link #timescale}（1 秒の刻みの数）の単位で、
 * 包み（{@link MediaPacket}）の時刻も同じ単位。
 *
 * @param id         分離器の中の番号（{@link MediaPacket#track}）
 * @param video      映像なら true、音声なら false
 * @param codec      圧縮の形式
 * @param codecTag   入れ物の中の名前（MP4 の {@code avc1}・WebM の {@code V_VP9} ほか。診断用）
 * @param config     復号の設定（H.264 は avcC、AAC は AudioSpecificConfig、Opus は OpusHead、Vorbis は Xiph で並べた 3 つの見出し）。無ければ空
 * @param timescale  時刻の単位（1 秒の刻みの数）
 * @param duration   長さ（{@code timescale} の単位）。分からなければ -1
 * @param width      映像の幅（音声は 0）
 * @param height     映像の高さ（音声は 0）
 * @param sampleRate 音声の標本化の周波数（映像は 0）
 * @param channels   音声のチャンネルの数（映像は 0）
 * @param delay      先頭で捨てる音声の標本の数（AAC・MP3 の符号器の遅れ・Opus の pre-skip。分からなければ 0）
 */
public record MediaTrack(int id, boolean video, Codec codec, String codecTag, byte[] config, long timescale, long duration,
                         int width, int height, int sampleRate, int channels, int delay) {

    /** 圧縮の形式。{@link #UNSUPPORTED} は分けて読むが復号しない。 */
    public enum Codec {
        H264, VP8, VP9, AV1, AAC, MP3, OPUS, VORBIS, UNSUPPORTED
    }

    /** 時刻を µs に（0 の向きに切り捨て）。 */
    public long toMicros(long t) {
        // 商と余りに分けて掛ける（長い時刻でも溢れない）
        return t / timescale * 1_000_000L + t % timescale * 1_000_000L / timescale;
    }

    /** µs を時刻に（0 の向きに切り捨て）。 */
    public long fromMicros(long micros) {
        return micros / 1_000_000L * timescale + micros % 1_000_000L * timescale / 1_000_000L;
    }
}
