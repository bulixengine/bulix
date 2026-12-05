import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * M6i ① のスパイク（Linux）: 分離した圧縮フレームを Java から GStreamer（{@code appsrc ! decodebin ! appsink}）へ渡し、
 * 1080p30 の H.264・VP9 を解く時間と CPU、AAC・MP3・Opus のデコーダの有無を測る。入力は {@link MfDecodeSpike} と同じ（{@link M6iStreams}）。
 *
 * <p>JDK 25: {@code java --enable-native-access=ALL-UNNAMED scripts/spike/GstDecodeSpike.java <見本のディレクトリ> [回数]}。
 * 要るもの: {@code gstreamer1.0-plugins-base}（appsrc・appsink・Opus）・{@code gstreamer1.0-plugins-good}（VP9・MP3）・{@code gstreamer1.0-libav}（H.264・AAC）。
 */
public final class GstDecodeSpike {
    static final Linker L = Linker.nativeLinker();
    static final Arena G = Arena.global();
    static final SymbolLookup GST = SymbolLookup.libraryLookup("libgstreamer-1.0.so.0", G);
    static final SymbolLookup APP = SymbolLookup.libraryLookup("libgstapp-1.0.so.0", G);
    static final SymbolLookup GLIB = SymbolLookup.libraryLookup("libglib-2.0.so.0", G);

