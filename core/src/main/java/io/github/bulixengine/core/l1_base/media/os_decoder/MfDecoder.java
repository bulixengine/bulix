package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.l1_base.media.video_frames.YuvToArgb;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;

import java.io.IOException;

/**
 * Windows の Media Foundation のデコーダ（同期のソフトウェアの MFT {@code IMFTransform} を直接呼ぶ。計画書 §3.8 BX-216 ③）。
 * 映像は NV12（面は出力の型の 1 行の長さと高さ。1080p は 1088 行）、音声は 16 ビットの PCM（無ければ 32 ビットの浮動小数点を直す）で取り出す。
 * 色の行列と範囲は出力の型（{@code MF_MT_YUV_MATRIX}・{@code MF_MT_VIDEO_NOMINAL_RANGE}）から読む。
 */
final class MfDecoder implements TrackDecoder {
    private static final int NV12 = 0x3231564E, PCM = 0x0001, FLOAT = 0x0003;
    private static final int MSG_FLUSH = 0, MSG_DRAIN = 1, MSG_BEGIN_STREAMING = 0x10000000, MSG_END_OF_STREAM = 0x10000002,
            MSG_START_OF_STREAM = 0x10000003;

    private final MfCom c;
    private final MediaTrack track;
    /** この復号器が持つ物（COM・起動の口・MFT・標本・置き場）。 */
    private final OwnedResources mine;
    private final long mft;
    private final long buffer;
    /** こちらで用意する出力の標本（MFT が用意するなら 0）と、それを返す手順。 */
    private long ownSample;
    private AutoCloseable ownSampleRelease;
    // 出力の形
    private int outW, outH, stride, bits = 16, outChannels, outRate;
    private boolean floatOut;
    private YuvToArgb.Matrix matrix;
    private boolean fullRange;
    private byte[] raw = new byte[0];

    /** 開いた物は、この後 {@code mine} と一緒に復号器のものになる。 */
    private MfDecoder(MfCom c, MediaTrack track, long mft, OwnedResources mine) {
        this.c = c;
        this.track = track;
        this.mft = mft;
        this.mine = mine;
        long b = buffer = NativeFunctions.alloc(c.n, 40);
        mine.own(() -> c.n.free(b));
    }

