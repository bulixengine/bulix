package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.mp4.AvcAnnexB;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * OS のデコーダ（Windows は Media Foundation・Linux は GStreamer）の出力を独立の神託と比べる（計画書 §3.8 BX-216 ③）。
 * H.264・VP8・VP9 の復号は規格がビットまで決めるので、表示の範囲の I420 の MD5 を ffmpeg が解いた一覧と全件比べる。
 * 音声（AAC・MP3・Opus・Vorbis）は非可逆なので、見本を作った正弦波（440 / 330 Hz・振幅 1/8。2 チャンネルの見本は 1/√2 倍）に当てはめ、
 * 信号と残りの比・振幅・時刻 0 の位相（符号器の遅れを正しく引いたか）を見る。この OS にデコーダが無い形式は飛ばす。
 *
 * <p>OS を呼ぶ口 {@link NativeCall} の実装ごとに同じ試験を回す契約（JNA 版は {@code :core} の {@code OsDecoderTest}、FFM 版は
 * デスクトップのモジュールの {@code FfmOsDecoderTest}。BX-216）。
 */
public abstract class OsDecoderContract {
    private final NativeCall n = nativeCall();

    /** 試す OS を呼ぶ口。 */
    protected abstract NativeCall nativeCall();

    @Test
    protected void videoFramesAreBitExactWithFfmpeg() throws IOException {
        int checked = 0;
        for (String file : List.of("h264_aac.mp4", "vp9_opus.webm", "vp8_vorbis.webm")) {
            List<String> want = decodedMd5(file + ".decoded.framemd5");
            List<String> have = new ArrayList<>();
            if (!decode(file, true, out -> have.add(i420Md5(out)))) continue;
            assertEquals(want.size(), have.size(), file + " の枚数");
            for (int i = 0; i < want.size(); i++) assertEquals(want.get(i), have.get(i), file + " の " + i + " 枚目");
            checked++;
        }
        assumeTrue(checked > 0, "この環境に映像のデコーダが無い");
    }

    @Test
    protected void audioMatchesTheGeneratedSineWave() throws IOException {
        int checked = 0;
        for (String file : List.of("h264_aac.mp4", "cbr.mp3", "vbr.mp3", "mpeg2_mono.mp3", "opus.ogg", "vorbis.ogg", "vp9_opus.webm", "vp8_vorbis.webm")) {
            double freq = file.equals("vorbis.ogg") ? 330 : 440;
            List<short[]> blocks = new ArrayList<>();
            List<Long> starts = new ArrayList<>();
            int[] format = new int[2];
            if (!decode(file, false, out -> {
                short[] s = new short[out.size / 2];
                for (int i = 0; i < s.length; i++) s[i] = (short) (out.data[2 * i] & 0xFF | out.data[2 * i + 1] << 8);
                blocks.add(s);
                starts.add(out.ptsMicros);
                format[0] = out.channels;
                format[1] = out.sampleRate;
            })) continue;
            checkSine(file, blocks, starts, format[0], format[1], freq);
            checked++;
        }
        assumeTrue(checked > 0, "この環境に音声のデコーダが無い");
    }

    /** 最初の映像（{@code video}）か音声のトラックを全て解く。デコーダが無ければ false。 */
    private boolean decode(String file, boolean video, Consumer<TrackDecoder.Decoded> sink) throws IOException {
        Demuxer demux = Demuxers.open(MediaReader.of(MediaSamples.bytes(file)));
        MediaTrack track = demux.tracks().stream().filter(t -> t.video() == video).findFirst().orElseThrow();
        TrackDecoder d = OsDecoders.open(n, track);
        if (d == null) {
            System.out.println("OS-DECODER なし: " + file + " " + track.codec());
            return false;
        }
        try {
            AvcAnnexB annexB = track.codec() == MediaTrack.Codec.H264 ? new AvcAnnexB(track.config()) : null;
            MediaPacket p = new MediaPacket(), conv = new MediaPacket();
            TrackDecoder.Decoded out = new TrackDecoder.Decoded();
            while (demux.next(p)) {
                if (p.track() != track.id()) continue;
                MediaPacket in = p;
                if (annexB != null) {
                    annexB.convert(p.data(), p.size(), conv);
                    in = conv;
                }
                long pts = track.toMicros(p.pts()), dur = track.toMicros(p.duration());
                for (int tries = 0; !d.send(in.data(), in.size(), pts, dur); tries++) {
                    assertTrue(tries < 100_000, file + ": デコーダが包みを受けない");
                    while (d.receive(out)) sink.accept(out);
                }
                while (d.receive(out)) sink.accept(out);
            }
            d.drain();
            while (d.receive(out)) sink.accept(out);
            return true;
        } finally {
            d.close();
        }
    }