    static final MethodHandle gst_init = fn(GST, "gst_init", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
    static final MethodHandle gst_version_string = fn(GST, "gst_version_string", FunctionDescriptor.of(ADDRESS));
    static final MethodHandle gst_element_factory_find = fn(GST, "gst_element_factory_find", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle gst_parse_launch = fn(GST, "gst_parse_launch", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle gst_bin_get_by_name = fn(GST, "gst_bin_get_by_name", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle gst_element_set_state = fn(GST, "gst_element_set_state", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
    static final MethodHandle gst_object_unref = fn(GST, "gst_object_unref", FunctionDescriptor.ofVoid(ADDRESS));
    static final MethodHandle gst_mini_object_unref = fn(GST, "gst_mini_object_unref", FunctionDescriptor.ofVoid(ADDRESS));
    static final MethodHandle gst_buffer_new_allocate = fn(GST, "gst_buffer_new_allocate", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, ADDRESS));
    static final MethodHandle gst_buffer_fill = fn(GST, "gst_buffer_fill", FunctionDescriptor.of(JAVA_LONG, ADDRESS, JAVA_LONG, ADDRESS, JAVA_LONG));
    static final MethodHandle gst_buffer_map = fn(GST, "gst_buffer_map", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT));
    static final MethodHandle gst_buffer_unmap = fn(GST, "gst_buffer_unmap", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
    static final MethodHandle gst_sample_get_buffer = fn(GST, "gst_sample_get_buffer", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle gst_sample_get_caps = fn(GST, "gst_sample_get_caps", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle gst_caps_to_string = fn(GST, "gst_caps_to_string", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle gst_element_get_bus = fn(GST, "gst_element_get_bus", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle gst_bus_timed_pop_filtered = fn(GST, "gst_bus_timed_pop_filtered", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_LONG, JAVA_INT));
    static final MethodHandle gst_message_parse_error = fn(GST, "gst_message_parse_error", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS));
    static final MethodHandle gst_app_src_push_buffer = fn(APP, "gst_app_src_push_buffer", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
    static final MethodHandle gst_app_src_end_of_stream = fn(APP, "gst_app_src_end_of_stream", FunctionDescriptor.of(JAVA_INT, ADDRESS));
    static final MethodHandle gst_app_sink_pull_sample = fn(APP, "gst_app_sink_pull_sample", FunctionDescriptor.of(ADDRESS, ADDRESS));
    static final MethodHandle g_free = fn(GLIB, "g_free", FunctionDescriptor.ofVoid(ADDRESS));

    /** {@code GstBuffer} の欄の位置（x86-64）: {@code GstMiniObject} 64 バイト・pool の後に pts・dts・duration。 */
    static final long PTS = 72, DURATION = 88;
    static final int PLAYING = 4, NULL_STATE = 1, MAP_READ = 1, MSG_ERROR = 2;

    public static void main(String[] args) throws Throwable {
        Path dir = Path.of(args.length > 0 ? args[0] : ".");
        int rounds = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        gst_init.invoke(MemorySegment.NULL, MemorySegment.NULL);
        System.out.println("JDK " + Runtime.version() + " / " + cstr((MemorySegment) gst_version_string.invoke()) + " / cores " + Runtime.getRuntime().availableProcessors());

        System.out.println("\n== デコーダの有無（要素の工場）==");
        for (String f : new String[]{"avdec_h264", "openh264dec", "vah264dec", "nvh264dec", "vp9dec", "avdec_vp9", "vavp9dec", "avdec_aac", "faad", "fdkaacdec", "mpg123audiodec", "avdec_mp3", "opusdec", "avdec_opus"}) {
            try (Arena a = Arena.ofConfined()) {
                MemorySegment fac = (MemorySegment) gst_element_factory_find.invoke(a.allocateFrom(f));
                System.out.printf("%-15s %s%n", f, fac.equals(MemorySegment.NULL) ? "なし" : "あり");
                if (!fac.equals(MemorySegment.NULL)) gst_object_unref.invoke(fac);
            }
        }

        System.out.println("\n== 映像: 1080p30 を decodebin が選ぶデコーダで、待たずに全フレーム解く（中央値 / " + rounds + " 回。1 回目は捨てる）==");
        List<byte[]> h264 = M6iStreams.annexBAccessUnits(Files.readAllBytes(dir.resolve("h264_1080p30.h264")));
        video("H.264 8 Mbps", "video/x-h264,stream-format=byte-stream,alignment=au,width=1920,height=1080,framerate=30/1", h264, rounds);
        M6iStreams.Ivf ivf = M6iStreams.Ivf.read(Files.readAllBytes(dir.resolve("vp9_1080p30.ivf")));
        video("VP9 5 Mbps", "video/x-vp9,width=" + ivf.width() + ",height=" + ivf.height() + ",framerate=30/1", ivf.frames(), rounds);

        System.out.println("\n== Java の NV12 → ARGB（1920x1080）==");
        M6iStreams.nv12Bench();

        System.out.println("\n== 音声 ==");
        audio("AAC (ADTS) 48k", "audio/mpeg,mpegversion=4,stream-format=adts", M6iStreams.adtsFrames(Files.readAllBytes(dir.resolve("aac_48k.adts"))), 48000);
        audio("MP3 44.1k", "audio/mpeg,mpegversion=1,layer=3,rate=44100,channels=2,parsed=true", M6iStreams.mp3Frames(Files.readAllBytes(dir.resolve("sample_44k.mp3"))), 44100);
        List<byte[]> opus = M6iStreams.oggPackets(Files.readAllBytes(dir.resolve("sample_48k.opus")));
        audio("Opus 48k", "audio/x-opus,channel-mapping-family=0,rate=48000,channels=2", opus.subList(2, opus.size()), 48000);
    }

    record Run(int frames, double wallMs, double cpuMs, double copyMs, String caps, long bytes) {}

    static void video(String label, String caps, List<byte[]> units, int rounds) throws Throwable {
        double[] wall = new double[rounds], cpu = new double[rounds], copy = new double[rounds];
        Run last = null;
        for (int r = 0; r <= rounds; r++) {
            last = run(caps, "video/x-raw", units, 33_333_333L);
            if (last == null) {
                System.out.printf("%-14s 解けない%n", label);
                return;
            }
            if (r > 0) {
                wall[r - 1] = last.wallMs;
                cpu[r - 1] = last.cpuMs;
                copy[r - 1] = last.copyMs;
            }
        }
        double mw = M6iStreams.median(wall), mc = M6iStreams.median(cpu), mcopy = M6iStreams.median(copy);
        int n = last.frames;
        System.out.printf("%-14s 入力 %d → 出力 %d（%s）。1 フレームの壁時計 %.2f ms（%.0f fps）・CPU %.2f ms/フレーム（30fps で %.2f コア）・読み出しの写し %.2f ms/フレーム%n",
                label, units.size(), n, last.caps, mw / n, n * 1000 / mw, mc / n, mc / n * 30 / 1000, mcopy / n);
    }

    static void audio(String label, String caps, List<byte[]> packets, int rate) throws Throwable {
        long t0 = System.nanoTime();
        Run run = run(caps, "audio/x-raw,format=F32LE", packets, 0);
        if (run == null) {
            System.out.printf("%-14s 解けない%n", label);
            return;
        }
        double seconds = run.bytes / 4.0 / 2 / rate;
        System.out.printf("%-14s %d 個 → %s %.2f 秒分（%.1f ms で）%n", label, packets.size(), run.caps, seconds, (System.nanoTime() - t0) / 1e6);
    }

    /** 1 本の管を組み、全ての包みを入れて終わりを告げ、出力を全て取り出す。解けなければ null（理由を出す）。 */
    static Run run(String inCaps, String outCaps, List<byte[]> packets, long durNs) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            String desc = "appsrc name=src format=time caps=\"" + inCaps + "\" ! decodebin ! " + (outCaps.startsWith("audio") ? "audioconvert ! " : "")
                    + "appsink name=sink sync=false max-buffers=4 caps=\"" + outCaps + "\"";
            MemorySegment err = a.allocate(ADDRESS);
            MemorySegment pipe = (MemorySegment) gst_parse_launch.invoke(a.allocateFrom(desc), err);
            if (pipe.equals(MemorySegment.NULL) || !err.get(ADDRESS, 0).equals(MemorySegment.NULL)) throw new IllegalStateException("管を組めない: " + desc);
            MemorySegment src = (MemorySegment) gst_bin_get_by_name.invoke(pipe, a.allocateFrom("src"));
            MemorySegment sink = (MemorySegment) gst_bin_get_by_name.invoke(pipe, a.allocateFrom("sink"));
            gst_element_set_state.invoke(pipe, PLAYING);
            var os = (com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            long cpu0 = os.getProcessCpuTime(), t0 = System.nanoTime();
            long pts = 0;
            for (byte[] p : packets) {
                MemorySegment buf = (MemorySegment) gst_buffer_new_allocate.invoke(MemorySegment.NULL, (long) p.length, MemorySegment.NULL);
                MemorySegment fields = buf.reinterpret(96);
                if (pts == 0 && fields.get(JAVA_LONG, PTS) != -1L) throw new IllegalStateException("GstBuffer の pts の位置が違う");
                MemorySegment data = a.allocate(p.length);
                MemorySegment.copy(p, 0, data, JAVA_BYTE, 0, p.length);
                gst_buffer_fill.invoke(buf, 0L, data, (long) p.length);
                if (durNs > 0) {
                    fields.set(JAVA_LONG, PTS, pts);
                    fields.set(JAVA_LONG, DURATION, durNs);
                }
                pts += Math.max(durNs, 1);
                gst_app_src_push_buffer.invoke(src, buf); // 所有権を渡す
            }
            gst_app_src_end_of_stream.invoke(src);
            MemorySegment map = a.allocate(128);
            int frames = 0;
            long bytes = 0, copyNs = 0;
            String caps = "?";
            byte[] frame = null;
            while (true) {
                MemorySegment sample = (MemorySegment) gst_app_sink_pull_sample.invoke(sink);
                if (sample.equals(MemorySegment.NULL)) break;
                if (frames == 0) {
                    MemorySegment s = (MemorySegment) gst_caps_to_string.invoke((MemorySegment) gst_sample_get_caps.invoke(sample));
                    caps = cstr(s);
                    g_free.invoke(s);
                    caps = caps.replaceAll(".*format=\\(string\\)([A-Za-z0-9]+).*width=\\(int\\)(\\d+).*height=\\(int\\)(\\d+).*", "$1 $2x$3")
                            .replaceAll(".*format=\\(string\\)([A-Za-z0-9]+).*", "$1");
                }
                MemorySegment b = (MemorySegment) gst_sample_get_buffer.invoke(sample);
                long c0 = System.nanoTime();
                if ((int) gst_buffer_map.invoke(b, map, MAP_READ) != 0) {
                    int len = (int) map.get(JAVA_LONG, 24);
                    if (frame == null || frame.length != len) frame = new byte[len];
                    MemorySegment.copy(map.get(ADDRESS, 16).reinterpret(len), JAVA_BYTE, 0, frame, 0, len);
                    bytes += len;
                    gst_buffer_unmap.invoke(b, map);
                }
                copyNs += System.nanoTime() - c0;
                gst_mini_object_unref.invoke(sample);
                frames++;
            }
            double wall = (System.nanoTime() - t0) / 1e6, cpu = (os.getProcessCpuTime() - cpu0) / 1e6;
            MemorySegment bus = (MemorySegment) gst_element_get_bus.invoke(pipe);
            MemorySegment msg = (MemorySegment) gst_bus_timed_pop_filtered.invoke(bus, 0L, MSG_ERROR);
            String error = null;
            if (!msg.equals(MemorySegment.NULL)) {
                MemorySegment ge = a.allocate(ADDRESS), dbg = a.allocate(ADDRESS);
                gst_message_parse_error.invoke(msg, ge, dbg);
                // GError { GQuark domain; gint code; gchar *message; }
                error = cstr(ge.get(ADDRESS, 0).reinterpret(16).get(ADDRESS, 8));
                gst_mini_object_unref.invoke(msg);
            }
            gst_object_unref.invoke(bus);
            gst_element_set_state.invoke(pipe, NULL_STATE);
            gst_object_unref.invoke(src);
            gst_object_unref.invoke(sink);
            gst_object_unref.invoke(pipe);
            if (frames == 0) {
                System.out.println("  （出力なし。" + (error == null ? "誤りの知らせも無い" : error) + "）");
                return null;
            }
            return new Run(frames, wall, cpu, copyNs / 1e6, caps, bytes);
        }
    }

    static String cstr(MemorySegment p) {
        return p.equals(MemorySegment.NULL) ? "" : p.reinterpret(Long.MAX_VALUE).getString(0);
    }

    static MethodHandle fn(SymbolLookup lib, String name, FunctionDescriptor fd) {
        return L.downcallHandle(lib.find(name).orElseThrow(() -> new IllegalStateException(name)), fd);
    }
}
