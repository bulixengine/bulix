package io.github.bulixengine.core.media.os;

import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.media.YuvToArgb;
import io.github.bulixengine.core.media.demux.MediaTrack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Linux の GStreamer のデコーダ（{@code appsrc ! decodebin ! 変換 ! appsink}。計画書 §3.8 M6i ③）。映像は I420、音声は 16 ビットの PCM
 * （1 か 2 チャンネル）で取り出す。変換の要素は形が同じなら素通しで、10 ビットや 4:4:4 の流れだけを直す。
 * GStreamer の時刻は負にできないので、入れる時刻に {@link #BASE_MICROS} を足し、出てきた時刻から引く。
 * 復号は GStreamer のスレッドで進むので、出力は問い合わせて取り出す（呼び戻しを使わない）。
 */
final class GstDecoder implements TrackDecoder {
    static final long BASE_MICROS = 10_000_000;
    /** {@code GstBuffer} の欄の位置（64 ビット）: {@code GstMiniObject} 64 バイト・pool の後に pts・dts・duration。 */
    private static final long PTS = 72, DURATION = 88;
    private static final long NO_TIME = Long.MIN_VALUE;
    private static final int STATE_NULL = 1, STATE_PLAYING = 4, MAP_READ = 1, MESSAGE_ERROR = 2;
    /** appsrc に溜める上限（越えたら {@link #send} は受けない）。 */
    private static final long SOURCE_LIMIT = 4L << 20;

    private final NativeCall n;
    private final MediaTrack track;
    private final String description;
    private final List<byte[]> headers;
    private final long fParse, fBinGetByName, fSetState, fObjectUnref, fMiniUnref, fBufferNew, fBufferFill, fBufferMap, fBufferUnmap, fSampleBuffer,
            fSampleCaps, fCapsToString, fGetBus, fBusPop, fParseError, fPushBuffer, fEndOfStream, fTryPull, fIsEos, fSourceLevel, fFree, fErrorFree;
    private final long scratch;
    private long pipeline, source, sink, bus;
    private boolean draining;
    private long capsSeen;
    // 出力の形
    private int width, height, yStride, cStride, rows, channels, rate;
    private YuvToArgb.Matrix matrix;
    private boolean fullRange;

    private GstDecoder(NativeCall n, MediaTrack track, String description, List<byte[]> headers, long gst, long app, long glib) {
        this.n = n;
        this.track = track;
        this.description = description;
        this.headers = headers;
        fParse = n.find(gst, "gst_parse_launch");
        fBinGetByName = n.find(gst, "gst_bin_get_by_name");
        fSetState = n.find(gst, "gst_element_set_state");
        fObjectUnref = n.find(gst, "gst_object_unref");
        fMiniUnref = n.find(gst, "gst_mini_object_unref");
        fBufferNew = n.find(gst, "gst_buffer_new_allocate");
        fBufferFill = n.find(gst, "gst_buffer_fill");
        fBufferMap = n.find(gst, "gst_buffer_map");
        fBufferUnmap = n.find(gst, "gst_buffer_unmap");
        fSampleBuffer = n.find(gst, "gst_sample_get_buffer");
        fSampleCaps = n.find(gst, "gst_sample_get_caps");
        fCapsToString = n.find(gst, "gst_caps_to_string");
        fGetBus = n.find(gst, "gst_element_get_bus");
        fBusPop = n.find(gst, "gst_bus_timed_pop_filtered");
        fParseError = n.find(gst, "gst_message_parse_error");
        fPushBuffer = n.find(app, "gst_app_src_push_buffer");
        fEndOfStream = n.find(app, "gst_app_src_end_of_stream");
        fTryPull = n.find(app, "gst_app_sink_try_pull_sample");
        fIsEos = n.find(app, "gst_app_sink_is_eos");
        fSourceLevel = n.find(app, "gst_app_src_get_current_level_bytes");
        fFree = n.find(glib, "g_free");
        fErrorFree = n.find(glib, "g_error_free");
        scratch = n.malloc(128);
    }

    /** {@code track} を解く管を組む。GStreamer が無い・この形式のデコーダが入っていなければ null。 */
    static GstDecoder open(NativeCall n, MediaTrack track) throws IOException {
        long gst = n.open("libgstreamer-1.0.so.0"), app = n.open("libgstapp-1.0.so.0"), glib = n.open("libglib-2.0.so.0");
        if (gst == 0 || app == 0 || glib == 0) return null;
        long init = n.find(gst, "gst_init_check");
        if (init == 0 || n.find(app, "gst_app_sink_try_pull_sample") == 0) return null;
        if ((int) n.call(init, "i:ppp", 0, 0, 0) == 0) return null;
        List<byte[]> headers = new ArrayList<>();
        String caps = inputCaps(track, headers);
        if (caps == null || !hasDecoder(n, gst, caps)) return null;
        String out = track.video() ? "videoconvert ! appsink name=sink sync=false max-buffers=8 caps=\"video/x-raw,format=I420\""
                : "audioconvert ! appsink name=sink sync=false max-buffers=32 caps=\"audio/x-raw,format=S16LE,layout=interleaved,channels=[ 1, 2 ]\"";
        String desc = "appsrc name=src format=time caps=\"" + caps + "\" ! decodebin ! " + out;
        GstDecoder d = new GstDecoder(n, track, desc, headers, gst, app, glib);
        try {
            d.start();
        } catch (IOException | RuntimeException e) {
            d.close();
            throw e;
        }
        return d;
    }

    /** appsrc の caps。Vorbis の見出しと、多チャンネルの Opus の OpusHead は最初の包みとして入れる（{@code headers}）。解けない形式は null。 */
    static String inputCaps(MediaTrack t, List<byte[]> headers) {
        byte[] cfg = t.config();
        String size = ",width=" + Math.max(1, t.width()) + ",height=" + Math.max(1, t.height());
        String audio = ",rate=" + t.sampleRate() + ",channels=" + Math.max(1, t.channels());
        return switch (t.codec()) {
            case H264 -> "video/x-h264,stream-format=byte-stream,alignment=au" + size;
            case VP8 -> "video/x-vp8" + size;
            case VP9 -> "video/x-vp9" + size;
            case AV1 -> "video/x-av1" + size;
            case AAC -> "audio/mpeg,mpegversion=4,stream-format=raw,codec_data=(buffer)" + HexFormat.of().formatHex(cfg) + audio;
            case MP3 -> "audio/mpeg,mpegversion=1,layer=3,parsed=true" + audio;
            case OPUS -> {
                if (cfg.length >= 19 && cfg[18] == 0) yield "audio/x-opus,channel-mapping-family=0" + audio; // 1・2 チャンネル: 見出しは要らない
                headers.add(cfg);
                yield "audio/x-opus";
            }
            case VORBIS -> {
                List<byte[]> h = xiphHeaders(cfg);
                if (h == null) yield null;
                headers.addAll(h);
                yield "audio/x-vorbis";
            }
            default -> null;
        };
    }

    /** Matroska の CodecPrivate の形（2・最初の 2 つの長さを Xiph の lacing で・3 つの見出し）を分ける。壊れていれば null。 */
    static List<byte[]> xiphHeaders(byte[] c) {
        if (c.length < 3 || c[0] != 2) return null;
        int p = 1;
        int[] len = new int[2];
        for (int i = 0; i < 2; i++) {
            int v;
            do {
                if (p >= c.length) return null;
                v = c[p++] & 0xFF;
                len[i] += v;
            } while (v == 255);
        }
        if (len[0] < 0 || len[1] < 0 || (long) p + len[0] + len[1] > c.length) return null;
        List<byte[]> out = new ArrayList<>(3);
        out.add(java.util.Arrays.copyOfRange(c, p, p + len[0]));
        out.add(java.util.Arrays.copyOfRange(c, p + len[0], p + len[0] + len[1]));
        out.add(java.util.Arrays.copyOfRange(c, p + len[0] + len[1], c.length));
        return out;
    }

    /** 登録簿に、この caps を受けるデコーダの要素があるか。 */
    private static boolean hasDecoder(NativeCall n, long gst, String caps) {
        long fromString = n.find(gst, "gst_caps_from_string"), list = n.find(gst, "gst_element_factory_list_get_elements"),
                filter = n.find(gst, "gst_element_factory_list_filter"), free = n.find(gst, "gst_plugin_feature_list_free"),
                unref = n.find(gst, "gst_mini_object_unref");
        if (fromString == 0 || list == 0 || filter == 0 || free == 0) return true; // 調べられなければ管を組んでみる
        long s = n.cString(caps);
        long c = n.call(fromString, "p:p", s);
        n.free(s);
        if (c == 0) return false;
        long all = n.call(list, "p:ji", 1, 64); // 種類 DECODER・順位 MARGINAL 以上
        long matched = n.call(filter, "p:ppii", all, c, 2, 0); // 入口（SINK）で受ける
        boolean found = matched != 0;
        n.call(free, "v:p", matched);
        n.call(free, "v:p", all);
        n.call(unref, "v:p", c);
        return found;
    }

    private void start() throws IOException {
        long desc = n.cString(description);
        n.putLong(scratch, 0);
        pipeline = n.call(fParse, "p:pp", desc, scratch);
        n.free(desc);
        long err = n.getAddress(scratch);
        if (err != 0) {
            String msg = n.readCString(n.getAddress(err + 8), 512);
            n.call(fErrorFree, "v:p", err);
            if (pipeline == 0) throw new IOException("GStreamer の管を組めない: " + msg);
        }
        if (pipeline == 0) throw new IOException("GStreamer の管を組めない");
        source = byName("src");
        sink = byName("sink");
        bus = n.call(fGetBus, "p:p", pipeline);
        n.call(fSetState, "i:pi", pipeline, STATE_PLAYING);
        draining = false;
        capsSeen = 0;
        for (byte[] h : headers) push(h, h.length, NO_TIME, -1);
    }

    private long byName(String name) throws IOException {
        long s = n.cString(name);
        long e = n.call(fBinGetByName, "p:pp", pipeline, s);
        n.free(s);
        if (e == 0) throw new IOException("GStreamer の要素が無い: " + name);
        return e;
    }

    private void push(byte[] data, int size, long ptsMicros, long durationMicros) throws IOException {
        long buf = n.call(fBufferNew, "p:pjp", 0, size, 0);
        if (buf == 0) throw new IOException("gst_buffer_new_allocate");
        long tmp = n.malloc(Math.max(1, size));
        n.write(tmp, data, 0, size);
        n.call(fBufferFill, "j:pjpj", buf, 0, tmp, size);
        n.free(tmp);
        if (ptsMicros != NO_TIME) n.putLong(buf + PTS, (ptsMicros + BASE_MICROS) * 1000);
        if (durationMicros > 0) n.putLong(buf + DURATION, durationMicros * 1000);
        if ((int) n.call(fPushBuffer, "i:pp", source, buf) != 0) throw new IOException("gst_app_src_push_buffer"); // 所有権を渡す
    }

    @Override
    public boolean send(byte[] data, int size, long ptsMicros, long durationMicros) throws IOException {
        checkBus();
        if (fSourceLevel != 0 && n.call(fSourceLevel, "j:p", source) > SOURCE_LIMIT) return false;
        push(data, size, Math.max(-BASE_MICROS, ptsMicros), durationMicros);
        return true;
    }

    @Override
    public void drain() {
        n.call(fEndOfStream, "i:p", source);
        draining = true;
    }

    @Override
    public boolean receive(Decoded out) throws IOException {
        while (true) {
            checkBus();
            boolean waiting = draining || fSourceLevel != 0 && n.call(fSourceLevel, "j:p", source) > SOURCE_LIMIT;
            long sample = n.call(fTryPull, "p:pj", sink, waiting ? 20_000_000L : 0L);
            if (sample == 0) {
                if (!waiting || (int) n.call(fIsEos, "i:p", sink) != 0) return false;
                continue;
            }
            try {
                long caps = n.call(fSampleCaps, "p:p", sample);
                if (caps != capsSeen) {
                    long s = n.call(fCapsToString, "p:p", caps);
                    readCaps(n.readCString(s, 4096));
                    n.call(fFree, "v:p", s);
                    capsSeen = caps;
                }
                long buf = n.call(fSampleBuffer, "p:p", sample);
                long pts = n.getLong(buf + PTS);
                out.ptsMicros = pts == -1 ? 0 : pts / 1000 - BASE_MICROS;
                if ((int) n.call(fBufferMap, "i:ppi", buf, scratch, MAP_READ) == 0) continue;
                int len = (int) n.getLong(scratch + 24);
                n.read(n.getAddress(scratch + 16), out.reserve(len), 0, len);
                n.call(fBufferUnmap, "v:pp", buf, scratch);
                if (track.video()) {
                    out.planes = YuvToArgb.Planes.i420(yStride, cStride, rows);
                    out.width = width;
                    out.height = height;
                    out.matrix = matrix;
                    out.fullRange = fullRange;
                } else {
                    out.channels = channels;
                    out.sampleRate = rate;
                }
                return true;
            } finally {
                n.call(fMiniUnref, "v:p", sample);
            }
        }
    }

    /** 出力の caps（{@code gst_caps_to_string} の文字列）から寸法・面・色・音の形を読む。 */
    void readCaps(String caps) {
        if (track.video()) {
            width = intField(caps, "width", track.width());
            height = intField(caps, "height", track.height());
            // I420 の既定の並び（GstVideoInfo）: 行は 4 バイトに揃え、色差の面は偶数に切り上げた高さの半分
            yStride = width + 3 & ~3;
            cStride = (width + 1) / 2 + 3 & ~3;
            rows = height + 1 & ~1;
            String c = stringField(caps, "colorimetry");
            matrix = Decoded.defaultMatrix(height);
            fullRange = false;
            if (c != null) {
                switch (c) {
                    case "bt709" -> matrix = YuvToArgb.Matrix.BT709;
                    case "bt601", "smpte240m" -> matrix = YuvToArgb.Matrix.BT601;
                    case "jpeg" -> {
                        matrix = YuvToArgb.Matrix.BT601;
                        fullRange = true;
                    }
                    case "sRGB" -> {
                        matrix = YuvToArgb.Matrix.BT709;
                        fullRange = true;
                    }
                    default -> { // 範囲:行列:伝達:原色 の数（行列 3 は BT.709、4 は BT.601。範囲 1 は 0〜255）
                        String[] f = c.split(":");
                        if (f.length == 4) {
                            if (f[1].equals("3")) matrix = YuvToArgb.Matrix.BT709;
                            else if (f[1].equals("4")) matrix = YuvToArgb.Matrix.BT601;
                            fullRange = f[0].equals("1");
                        }
                    }
                }
            }
        } else {
            channels = intField(caps, "channels", track.channels());
            rate = intField(caps, "rate", track.sampleRate());
        }
    }

    private static int intField(String caps, String name, int fallback) {
        String v = rawField(caps, name);
        if (v == null || !v.startsWith("(int)")) return fallback;
        try {
            return Integer.parseInt(v.substring(5));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String stringField(String caps, String name) {
        String v = rawField(caps, name);
        if (v == null) return null;
        if (v.startsWith("(string)")) v = v.substring(8);
        return v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2 ? v.substring(1, v.length() - 1) : v;
    }

    private static String rawField(String caps, String name) {
        int at = caps.indexOf(", " + name + "=");
        if (at < 0) return null;
        int from = at + name.length() + 3, end = caps.indexOf(',', from);
        return caps.substring(from, end < 0 ? caps.length() : end).trim().replace(";", "");
    }

    private void checkBus() throws IOException {
        long msg = n.call(fBusPop, "p:pji", bus, 0, MESSAGE_ERROR);
        if (msg == 0) return;
        n.putLong(scratch, 0);
        n.putLong(scratch + 8, 0);
        n.call(fParseError, "v:ppp", msg, scratch, scratch + 8);
        long err = n.getAddress(scratch), debug = n.getAddress(scratch + 8);
        String text = err == 0 ? "?" : n.readCString(n.getAddress(err + 8), 512);
        if (err != 0) n.call(fErrorFree, "v:p", err);
        if (debug != 0) n.call(fFree, "v:p", debug);
        n.call(fMiniUnref, "v:p", msg);
        throw new IOException("GStreamer: " + text);
    }

    /** 中に溜まった包みと出力を捨てる（管を組み直す。シークは稀なので、流れを止める事件より確か）。 */
    @Override
    public void flush() throws IOException {
        stop();
        start();
    }

    private void stop() {
        if (pipeline != 0) n.call(fSetState, "i:pi", pipeline, STATE_NULL);
        for (long o : new long[]{bus, source, sink, pipeline}) if (o != 0) n.call(fObjectUnref, "v:p", o);
        bus = source = sink = pipeline = 0;
    }

    @Override
    public void close() {
        stop();
        n.free(scratch);
    }
}
