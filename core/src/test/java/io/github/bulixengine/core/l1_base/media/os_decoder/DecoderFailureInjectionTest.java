package io.github.bulixengine.core.l1_base.media.os_decoder;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.media.NativeCall;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/**
 * OS のデコーダ（Media Foundation・GStreamer）を開く・使う・閉じる間の OS の呼び出しを 1 つずつ失敗させる（BX-389）。どの位置で失敗しても、
 * 残る参照・メモリ・錠は 0 で、返した回数は各 1。
 */
class DecoderFailureInjectionTest {
    private static final MediaTrack VIDEO = new MediaTrack(1, true, MediaTrack.Codec.H264, "avc1", new byte[0], 1000, -1, 16, 16, 0, 0, 0);
    private static final MediaTrack AUDIO = new MediaTrack(2, false, MediaTrack.Codec.AAC, "mp4a", new byte[]{0x11, (byte) 0x90}, 1000, -1, 0, 0, 48000, 2, 0);
    /** Vorbis: 見出しの 3 つ（長さ 1・1・1）を最初の包みとして入れる。 */
    private static final MediaTrack VORBIS = new MediaTrack(2, false, MediaTrack.Codec.VORBIS, "A_VORBIS", new byte[]{2, 1, 1, 7, 8, 9}, 1000, -1, 0, 0, 48000, 2, 0);

    @FunctionalInterface
    private interface Open {
        TrackDecoder open(NativeCall n, MediaTrack track) throws IOException;
    }

    private abstract static class Decoding extends Faults.Scene {
        private final MediaTrack track;
        private final Open open;
        private TrackDecoder decoder;
        private int outputs;

        Decoding(MediaTrack track, Open open) {
            this.track = track;
            this.open = open;
        }

        abstract NativeCall os();

        @Override
        protected void live() throws Exception {
            try {
                decoder = open.open(os(), track);
                if (decoder == null) throw new IllegalStateException("開けない");
                TrackDecoder.Decoded out = new TrackDecoder.Decoded();
                for (int round = 0; round < 2; round++) {
                    for (int i = 0; i < 3; i++) {
                        decoder.send(new byte[]{1, 2, 3, 4}, 4, i * 33_000L, 33_000);
                        while (decoder.receive(out)) outputs++;
                    }
                    decoder.drain();
                    while (decoder.receive(out)) outputs++;
                    decoder.flush();
                }
                decoder.close();
            } catch (IOException | IllegalStateException | OutOfMemoryError e) { // 番号で知らせた失敗を、復号器が自分の言葉で投げた
                throw faults.caused(new IllegalStateException(e));
            }
        }

        @Override
        protected void after(String when) {
            if (faults.failed == null) assertTrue(outputs >= 6, "出力 " + outputs);
            if (decoder == null) return;
            decoder.close();
            decoder.close();
        }
    }

    private static int mediaFoundation(MediaTrack track, boolean givesSamples) {
        return Faults.failEveryCall(() -> new Decoding(track, MfDecoder::open) {
            @Override
            NativeCall os() {
                return new FaultyMediaFoundation(faults, track.video(), givesSamples);
            }
        });
    }

    private static int gStreamer(MediaTrack track) {
        return Faults.failEveryCall(() -> new Decoding(track, GstDecoder::open) {
            @Override
            NativeCall os() {
                return new FaultyGStreamer(faults, track.video());
            }
        });
    }

    @Test
    void everyMediaFoundationCallMayFailForVideo() {
        assertTrue(mediaFoundation(VIDEO, true) > 100);
    }

    @Test
    void everyMediaFoundationCallMayFailWithOurOwnOutputSamples() {
        assertTrue(mediaFoundation(VIDEO, false) > 100);
    }

    @Test
    void everyMediaFoundationCallMayFailForAudio() {
        assertTrue(mediaFoundation(AUDIO, false) > 100);
    }

    @Test
    void everyGStreamerCallMayFailForVideo() {
        assertTrue(gStreamer(VIDEO) > 100);
    }

    @Test
    void everyGStreamerCallMayFailWithHeaderPackets() {
        assertTrue(gStreamer(VORBIS) > 100);
    }
}
