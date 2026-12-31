package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;

import java.io.IOException;
import java.util.Locale;

/**
 * トラックを解く OS のデコーダを開く（計画書 §3.8 BX-216 ③）: Windows は Media Foundation、Linux は GStreamer。macOS（VideoToolbox）は
 * GA の後（機能の候補の macOS のホスト）で、それまでと、OS にデコーダが無い形式は null（「この環境では再生できない」）。
 */
final class OsDecoders {
    private OsDecoders() {}

    /** この OS に呼び方を書いたデコーダがあるか（形式ごとに入っているかは開くまで分からない）。 */
    static boolean osSupported() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        return os.startsWith("windows") || os.startsWith("linux");
    }

    /** 開いたデコーダ。この OS・この形式を解けなければ null。開く・使う・閉じるのは同じスレッド。 */
    static TrackDecoder open(NativeCall n, MediaTrack track) throws IOException {
        if (track.codec() == MediaTrack.Codec.UNSUPPORTED) return null;
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) return MfDecoder.open(n, track);
        if (os.startsWith("linux")) return GstDecoder.open(n, track);
        return null;
    }
}
