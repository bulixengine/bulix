package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

/**
 * 分離器の資源の上限（計画書 §3.8 BX-216 ②・BX-263 ⑤）。外から来るファイルの申告する大きさ・数を信じて確保しない。越えたら
 * {@code MediaFormatException} で止める（落ちない・止まらない・メモリが尽きない）。
 */
public final class DemuxLimits {
    private DemuxLimits() {}

    /** 1 本のファイルの標本の数の合計（MP4 の表を primitive の配列で約 25 バイト / 標本持つので約 50 MB。30fps の映像と AAC で約 7 時間）。 */
    public static final int MAX_SAMPLES = 2_000_000;
    /** 1 つの断片（fMP4 の moof）の標本の数。 */
    public static final int MAX_FRAGMENT_SAMPLES = 200_000;
    /** トラックの数。 */
    public static final int MAX_TRACKS = 16;
    /** 1 つの包み（圧縮された 1 フレーム）の大きさ。 */
    public static final int MAX_PACKET_BYTES = 32 << 20;
    /** 復号の設定（avcC・AudioSpecificConfig・OpusHead・Vorbis の見出しほか）の大きさ。 */
    public static final int MAX_CONFIG_BYTES = 1 << 20;
    /** 標本の表を持つ見出し（MP4 の moov・moof）の大きさ。 */
    public static final int MAX_HEADER_BYTES = 64 << 20;
    /** 入れ子の深さ（MP4 の箱・EBML の要素）。 */
    public static final int MAX_DEPTH = 16;
    /** 1 つの箱・要素の子の数（読み飛ばすだけの子も数える）。 */
    public static final int MAX_CHILDREN = 100_000;
    /** WebM の 1 つのブロックを分けた（lacing）フレームの数。 */
    public static final int MAX_LACED_FRAMES = 256;
    /** WebM の索引（Cues）の点の数。 */
    public static final int MAX_CUE_POINTS = 1_000_000;
    /** 同期を探す範囲（MP3 のフレームの見出し・Ogg のページの印。壊れた所の先を探すときも）。 */
    public static final int MAX_SYNC_SCAN = 1 << 20;
}
