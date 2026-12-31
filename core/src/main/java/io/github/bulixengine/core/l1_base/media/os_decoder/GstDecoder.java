package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.media.NativeCall;

import io.github.bulixengine.core.l1_base.media.video_frames.YuvToArgb;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Linux の GStreamer のデコーダ（{@code appsrc ! decodebin ! 変換 ! appsink}。計画書 §3.8 BX-216 ③）。映像は I420、音声は 16 ビットの PCM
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
    private final OwnedResources mine = new OwnedResources();
    private final long fParse, fBinGetByName, fSetState, fObjectUnref, fMiniRef, fMiniUnref, fBufferNew, fBufferFill, fBufferMap, fBufferUnmap, fSampleBuffer,
            fSampleCaps, fCapsToString, fGetBus, fBusPop, fParseError, fPushBuffer, fEndOfStream, fTryPull, fIsEos, fSourceLevel, fFree, fErrorFree;
    private final long scratch;
    /** 今の管（要素・知らせの列・見た caps を含む。{@link #flush} で組み直す）。 */
    private OwnedResources pipe;
    private long source, sink, bus;
    private boolean draining;
    /** 形を読んだ caps（参照を 1 つ持つ: 返すと、同じ番地に別の形の caps ができることがある）と、それを返す手順。 */
    private long capsSeen;
    private AutoCloseable capsRelease;
    // 出力の形
    private int width, height, yStride, cStride, rows, channels, rate;
    private YuvToArgb.Matrix matrix;
    private boolean fullRange;

    private GstDecoder(NativeCall n, NativeFunctions f, MediaTrack track, String description, List<byte[]> headers, long gst, long app, long glib) throws IOException {
        this.n = n;
        this.track = track;
        this.description = description;
        this.headers = headers;
        fParse = f.need(gst, "gst_parse_launch");
        fBinGetByName = f.need(gst, "gst_bin_get_by_name");
        fSetState = f.need(gst, "gst_element_set_state");
        fObjectUnref = f.need(gst, "gst_object_unref");
        fMiniRef = f.need(gst, "gst_mini_object_ref");
        fMiniUnref = f.need(gst, "gst_mini_object_unref");
        fBufferNew = f.need(gst, "gst_buffer_new_allocate");
        fBufferFill = f.need(gst, "gst_buffer_fill");
        fBufferMap = f.need(gst, "gst_buffer_map");
        fBufferUnmap = f.need(gst, "gst_buffer_unmap");
        fSampleBuffer = f.need(gst, "gst_sample_get_buffer");
        fSampleCaps = f.need(gst, "gst_sample_get_caps");
        fCapsToString = f.need(gst, "gst_caps_to_string");
        fGetBus = f.need(gst, "gst_element_get_bus");
        fBusPop = f.need(gst, "gst_bus_timed_pop_filtered");
        fParseError = f.need(gst, "gst_message_parse_error");
        fPushBuffer = f.need(app, "gst_app_src_push_buffer");
        fEndOfStream = f.need(app, "gst_app_src_end_of_stream");
        fTryPull = f.need(app, "gst_app_sink_try_pull_sample");
        fIsEos = f.need(app, "gst_app_sink_is_eos");
        fSourceLevel = n.find(app, "gst_app_src_get_current_level_bytes"); // 無くてよい
        fFree = f.need(glib, "g_free");
        fErrorFree = f.need(glib, "g_error_free");
        if (f.missing() != null) {
            scratch = 0;
            return;
        }
        try {
            long p = scratch = NativeFunctions.alloc(n, 128);
            mine.own(() -> n.free(p));
            start();
        } catch (IOException | RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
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
        NativeFunctions functions = new NativeFunctions(n);
        GstDecoder d = new GstDecoder(n, functions, track, desc, headers, gst, app, glib);
        return functions.missing() == null ? d : null;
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
        NativeFunctions f = new NativeFunctions(n);
        long fromString = f.need(gst, "gst_caps_from_string"), list = f.need(gst, "gst_element_factory_list_get_elements"),
                filter = f.need(gst, "gst_element_factory_list_filter"), free = f.need(gst, "gst_plugin_feature_list_free"),
                unref = f.need(gst, "gst_mini_object_unref");
        if (f.missing() != null) return true; // 調べられなければ管を組んでみる
        try (OwnedResources temporary = new OwnedResources()) {
            long s = n.cString(caps);
            temporary.own(() -> n.free(s));
            long c = n.call(fromString, "p:p", s);
            if (c == 0) return false;
            temporary.own(() -> n.call(unref, "v:p", c));
            long all = n.call(list, "p:ji", 1, 64); // 種類 DECODER・順位 MARGINAL 以上
            if (all == 0) return false;
            temporary.own(() -> n.call(free, "v:p", all));
            long matched = n.call(filter, "p:ppii", all, c, 2, 0); // 入口（SINK）で受ける
            if (matched == 0) return false;
            temporary.own(() -> n.call(free, "v:p", matched));
            return true;
        }
    }

    /** 管を組んで流し始める（途中で失敗したら、組みかけの管は {@link #mine} が消す）。 */
    private void start() throws IOException {
        pipe = mine.own(new OwnedResources());
        long pipeline = parse();
        source = byName(pipeline, "src");
        sink = byName(pipeline, "sink");
        bus = element(n.call(fGetBus, "p:p", pipeline), "bus");
        pipe.own(() -> n.call(fSetState, "i:pi", pipeline, STATE_NULL)); // 要素を返す前に止める
        n.call(fSetState, "i:pi", pipeline, STATE_PLAYING);
        draining = false;
        capsSeen = 0;
        capsRelease = null;
        for (byte[] h : headers) push(h, h.length, NO_TIME, -1);
    }

    private long parse() throws IOException {
        try (OwnedResources temporary = new OwnedResources()) {
            long desc = n.cString(description);
            temporary.own(() -> n.free(desc));
            n.putLong(scratch, 0);
            long pipeline = n.call(fParse, "p:pp", desc, scratch), err = n.getAddress(scratch);
            if (pipeline != 0) pipe.own(() -> n.call(fObjectUnref, "v:p", pipeline));
            if (err != 0) temporary.own(() -> n.call(fErrorFree, "v:p", err));
            if (pipeline == 0) throw new IOException("GStreamer の管を組めない" + (err == 0 ? "" : ": " + n.readCString(n.getAddress(err + 8), 512)));
            return pipeline;
        }
    }

    private long byName(long pipeline, String name) throws IOException {
        long s = n.cString(name);
        try {
            return element(n.call(fBinGetByName, "p:pp", pipeline, s), name);
        } finally {
            n.free(s);
        }
    }

    /** 管の要素（知らせの列を含む）の参照を持つ。 */
    private long element(long e, String name) throws IOException {
        if (e == 0) throw new IOException("GStreamer の要素が無い: " + name);
        pipe.own(() -> n.call(fObjectUnref, "v:p", e));
        return e;
    }

    private void push(byte[] data, int size, long ptsMicros, long durationMicros) throws IOException {
        long buf = n.call(fBufferNew, "p:pjp", 0, size, 0);
        if (buf == 0) throw new IOException("gst_buffer_new_allocate");
        boolean given = false;
        try {
            long tmp = NativeFunctions.alloc(n, Math.max(1, size));
            try {
                n.write(tmp, data, 0, size);
                if (n.call(fBufferFill, "j:pjpj", buf, 0, tmp, size) != size) throw new IOException("gst_buffer_fill");
            } finally {
                n.free(tmp);
            }
            if (ptsMicros != NO_TIME) n.putLong(buf + PTS, (ptsMicros + BASE_MICROS) * 1000);
            if (durationMicros > 0) n.putLong(buf + DURATION, durationMicros * 1000);
            given = true; // 受けても断っても、返すのは向こう
            if ((int) n.call(fPushBuffer, "i:pp", source, buf) != 0) throw new IOException("gst_app_src_push_buffer");
        } finally {
            if (!given) n.call(fMiniUnref, "v:p", buf);
        }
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
                if (caps != capsSeen) see(caps);
                long buf = n.call(fSampleBuffer, "p:p", sample);
                long pts = n.getLong(buf + PTS);
                out.ptsMicros = pts == -1 ? 0 : pts / 1000 - BASE_MICROS;
                if ((int) n.call(fBufferMap, "i:ppi", buf, scratch, MAP_READ) == 0) continue;
                try {
                    int len = (int) n.getLong(scratch + 24);
                    n.read(n.getAddress(scratch + 16), out.reserve(len), 0, len);
                } finally {
                    n.call(fBufferUnmap, "v:pp", buf, scratch);
                }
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

    /** 出力の形が変わった: 新しい caps を読み、その参照を持つ（前の caps は返す）。 */
    private void see(long caps) {
        long s = n.call(fCapsToString, "p:p", caps);
        try {
            readCaps(n.readCString(s, 4096));
        } finally {
            n.call(fFree, "v:p", s);
        }
        AutoCloseable old = capsRelease;
        n.call(fMiniRef, "p:p", caps);
        capsRelease = pipe.own(() -> n.call(fMiniUnref, "v:p", caps));
        capsSeen = caps;
        pipe.release(old);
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
        String text;
        try (OwnedResources temporary = new OwnedResources()) {
            temporary.own(() -> n.call(fMiniUnref, "v:p", msg));
            n.putLong(scratch, 0);
            n.putLong(scratch + 8, 0);
            n.call(fParseError, "v:ppp", msg, scratch, scratch + 8);
            long err = n.getAddress(scratch), debug = n.getAddress(scratch + 8);
            if (err != 0) temporary.own(() -> n.call(fErrorFree, "v:p", err));
            if (debug != 0) temporary.own(() -> n.call(fFree, "v:p", debug));
            text = err == 0 ? "?" : n.readCString(n.getAddress(err + 8), 512);
        }
        throw new IOException("GStreamer: " + text);
    }

    /** 中に溜まった包みと出力を捨てる（管を組み直す。シークは稀なので、流れを止める事件より確か）。 */
    @Override
    public void flush() throws IOException {
        mine.release(pipe);
        start();
    }

    @Override
    public void close() {
        mine.close();
    }
}