    /** {@code track} を解く MFT を開く。この OS に無い・入力の型を受けなければ null。 */
    static MfDecoder open(NativeCall n, MediaTrack track) throws IOException {
        OwnedResources mine = new OwnedResources();
        MfDecoder d;
        try {
            d = open(n, track, mine);
        } catch (IOException | RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
        if (d == null) mine.close();
        return d;
    }

    private static MfDecoder open(NativeCall n, MediaTrack track, OwnedResources mine) throws IOException {
        MfCom c = MfCom.start(n);
        if (c == null) return null;
        mine.own(c);
        long sub = subtype(c, track);
        if (sub == 0) return null;
        long act = c.firstDecoder(track.video() ? MfCom.CAT_VIDEO_DECODER : MfCom.CAT_AUDIO_DECODER, track.video() ? MfCom.MT_VIDEO : MfCom.MT_AUDIO, sub, mine);
        if (act == 0 || c.com(act, MfCom.ACT_ACTIVATE, "pp", c.guid(MfCom.IID_IMF_TRANSFORM), c.out) < 0) return null;
        long mft = c.outAddress(0);
        mine.own(() -> c.com(act, MfCom.ACT_SHUTDOWN, ""));
        mine.own(() -> c.release(mft));
        MfDecoder d = new MfDecoder(c, track, mft, mine);
        return d.configure(sub) ? d : null;
    }

    private static long subtype(MfCom c, MediaTrack t) {
        return switch (t.codec()) {
            case H264 -> c.fourcc(0x34363248);
            case VP9 -> c.fourcc(0x30395056);
            case VP8 -> c.fourcc(0x30385056);
            case AV1 -> c.fourcc(0x31305641);
            case AAC -> c.fourcc(0x1610);
            case MP3 -> c.fourcc(0x0055);
            case OPUS -> c.fourcc(0x704F);
            case VORBIS -> c.guid(MfCom.MF_AUDIO_FORMAT_VORBIS);
            default -> 0;
        };
    }

    private boolean configure(long sub) throws IOException {
        try (OwnedResources temporary = new OwnedResources()) {
            long in = c.mediaType(track.video() ? MfCom.MT_VIDEO : MfCom.MT_AUDIO, sub, temporary);
            if (track.video()) {
                c.com(in, MfCom.A_SET_UINT64, "pj", c.guid(MfCom.MF_MT_FRAME_SIZE), (long) track.width() << 32 | track.height());
                c.com(in, MfCom.A_SET_UINT32, "pi", c.guid(MfCom.MF_MT_INTERLACE_MODE), 2); // 順次走査
            } else {
                c.com(in, MfCom.A_SET_UINT32, "pi", c.guid(MfCom.MF_MT_AUDIO_SAMPLES_PER_SECOND), track.sampleRate());
                c.com(in, MfCom.A_SET_UINT32, "pi", c.guid(MfCom.MF_MT_AUDIO_NUM_CHANNELS), Math.max(1, track.channels()));
                byte[] user = userData(track);
                if (track.codec() == MediaTrack.Codec.AAC) c.com(in, MfCom.A_SET_UINT32, "pi", c.guid(MfCom.MF_MT_AAC_PAYLOAD_TYPE), 0);
                if (user != null) c.setBlob(in, MfCom.MF_MT_USER_DATA, user);
            }
            if (c.com(mft, MfCom.T_SET_IN_TYPE, "ipi", 0, in, 0) < 0) return false;
        }
        if (!selectOutput()) return false;
        c.com(mft, MfCom.T_PROCESS_MESSAGE, "ij", MSG_BEGIN_STREAMING, 0);
        c.com(mft, MfCom.T_PROCESS_MESSAGE, "ij", MSG_START_OF_STREAM, 0);
        return true;
    }

    /** 入力の型の追加の中身: AAC は HEAACWAVEINFO の後半 12 バイト＋AudioSpecificConfig、Opus は OpusHead、Vorbis は 3 つの見出し。 */
    static byte[] userData(MediaTrack t) {
        byte[] cfg = t.config();
        return switch (t.codec()) {
            case AAC -> {
                byte[] u = new byte[12 + cfg.length];
                u[2] = (byte) 0xFE; // wAudioProfileLevelIndication: 不明
                System.arraycopy(cfg, 0, u, 12, cfg.length);
                yield u;
            }
            case OPUS, VORBIS -> cfg.length == 0 ? null : cfg;
            default -> null;
        };
    }

    /** 出力の型を選ぶ（映像は NV12、音声は 16 ビットの PCM か浮動小数点）。 */
    private boolean selectOutput() throws IOException {
        for (int i = 0; ; i++) {
            if (c.com(mft, MfCom.T_GET_OUT_AVAIL_TYPE, "iip", 0, i, c.out) < 0) return false;
            long t = c.outAddress(0);
            try {
                int code = c.subtypeCode(t);
                boolean want = track.video() ? code == NV12
                        : code == PCM && c.getUint32(t, MfCom.MF_MT_AUDIO_BITS_PER_SAMPLE, 16) == 16 || code == FLOAT;
                if (!want) continue;
                if (c.com(mft, MfCom.T_SET_OUT_TYPE, "ipi", 0, t, 0) < 0) continue;
                readOutputType(t);
                break;
            } finally {
                c.release(t);
            }
        }
        c.ok(c.com(mft, MfCom.T_GET_OUT_STREAM_INFO, "ip", 0, c.out), "GetOutputStreamInfo");
        int flags = c.n.getInt(c.out), size = c.n.getInt(c.out + 4);
        AutoCloseable old = ownSampleRelease;
        ownSample = 0;
        ownSampleRelease = null;
        // MFT が出力の標本を用意しない（PROVIDES_SAMPLES・CAN_PROVIDE_SAMPLES が無い）ならこちらで持つ
        if ((flags & 0x300) == 0) {
            int need = track.video() ? Math.max(size, stride * outH * 3 / 2) : Math.max(size, 1 << 16);
            long s = c.sample(null, 0, need, 0, 0);
            ownSampleRelease = mine.own(() -> c.release(s));
            ownSample = s;
        }
        mine.release(old);
        return true;
    }

    private void readOutputType(long t) {
        if (track.video()) {
            long size = c.getUint64(t, MfCom.MF_MT_FRAME_SIZE, (long) track.width() << 32 | track.height());
            outW = (int) (size >>> 32);
            outH = (int) size;
            stride = c.getUint32(t, MfCom.MF_MT_DEFAULT_STRIDE, outW);
            if (stride < outW) stride = outW; // 負の長さ（下から上）は NV12 では使わない
            int m = c.getUint32(t, MfCom.MF_MT_YUV_MATRIX, 0);
            int display = Math.min(track.height() > 0 ? track.height() : outH, outH);
            matrix = m == 1 ? YuvToArgb.Matrix.BT709 : m == 2 ? YuvToArgb.Matrix.BT601 : Decoded.defaultMatrix(display);
            fullRange = c.getUint32(t, MfCom.MF_MT_VIDEO_NOMINAL_RANGE, 2) == 1;
        } else {
            floatOut = c.subtypeCode(t) == FLOAT;
            bits = floatOut ? 32 : 16;
            outChannels = c.getUint32(t, MfCom.MF_MT_AUDIO_NUM_CHANNELS, Math.max(1, track.channels()));
            outRate = c.getUint32(t, MfCom.MF_MT_AUDIO_SAMPLES_PER_SECOND, track.sampleRate());
        }
    }

    @Override
    public boolean send(byte[] data, int size, long ptsMicros, long durationMicros) throws IOException {
        long s = c.sample(data, size, size, ptsMicros * 10, Math.max(0, durationMicros) * 10);
        try {
            int hr = c.com(mft, MfCom.T_PROCESS_INPUT, "ipi", 0, s, 0);
            if (hr == MfCom.MF_E_NOTACCEPTING) return false;
            c.ok(hr, "ProcessInput");
            return true;
        } finally {
            c.release(s);
        }
    }

    @Override
    public void drain() {
        c.com(mft, MfCom.T_PROCESS_MESSAGE, "ij", MSG_END_OF_STREAM, 0);
        c.com(mft, MfCom.T_PROCESS_MESSAGE, "ij", MSG_DRAIN, 0);
    }

    @Override
    public boolean receive(Decoded out) throws IOException {
        while (true) {
            for (int i = 0; i < 40; i += 4) c.n.putInt(buffer + i, 0);
            if (ownSample != 0) {
                c.resetLength(ownSample);
                c.n.putLong(buffer + 8, ownSample);
            }
            int hr = c.com(mft, MfCom.T_PROCESS_OUTPUT, "iipp", 0, 1, buffer, buffer + 32);
            long events = c.n.getAddress(buffer + 24), given = ownSample == 0 ? c.n.getAddress(buffer + 8) : 0;
            try {
                if (hr == MfCom.MF_E_NEED_MORE_INPUT) return false;
                if (hr != MfCom.MF_E_STREAM_CHANGE) {
                    c.ok(hr, "ProcessOutput");
                    take(ownSample == 0 ? given : ownSample, out);
                    return true;
                }
            } finally {
                try {
                    c.release(given);
                } finally {
                    c.release(events);
                }
            }
            if (!selectOutput()) throw new IOException("出力の型を選び直せない");
        }
    }

    private void take(long s, Decoded out) throws IOException {
        long time = c.com(s, MfCom.S_GET_TIME, "p", c.out) < 0 ? 0 : c.n.getLong(c.out);
        out.ptsMicros = Math.floorDiv(time, 10);
        if (track.video()) videoOut(s, out);
        else audioOut(s, out);
    }

    private void videoOut(long s, Decoded out) throws IOException {
        c.copyOut(s, out::reserve);
        out.planes = YuvToArgb.Planes.nv12(stride, outH);
        out.width = Math.min(track.width() > 0 ? track.width() : outW, outW);
        out.height = Math.min(track.height() > 0 ? track.height() : outH, outH);
        out.matrix = matrix;
        out.fullRange = fullRange;
    }

    private void audioOut(long s, Decoded out) throws IOException {
        int len = c.copyOut(s, n -> raw.length >= n ? raw : (raw = new byte[n]));
        int frameBytes = bits / 8 * Math.max(1, outChannels);
        int frames = len / frameBytes;
        int ch = Math.min(2, Math.max(1, outChannels));
        byte[] dst = out.reserve(frames * ch * 2);
        AudioSamples.toS16(raw, floatOut, outChannels, frames, dst);
        out.channels = ch;
        out.sampleRate = outRate;
    }

    @Override
    public void flush() {
        c.com(mft, MfCom.T_PROCESS_MESSAGE, "ij", MSG_FLUSH, 0);
    }

    @Override
    public void close() {
        mine.close();
    }
}