    /** 表示の範囲を I420（Y・U・V の面を順に）にした MD5（ffmpeg の {@code -pix_fmt yuv420p -f framemd5} と同じ並び）。 */
    public static String i420Md5(TrackDecoder.Decoded f) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            var p = f.planes;
            for (int y = 0; y < f.height; y++) md.update(f.data, p.yOffset() + y * p.yStride(), f.width);
            int cw = (f.width + 1) / 2, ch = (f.height + 1) / 2;
            for (int plane = 0; plane < 2; plane++) {
                int base = plane == 0 ? p.uOffset() : p.vOffset();
                byte[] row = new byte[cw];
                for (int y = 0; y < ch; y++) {
                    for (int x = 0; x < cw; x++) row[x] = f.data[base + y * p.cStride() + x * p.cStep()];
                    md.update(row);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 時刻 0 からの音（負の時刻の符号器の遅れは捨てる）を正弦波に当てはめる。 */
    public static void checkSine(String file, List<short[]> blocks, List<Long> starts, int channels, int rate, double freq) {
        assertTrue(channels == 1 || channels == 2, file + " のチャンネル " + channels);
        double ss = 0, sc = 0, cc = 0, xs = 0, xc = 0, xx = 0;
        long total = 0, firstSample = Long.MAX_VALUE, lastSample = 0;
        long next = Long.MIN_VALUE;
        for (int b = 0; b < blocks.size(); b++) {
            short[] s = blocks.get(b);
            // 音は続いた流れとして数える: 前の塊の続きに置き、塊の時刻と 2 ms 以上ずれたときだけ塊の時刻を信じる
            // （WebM の時刻は 1 ms 刻みなので、塊ごとの時刻で置くと 21.3 ms の Vorbis の塊が ±0.3 ms ずつ揺れる。
            // Media Foundation の MP3 は最初の塊が次の塊と 14 ms 重なる）
            long stamped = Math.round(starts.get(b) * (double) rate / 1e6);
            long start = next == Long.MIN_VALUE || Math.abs(stamped - next) > rate / 500 ? stamped : next;
            next = start + s.length / channels;
            for (int i = 0; i < s.length / channels; i++) {
                long k = start + i;
                if (k < 0) continue;
                firstSample = Math.min(firstSample, k);
                lastSample = Math.max(lastSample, k);
                total++;
                if (k < rate / 20 || k > rate * 19L / 10) continue; // 始めと終わりの 50 ms は過渡
                double t = 2 * Math.PI * freq * k / rate, si = Math.sin(t), co = Math.cos(t), x = s[i * channels] / 32768.0;
                ss += si * si;
                sc += si * co;
                cc += co * co;
                xs += x * si;
                xc += x * co;
                xx += x * x;
            }
        }
        double det = ss * cc - sc * sc, a = (xs * cc - xc * sc) / det, c = (xc * ss - xs * sc) / det;
        double fit = a * xs + c * xc, snr = 10 * Math.log10(fit / Math.max(1e-12, xx - fit));
        double amp = Math.hypot(a, c), phase = Math.atan2(c, a);
        String at = file + "（" + rate + " Hz・" + channels + " ch・" + total + " 標本）";
        System.out.printf("OS-DECODER %s: SNR %.1f dB・振幅 %.4f・位相 %.3f rad・最初の標本 %d%n", at, snr, amp, phase, firstSample);
        assertTrue(Math.abs(total - 2.0 * rate) < rate * 0.05, at + ": 長さ");
        // Media Foundation の MP3 は最初の 1 ms ほどを出さない（位相は合う）ので、5 ms までの欠けは許す
        assertTrue(firstSample < rate / 200, at + ": 時刻 0 の近くから始まる " + firstSample);
        assertTrue(snr > 20, at + ": 信号と残りの比 " + snr);
        // 見本は 1/8 の振幅の単音で、2 チャンネルの見本は ffmpeg が単音を広げたとき -3 dB（1/√2）にしている
        double expected = channels == 2 ? 0.125 / Math.sqrt(2) : 0.125;
        assertTrue(Math.abs(amp - expected) < expected * 0.1, at + ": 振幅 " + amp + "（期待 " + expected + "）");
        // WebM の時刻は 1 ms 刻みで、Opus の遅れ 6.5 ms を 7 ms に丸める（ffmpeg と同じ）ので 0.5 ms のずれを許す
        double tolerance = 0.3 + (file.contains(".webm") ? 2 * Math.PI * freq * 0.0005 : 0);
        assertTrue(Math.abs(phase) < tolerance, at + ": 時刻 0 の位相（符号器の遅れの引き方）" + phase);
    }

    private static List<String> decodedMd5(String resource) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : new String(MediaSamples.bytes(resource), StandardCharsets.UTF_8).split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.split(",");
            out.add(f[5].trim());
        }
        return out;
    }
}
